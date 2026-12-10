package com.jeffgicharu.karo.intake.adapter.in.mpesa;

import com.jeffgicharu.karo.intake.application.PaymentIntake;
import com.jeffgicharu.karo.intake.domain.InvalidPaymentException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The validation and confirmation URLs registered with Safaricom for each school's paybill.
 *
 * <p>Daraja does not sign its callbacks, so the URLs carry a long random token that only Safaricom knows;
 * a request with the wrong token gets a 404 as if the path did not exist.
 */
@RestController
@RequestMapping(path = "/c2b/{token}", produces = MediaType.APPLICATION_JSON_VALUE)
class DarajaC2bController {

    private static final Logger log = LoggerFactory.getLogger(DarajaC2bController.class);

    private final PaymentIntake intake;
    private final JsonMapper json;
    private final byte[] expectedToken;

    DarajaC2bController(PaymentIntake intake, JsonMapper json, DarajaProperties properties) {
        this.intake = intake;
        this.json = json;
        this.expectedToken = properties.callbackToken().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Safaricom asks whether to accept a payment before completing it. Karo always accepts: refusing would
     * bounce a parent's fees back to them over a typo in the account number. Payments that cannot be
     * matched go to the bursar's review queue instead.
     */
    @PostMapping("/validate")
    C2bResponse validate(@PathVariable String token, @RequestBody String body) {
        requireToken(token);
        return C2bResponse.accepted();
    }

    /** Safaricom reports a completed payment. Repeats of the same transaction are accepted and ignored. */
    @PostMapping("/confirm")
    C2bResponse confirm(@PathVariable String token, @RequestBody String body) {
        requireToken(token);
        C2bNotification notification = parse(body);
        intake.accept(C2bNotificationMapper.toIncomingPayment(notification, body));
        return C2bResponse.accepted();
    }

    private C2bNotification parse(String body) {
        try {
            return json.readValue(body, C2bNotification.class);
        } catch (JacksonException e) {
            throw new InvalidPaymentException("Body is not a C2B notification");
        }
    }

    private void requireToken(String token) {
        if (!MessageDigest.isEqual(expectedToken, token.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @ExceptionHandler(InvalidPaymentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    C2bResponse rejectInvalid(InvalidPaymentException e) {
        log.warn("Rejected malformed C2B notification: {}", e.getMessage());
        return new C2bResponse("C2B00016", "Rejected: " + e.getMessage());
    }
}
