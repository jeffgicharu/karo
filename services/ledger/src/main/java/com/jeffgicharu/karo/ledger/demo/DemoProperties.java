package com.jeffgicharu.karo.ledger.demo;

import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for the public demo's synthetic school.
 *
 * @param schoolId fixed so the gateway's demo accounts can refer to the school
 * @param mpesaShortCode the sandbox paybill the demo school collects into
 */
@ConfigurationProperties("karo.demo")
public record DemoProperties(UUID schoolId, String mpesaShortCode) {

    public DemoProperties {
        mpesaShortCode = mpesaShortCode != null ? mpesaShortCode : "600984";
    }
}
