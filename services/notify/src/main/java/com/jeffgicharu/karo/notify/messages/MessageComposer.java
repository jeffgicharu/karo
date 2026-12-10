package com.jeffgicharu.karo.notify.messages;

import com.jeffgicharu.karo.events.AllocationReversed;
import com.jeffgicharu.karo.events.FeeReminderRequested;
import com.jeffgicharu.karo.events.GuardianContact;
import com.jeffgicharu.karo.events.PaymentAllocated;
import com.jeffgicharu.karo.events.PaymentChannel;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Turns a change to a student's account into one message per guardian, in each guardian's language. */
public class MessageComposer {

    /** A reminder that cannot go out within two days is stale: the balance has probably changed. */
    static final Duration REMINDER_LIFETIME = Duration.ofHours(48);

    private final SmsTemplates templates;

    public MessageComposer(SmsTemplates templates) {
        this.templates = templates;
    }

    public List<Outgoing> receipt(PaymentAllocated event) {
        return event.guardians().stream()
                .map(guardian -> {
                    String language = language(guardian);
                    String via = event.channel() == PaymentChannel.MPESA_C2B ? "via.mpesa" : "via.bank";
                    String body = templates.render(
                            language,
                            "receipt",
                            Map.of(
                                    "school", event.schoolName(),
                                    "amount", money(event.amountMinor()),
                                    "student", event.studentName(),
                                    "admission", event.admissionNumber(),
                                    "via",
                                            templates.render(
                                                    language, via, Map.of("reference", event.externalReference())),
                                    "balance", balance(language, event.balanceAfterMinor()),
                                    "receipt", event.receiptNumber()));
                    return new Outgoing(
                            event.schoolId(),
                            MessageKind.RECEIPT,
                            "receipt:" + event.allocationId() + ":" + guardian.phone(),
                            guardian,
                            language,
                            body,
                            null);
                })
                .toList();
    }

    public List<Outgoing> reversal(AllocationReversed event) {
        return event.guardians().stream()
                .map(guardian -> {
                    String language = language(guardian);
                    String body = templates.render(
                            language,
                            "reversal",
                            Map.of(
                                    "school", event.schoolName(),
                                    "amount", money(event.amountMinor()),
                                    "receipt", String.valueOf(event.receiptNumber()),
                                    "student", event.studentName(),
                                    "balance", balance(language, event.balanceAfterMinor())));
                    return new Outgoing(
                            event.schoolId(),
                            MessageKind.REVERSAL,
                            "reversal:" + event.allocationId() + ":" + guardian.phone(),
                            guardian,
                            language,
                            body,
                            null);
                })
                .toList();
    }

    public List<Outgoing> reminder(FeeReminderRequested event) {
        return event.guardians().stream()
                .map(guardian -> {
                    String language = language(guardian);
                    boolean paybill =
                            event.paybill() != null && !event.paybill().isBlank();
                    String body = templates.render(
                            language,
                            paybill ? "reminder" : "reminder.no-paybill",
                            Map.of(
                                    "school", event.schoolName(),
                                    "student", event.studentName(),
                                    "admission", event.admissionNumber(),
                                    "amount", money(event.balanceMinor()),
                                    "paybill", paybill ? event.paybill() : "",
                                    "account", event.accountReference()));
                    return new Outgoing(
                            event.schoolId(),
                            MessageKind.REMINDER,
                            "reminder:" + event.reminderRunId() + ":" + event.studentId() + ":" + guardian.phone(),
                            guardian,
                            language,
                            body,
                            event.requestedAt().plus(REMINDER_LIFETIME));
                })
                .toList();
    }

    private String balance(String language, long balanceMinor) {
        if (balanceMinor > 0) {
            return templates.render(language, "balance.owing", Map.of("balance", money(balanceMinor)));
        }
        if (balanceMinor < 0) {
            return templates.render(language, "balance.credit", Map.of("balance", money(-balanceMinor)));
        }
        return templates.render(language, "balance.clear", Map.of());
    }

    /** 1500000 cents becomes "15,000"; 1500050 becomes "15,000.50". */
    static String money(long minor) {
        var format =
                new DecimalFormat(minor % 100 == 0 ? "#,##0" : "#,##0.00", DecimalFormatSymbols.getInstance(Locale.UK));
        return format.format(minor / 100.0);
    }

    private static String language(GuardianContact guardian) {
        return SmsTemplates.LANGUAGES.contains(guardian.language()) ? guardian.language() : "en";
    }

    /**
     * A message ready to queue.
     *
     * @param dedupeKey the same purpose and recipient always give the same key, so a re-delivered event never
     *     sends a second message
     * @param expiresAt when the message stops being worth sending; null for never
     */
    public record Outgoing(
            UUID schoolId,
            MessageKind kind,
            String dedupeKey,
            GuardianContact recipient,
            String language,
            String body,
            java.time.Instant expiresAt) {}
}
