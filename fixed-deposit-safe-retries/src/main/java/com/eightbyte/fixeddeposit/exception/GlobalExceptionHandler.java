package com.eightbyte.fixeddeposit.exception;

import com.eightbyte.fixeddeposit.constants.HeaderNames;
import com.eightbyte.fixeddeposit.constants.ReasonCodes;
import com.eightbyte.fixeddeposit.dto.ApiErrorResponse;
import com.eightbyte.fixeddeposit.dto.FieldErrorDetail;
import com.eightbyte.fixeddeposit.dto.RejectType;
import com.eightbyte.fixeddeposit.logging.RequestLogContext;
import com.eightbyte.fixeddeposit.service.TransactionReferenceGenerator;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * One place that turns every failure into the single error shape. Messages are fixed text:
 * exception messages from Spring/Jackson can echo request values, so they are never copied out.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final TransactionReferenceGenerator referenceGenerator;

    public GlobalExceptionHandler(TransactionReferenceGenerator referenceGenerator) {
        this.referenceGenerator = referenceGenerator;
    }

    /** Our own errors: bank unavailable, not found, blank header... */
    @ExceptionHandler(FdServiceException.class)
    public ResponseEntity<ApiErrorResponse> handleServiceException(FdServiceException ex, HttpServletRequest request) {
        List<FieldErrorDetail> errors = ex instanceof InvalidRequestException invalid
                ? invalid.getErrors()
                : List.of();
        return respond(request, ex.getHttpStatus(), ex.getReasonCode(), ex.getMessage(),
                ex.getRejectType(), ex.getTransactionRef(), errors, HttpHeaders.EMPTY);
    }

    /** Bean Validation failed on the JSON body: one error per field. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleBeanValidation(MethodArgumentNotValidException ex,
                                                                 HttpServletRequest request) {
        Map<String, String> firstMessagePerField = new TreeMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            firstMessagePerField.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        List<FieldErrorDetail> errors = firstMessagePerField.entrySet().stream()
                .map(entry -> new FieldErrorDetail(entry.getKey(), entry.getValue()))
                .toList();
        return validationError(request, errors);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingHeader(MissingRequestHeaderException ex,
                                                                HttpServletRequest request) {
        String header = ex.getHeaderName();
        return validationError(request, List.of(new FieldErrorDetail(header, header + " header is required")));
    }

    /** Body missing, not JSON, or a value of the wrong type (for example "tenureMonths": "abc"). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex,
                                                                 HttpServletRequest request) {
        List<FieldErrorDetail> errors = List.of();
        if (ex.getCause() instanceof MismatchedInputException mismatch) {
            String field = mismatch.getPath().stream()
                    .map(JsonMappingException.Reference::getFieldName)
                    .filter(Objects::nonNull)
                    .collect(Collectors.joining("."));
            if (!field.isEmpty()) {
                errors = List.of(new FieldErrorDetail(field, field + " has an invalid value or type"));
            }
        }
        return respond(request, HttpStatus.BAD_REQUEST, ReasonCodes.VALIDATION_ERROR,
                errors.isEmpty() ? "Request body is missing or malformed" : "Request validation failed",
                RejectType.HARD, null, errors, HttpHeaders.EMPTY);
    }

    /** Everything else: Spring's own 4xx errors (404, 405, 415...) and real bugs (500). */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex, HttpServletRequest request) {
        if (ex instanceof org.springframework.web.ErrorResponse springError
                && springError.getStatusCode().is4xxClientError()) {
            HttpStatusCode status = springError.getStatusCode();
            HttpStatus known = HttpStatus.resolve(status.value());
            String reasonCode = known != null ? known.name() : "BAD_REQUEST";
            String message = status.value() == HttpStatus.NOT_FOUND.value()
                    ? "Resource not found"
                    : "Request could not be processed";
            return respond(request, status, reasonCode, message, RejectType.HARD, null,
                    List.of(), springError.getHeaders());
        }
        // Only the class name is logged: exception messages can contain request data.
        log.error("Unexpected failure type={}", ex.getClass().getName());
        return respond(request, HttpStatus.INTERNAL_SERVER_ERROR, ReasonCodes.INTERNAL_ERROR,
                "Unexpected error", RejectType.SOFT, null, List.of(), HttpHeaders.EMPTY);
    }

    private ResponseEntity<ApiErrorResponse> validationError(HttpServletRequest request, List<FieldErrorDetail> errors) {
        return respond(request, HttpStatus.BAD_REQUEST, ReasonCodes.VALIDATION_ERROR,
                "Request validation failed", RejectType.HARD, null, errors, HttpHeaders.EMPTY);
    }

    private ResponseEntity<ApiErrorResponse> respond(HttpServletRequest request, HttpStatusCode status,
                                                     String reasonCode, String message, RejectType rejectType,
                                                     String transactionRef, List<FieldErrorDetail> errors,
                                                     HttpHeaders extraHeaders) {
        String ref = transactionRef != null ? transactionRef : referenceFromHeaders(request);
        RequestLogContext.record(request, ref, reasonCode);
        ApiErrorResponse body = new ApiErrorResponse(reasonCode, message, rejectType, ref, errors);
        return ResponseEntity.status(status).headers(extraHeaders).body(body);
    }

    /** For a failed POST the reference is still derivable from the two headers, which helps the caller. */
    private String referenceFromHeaders(HttpServletRequest request) {
        if (!"POST".equals(request.getMethod())) {
            return null;
        }
        String clientId = request.getHeader(HeaderNames.CLIENT_ID);
        String idempotencyKey = request.getHeader(HeaderNames.IDEMPOTENCY_KEY);
        if (clientId == null || clientId.isBlank() || idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        return referenceGenerator.generate(clientId, idempotencyKey);
    }
}
