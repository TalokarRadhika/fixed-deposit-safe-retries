package com.eightbyte.fixeddeposit.fakebank.controller;

import com.eightbyte.fixeddeposit.fakebank.dto.FakeBankCreateRequest;
import com.eightbyte.fixeddeposit.fakebank.dto.FakeBankErrorResponse;
import com.eightbyte.fixeddeposit.fakebank.dto.FakeBankTransactionResponse;
import com.eightbyte.fixeddeposit.fakebank.service.FakeBankDuplicateTransactionException;
import com.eightbyte.fixeddeposit.fakebank.service.FakeBankService;
import com.eightbyte.fixeddeposit.fakebank.service.FakeBankUnavailableException;
import jakarta.validation.Valid;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The fake bank's HTTP API. The deposit service calls it with a real HTTP client, like any external bank. */
@RestController
@RequestMapping("/fake-bank")
public class FakeBankController {

    private final FakeBankService fakeBankService;

    public FakeBankController(FakeBankService fakeBankService) {
        this.fakeBankService = fakeBankService;
    }

    @PostMapping("/fd")
    public FakeBankTransactionResponse createFd(@Valid @RequestBody FakeBankCreateRequest request) {
        return fakeBankService.createFd(request);
    }

    @GetMapping("/transactions/{transactionRef}")
    public ResponseEntity<?> getTransaction(@PathVariable("transactionRef") String transactionRef) {
        Optional<FakeBankTransactionResponse> found = fakeBankService.findTransaction(transactionRef);
        if (found.isPresent()) {
            return ResponseEntity.ok(found.get());
        }
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new FakeBankErrorResponse("NOT_FOUND"));
    }

    @ExceptionHandler(FakeBankDuplicateTransactionException.class)
    public ResponseEntity<FakeBankErrorResponse> handleDuplicate() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new FakeBankErrorResponse("DUPLICATE_TRANSACTION"));
    }

    @ExceptionHandler(FakeBankUnavailableException.class)
    public ResponseEntity<FakeBankErrorResponse> handleBankDown() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new FakeBankErrorResponse("BANK_DOWN"));
    }
}
