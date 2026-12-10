package com.jeffgicharu.karo.simulators.bank.traffic;

import java.net.URI;
import java.time.LocalTime;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The demo's daily traffic: families paying the school by M-Pesa, which Safaricom reports to intake's C2B
 * callback, and the odd deposit at the bank, which intake collects from the statement feed.
 *
 * @param intakeUrl where intake's C2B callbacks are, on the private network
 * @param ledgerUrl where the ledger's demo balances are, on the private network
 * @param callbackToken the secret in the callback path, as registered with Safaricom
 * @param paybill the demo school's paybill
 * @param paymentsPerDay M-Pesa payments on an ordinary school day; more around term starts, fewer at weekends
 * @param depositsPerWeek bank deposits in an ordinary week
 */
@ConfigurationProperties("harambee.traffic")
public record TrafficProperties(
        boolean enabled,
        URI intakeUrl,
        URI ledgerUrl,
        String callbackToken,
        String paybill,
        Double paymentsPerDay,
        Double depositsPerWeek,
        LocalTime opensAt,
        LocalTime closesAt,
        ZoneId zone) {

    public TrafficProperties {
        intakeUrl = intakeUrl != null ? intakeUrl : URI.create("http://localhost:9110");
        ledgerUrl = ledgerUrl != null ? ledgerUrl : URI.create("http://localhost:9120");
        paybill = paybill != null ? paybill : "600984";
        paymentsPerDay = paymentsPerDay != null ? paymentsPerDay : 14.0;
        depositsPerWeek = depositsPerWeek != null ? depositsPerWeek : 3.0;
        opensAt = opensAt != null ? opensAt : LocalTime.of(7, 0);
        closesAt = closesAt != null ? closesAt : LocalTime.of(20, 0);
        zone = zone != null ? zone : ZoneId.of("Africa/Nairobi");
    }
}
