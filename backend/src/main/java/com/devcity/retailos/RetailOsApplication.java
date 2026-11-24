package com.devcity.retailos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** The one RetailOS backend application: every module runs inside it (ADR-001). */
@SpringBootApplication
@ConfigurationPropertiesScan
public class RetailOsApplication {

    public static void main(String[] args) {
        SpringApplication.run(RetailOsApplication.class, args);
    }
}
