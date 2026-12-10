package com.jeffgicharu.karo.ledger.adapter.in.web;

import com.jeffgicharu.karo.ledger.billing.FeeReminders;
import com.jeffgicharu.karo.security.KaroPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Fee reminders to families, sent by text message. */
@RestController
@PreAuthorize("hasAnyRole('BURSAR', 'SCHOOL_ADMIN')")
@Tag(name = "Reminders")
class ReminderController {

    private final FeeReminders reminders;

    ReminderController(FeeReminders reminders) {
        this.reminders = reminders;
    }

    @PostMapping("/reminders")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(
            summary = "Remind families who owe at least an amount (in cents)",
            description = "At most once a day per school. Messages respect quiet hours, so some go out later.")
    FeeReminders.ReminderRun remind(
            @AuthenticationPrincipal KaroPrincipal caller, @Valid @RequestBody ReminderRequest request) {
        return reminders.remind(caller.requireSchool(), request.minimumBalanceMinor(), caller.subject());
    }

    record ReminderRequest(@Min(100) long minimumBalanceMinor) {}
}
