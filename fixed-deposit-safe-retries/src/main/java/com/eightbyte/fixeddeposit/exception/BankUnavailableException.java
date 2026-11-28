package com.eightbyte.fixeddeposit.exception;

import com.eightbyte.fixeddeposit.constants.ReasonCodes;
import com.eightbyte.fixeddeposit.dto.RejectType;
import org.springframework.http.HttpStatus;

/** The bank cannot be used right now (503, connection failure, timeout, open circuit). SOFT: retry later. */
public class BankUnavailableException extends FdServiceException {

    public BankUnavailableException() {
        this(null);
    }

    public BankUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, ReasonCodes.BANK_UNAVAILABLE, RejectType.SOFT,
                "Bank system is unavailable", null, cause);
    }
}
