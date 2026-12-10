package com.jeffgicharu.karo.notify.sms;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Messages other Karo services need delivered straight away, such as sign-in codes. Requires a service
 * token; the gateway never routes this path from outside.
 */
@RestController
@PreAuthorize("hasRole('SERVICE')")
class InternalSmsController {

    private final SmsSender sms;
    private final MeterRegistry meters;

    InternalSmsController(SmsSender sms, MeterRegistry meters) {
        this.sms = sms;
        this.meters = meters;
    }

    @PostMapping("/internal/sms")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String, String> send(@Valid @RequestBody Message message) {
        String id = sms.send(message.to(), message.text()).messageId();
        meters.counter("karo.notify.sms", "purpose", message.purpose().name()).increment();
        return Map.of("messageId", id);
    }

    enum Purpose {
        SIGN_IN_CODE
    }

    record Message(
            @NotBlank @Pattern(regexp = "254[17]\\d{8}") String to,
            @NotBlank @Size(max = 459) String text,
            @NotNull Purpose purpose) {}
}
