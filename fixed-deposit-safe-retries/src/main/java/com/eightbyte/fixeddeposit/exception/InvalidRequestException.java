package com.eightbyte.fixeddeposit.exception;

import com.eightbyte.fixeddeposit.constants.ReasonCodes;
import com.eightbyte.fixeddeposit.dto.FieldErrorDetail;
import com.eightbyte.fixeddeposit.dto.RejectType;
import java.util.List;
import org.springframework.http.HttpStatus;

/** Input problem found by our own code (for example a blank header). HARD: same input will fail again. */
public class InvalidRequestException extends FdServiceException {

    private final List<FieldErrorDetail> errors;

    public InvalidRequestException(String field, String message) {
        super(HttpStatus.BAD_REQUEST, ReasonCodes.VALIDATION_ERROR, RejectType.HARD,
                "Request validation failed", null, null);
        this.errors = List.of(new FieldErrorDetail(field, message));
    }

    public List<FieldErrorDetail> getErrors() {
        return errors;
    }
}
