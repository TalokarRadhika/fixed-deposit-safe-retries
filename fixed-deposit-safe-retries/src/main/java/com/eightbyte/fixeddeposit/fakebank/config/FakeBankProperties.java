package com.eightbyte.fixeddeposit.fakebank.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Settings of the fake bank only. Bound from "fake-bank.*". */
@ConfigurationProperties(prefix = "fake-bank")
public record FakeBankProperties(@DefaultValue("5s") Duration slowResponseDelay) {
}
