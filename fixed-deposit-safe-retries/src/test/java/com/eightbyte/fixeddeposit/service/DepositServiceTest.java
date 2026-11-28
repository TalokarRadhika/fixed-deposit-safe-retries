package com.eightbyte.fixeddeposit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.eightbyte.fixeddeposit.connector.BankConnector;
import com.eightbyte.fixeddeposit.connector.dto.BankCreateFdRequest;
import com.eightbyte.fixeddeposit.connector.dto.BankTransactionResponse;
import com.eightbyte.fixeddeposit.dto.CreateDepositRequest;
import com.eightbyte.fixeddeposit.dto.DepositResponse;
import com.eightbyte.fixeddeposit.dto.DepositStatus;
import com.eightbyte.fixeddeposit.exception.BankCircuitOpenException;
import com.eightbyte.fixeddeposit.exception.BankDuplicateTransactionException;
import com.eightbyte.fixeddeposit.exception.BankTimeoutException;
import com.eightbyte.fixeddeposit.exception.BankUnavailableException;
import com.eightbyte.fixeddeposit.exception.DepositNotFoundException;
import com.eightbyte.fixeddeposit.exception.FdServiceException;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Business flow tests with a mocked connector: no HTTP, no Spring. */
@ExtendWith(MockitoExtension.class)
class DepositServiceTest {

    private static final String CLIENT_ID = "novio";
    private static final String KEY = "key-1";

    @Mock
    private BankConnector bankConnector;

    private final TransactionReferenceGenerator referenceGenerator = new TransactionReferenceGenerator();
    private DepositService depositService;
    private String transactionRef;

    @BeforeEach
    void setUp() {
        depositService = new DepositService(bankConnector, referenceGenerator);
        transactionRef = referenceGenerator.generate(CLIENT_ID, KEY);
    }

    private static CreateDepositRequest request(long amount) {
        return new CreateDepositRequest("CUST-1001", "501234567890", BigDecimal.valueOf(amount), 12);
    }

    private static BankTransactionResponse bankSuccess(String ref) {
        return new BankTransactionResponse(ref, "SUCCESS", "FD9000001234", null);
    }

    @Test
    void existingBankTransactionIsReturnedAndCreateIsNeverCalled() {
        when(bankConnector.findTransaction(transactionRef)).thenReturn(Optional.of(bankSuccess(transactionRef)));

        DepositResponse response = depositService.createDeposit(CLIENT_ID, KEY, request(25000));

        assertThat(response.status()).isEqualTo(DepositStatus.SUCCESS);
        assertThat(response.fdAccountNumber()).isEqualTo("FD9000001234");
        assertThat(response.maskedSourceAccount()).isEqualTo("XXXXXXXX7890");
        verify(bankConnector, never()).createDeposit(any());
    }

    @Test
    void notFoundAtTheBankCallsCreateExactlyOnceWithTheDeterministicReference() {
        when(bankConnector.findTransaction(transactionRef)).thenReturn(Optional.empty());
        when(bankConnector.createDeposit(any())).thenReturn(bankSuccess(transactionRef));

        DepositResponse response = depositService.createDeposit(CLIENT_ID, KEY, request(25000));

        assertThat(response.status()).isEqualTo(DepositStatus.SUCCESS);
        ArgumentCaptor<BankCreateFdRequest> sent = ArgumentCaptor.forClass(BankCreateFdRequest.class);
        verify(bankConnector, times(1)).createDeposit(sent.capture());
        assertThat(sent.getValue().transactionRef()).isEqualTo(transactionRef);
        assertThat(sent.getValue().amount()).isEqualByComparingTo("25000");
        assertThat(sent.getValue().sourceAccount()).isEqualTo("501234567890"); // the bank needs the real number
    }

