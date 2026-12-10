package com.jeffgicharu.karo.ledger.demo;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for the public demo's synthetic schools.
 *
 * @param mpesaShortCode the sandbox paybill the demo school collects into
 */
@ConfigurationProperties("karo.demo")
public record DemoProperties(String mpesaShortCode) {

    public DemoProperties {
        mpesaShortCode = mpesaShortCode != null ? mpesaShortCode : "600980";
    }
}
