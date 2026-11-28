package com.eightbyte.fixeddeposit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class FixedDepositApplication {

    public static void main(String[] args) {
        SpringApplication.run(FixedDepositApplication.class, args);
    }
}
