package com.eightbyte.fixeddeposit.controller;

import com.eightbyte.fixeddeposit.constants.HeaderNames;
import com.eightbyte.fixeddeposit.dto.CreateDepositRequest;
import com.eightbyte.fixeddeposit.dto.DepositResponse;
import com.eightbyte.fixeddeposit.dto.DepositStatus;
import com.eightbyte.fixeddeposit.exception.InvalidRequestException;
import com.eightbyte.fixeddeposit.logging.RequestLogContext;
import com.eightbyte.fixeddeposit.service.DepositService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP layer only: read the request, call the service, choose the HTTP status. No business logic. */
@RestController
@RequestMapping("/v1/deposits")
public class DepositController {

    private final DepositService depositService;

    public DepositController(DepositService depositService) {
        this.depositService = depositService;
    }

    @PostMapping
    public ResponseEntity<DepositResponse> createDeposit(
            @RequestHeader(HeaderNames.IDEMPOTENCY_KEY) String idempotencyKey,
            @RequestHeader(HeaderNames.CLIENT_ID) String clientId,
            @Valid @RequestBody CreateDepositRequest request,
            HttpServletRequest httpRequest) {

        requireNotBlank(HeaderNames.IDEMPOTENCY_KEY, idempotencyKey);
        requireNotBlank(HeaderNames.CLIENT_ID, clientId);

        DepositResponse response = depositService.createDeposit(clientId, idempotencyKey, request);
        RequestLogContext.record(httpRequest, response.transactionRef(), response.status().name());

        // 202 means "accepted, result not known yet"; everything else the bank answered is 200
        HttpStatus httpStatus = response.status() == DepositStatus.PENDING ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(httpStatus).body(response);
    }

    @GetMapping("/{transactionRef}")
    public DepositResponse getDeposit(@PathVariable("transactionRef") String transactionRef,
                                      HttpServletRequest httpRequest) {
        RequestLogContext.record(httpRequest, transactionRef, null);
        DepositResponse response = depositService.getDeposit(transactionRef);
        RequestLogContext.record(httpRequest, response.transactionRef(), response.status().name());
        return response;
    }

    private static void requireNotBlank(String headerName, String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidRequestException(headerName, headerName + " header is required");
        }
    }
}
