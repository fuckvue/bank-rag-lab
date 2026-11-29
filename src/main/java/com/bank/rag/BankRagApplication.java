package com.bank.rag;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class BankRagApplication {

    public static void main(String[] args) {
        SpringApplication.run(BankRagApplication.class, args);
    }
}
