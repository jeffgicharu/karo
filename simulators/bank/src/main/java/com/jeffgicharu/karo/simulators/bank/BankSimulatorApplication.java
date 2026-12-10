package com.jeffgicharu.karo.simulators.bank;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Harambee Bank, a simulated legacy bank. It exposes a SOAP statement feed like the ones many Kenyan banks
 * still run, so Karo's bank feed adapter talks to a real SOAP service. Not part of the product.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class BankSimulatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(BankSimulatorApplication.class, args);
    }
}