    @Test
    void businessRejectionIsReturnedAsFailedWithReasonCode() {
        when(bankConnector.findTransaction(transactionRef)).thenReturn(Optional.empty());
        when(bankConnector.createDeposit(any()))
                .thenReturn(new BankTransactionResponse(transactionRef, "FAILED", null, "INSUFFICIENT_FUNDS"));

        DepositResponse response = depositService.createDeposit(CLIENT_ID, KEY, request(13));

        assertThat(response.status()).isEqualTo(DepositStatus.FAILED);
        assertThat(response.reasonCode()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(response.fdAccountNumber()).isNull();
    }

    @Test
    void createTimeoutGivesPendingInsteadOfAnError() {
        when(bankConnector.findTransaction(transactionRef)).thenReturn(Optional.empty());
        when(bankConnector.createDeposit(any())).thenThrow(new BankTimeoutException(null));

        DepositResponse response = depositService.createDeposit(CLIENT_ID, KEY, request(999));

        assertThat(response.status()).isEqualTo(DepositStatus.PENDING);
        assertThat(response.transactionRef()).isEqualTo(transactionRef);
        assertThat(response.fdAccountNumber()).isNull();
        verify(bankConnector, times(1)).createDeposit(any()); // never repeated
    }

    @Test
    void retryAfterTimeoutFindsTheRecordedSuccessAndDoesNotCreateAgain() {
        when(bankConnector.findTransaction(transactionRef)).thenReturn(Optional.of(bankSuccess(transactionRef)));

        DepositResponse response = depositService.createDeposit(CLIENT_ID, KEY, request(999));

        assertThat(response.status()).isEqualTo(DepositStatus.SUCCESS);
        verify(bankConnector, never()).createDeposit(any());
    }

    @Test
    void duplicateReportedByBankMeansReadTheExistingTransaction() {
        when(bankConnector.findTransaction(transactionRef))
                .thenReturn(Optional.empty(), Optional.of(bankSuccess(transactionRef)));
        when(bankConnector.createDeposit(any())).thenThrow(new BankDuplicateTransactionException());

        DepositResponse response = depositService.createDeposit(CLIENT_ID, KEY, request(25000));

        assertThat(response.status()).isEqualTo(DepositStatus.SUCCESS);
        verify(bankConnector, times(1)).createDeposit(any());
    }

    @Test
    void bankDownOnCreateIsReportedWithTheTransactionRef() {
        when(bankConnector.findTransaction(transactionRef)).thenReturn(Optional.empty());
        when(bankConnector.createDeposit(any())).thenThrow(new BankUnavailableException());

        assertThatThrownBy(() -> depositService.createDeposit(CLIENT_ID, KEY, request(500)))
                .isInstanceOf(BankUnavailableException.class)
                .satisfies(ex -> assertThat(((FdServiceException) ex).getTransactionRef()).isEqualTo(transactionRef));
    }

    @Test
    void openCircuitDuringTheStatusCheckStopsBeforeCreate() {
        when(bankConnector.findTransaction(transactionRef)).thenThrow(new BankCircuitOpenException(null));

        assertThatThrownBy(() -> depositService.createDeposit(CLIENT_ID, KEY, request(25000)))
                .isInstanceOf(BankUnavailableException.class);
        verify(bankConnector, never()).createDeposit(any());
    }

    @Test
    void statusReadTimeoutIsAnErrorNotPending() {
        // PENDING is only for a timed-out CREATE. If even the status read times out, nothing was created.
        when(bankConnector.findTransaction(transactionRef)).thenThrow(new BankTimeoutException(null));

        assertThatThrownBy(() -> depositService.createDeposit(CLIENT_ID, KEY, request(25000)))
                .isInstanceOf(BankUnavailableException.class);
        verify(bankConnector, never()).createDeposit(any());
    }

    @Test
    void getDepositReturnsTheBanksResultWithoutAnAccountNumber() {
        when(bankConnector.findTransaction(transactionRef)).thenReturn(Optional.of(bankSuccess(transactionRef)));

        DepositResponse response = depositService.getDeposit(transactionRef);

        assertThat(response.status()).isEqualTo(DepositStatus.SUCCESS);
        assertThat(response.maskedSourceAccount()).isNull();
    }

    @Test
    void getDepositForUnknownReferenceThrowsNotFound() {
        when(bankConnector.findTransaction("FDunknown")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> depositService.getDeposit("FDunknown"))
                .isInstanceOf(DepositNotFoundException.class);
    }
}
