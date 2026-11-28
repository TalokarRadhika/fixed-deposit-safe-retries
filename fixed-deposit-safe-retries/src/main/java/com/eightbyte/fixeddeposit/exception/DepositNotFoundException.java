package com.eightbyte.fixeddeposit.exception;

import com.eightbyte.fixeddeposit.constants.ReasonCodes;
import com.eightbyte.fixeddeposit.dto.RejectType;
import org.springframework.http.HttpStatus;

public class DepositNotFoundException extends FdServiceException {

    public DepositNotFoundException(String transactionRef) {
        super(HttpStatus.NOT_FOUND, ReasonCodes.NOT_FOUND, RejectType.HARD,
                "Deposit transaction not found", transactionRef, null);
    }
}
