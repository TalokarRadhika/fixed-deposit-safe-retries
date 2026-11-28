package com.eightbyte.fixeddeposit.connector;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import org.junit.jupiter.api.Test;

class BankFailureClassifierTest {

    @Test
    void readTimeoutsAreRecognisedEvenWhenWrapped() {
        assertThat(BankFailureClassifier.isReadTimeout(new SocketTimeoutException("Read timed out"))).isTrue();
        assertThat(BankFailureClassifier.isReadTimeout(
                new IOException("wrapper", new HttpTimeoutException("request timed out")))).isTrue();
    }

    @Test
    void connectTimeoutIsNotAReadTimeoutButIsAConnectFailure() {
        HttpConnectTimeoutException connectTimeout = new HttpConnectTimeoutException("connect timed out");

        assertThat(BankFailureClassifier.isReadTimeout(connectTimeout)).isFalse();
        assertThat(BankFailureClassifier.isConnectFailure(connectTimeout)).isTrue();
    }

    @Test
    void refusedConnectionIsAConnectFailure() {
        Throwable wrapped = new IOException("wrapper", new ConnectException("Connection refused"));

        assertThat(BankFailureClassifier.isConnectFailure(wrapped)).isTrue();
        assertThat(BankFailureClassifier.isReadTimeout(wrapped)).isFalse();
    }

    @Test
    void otherIoErrorsAreNeitherSoTheOutcomeIsTreatedAsUnknown() {
        IOException reset = new IOException("Connection reset");

        assertThat(BankFailureClassifier.isReadTimeout(reset)).isFalse();
        assertThat(BankFailureClassifier.isConnectFailure(reset)).isFalse();
    }
}
