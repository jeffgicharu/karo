package com.jeffgicharu.karo.notify.messages;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.events.AllocationReversed;
import com.jeffgicharu.karo.events.FeeReminderRequested;
import com.jeffgicharu.karo.events.GuardianContact;
import com.jeffgicharu.karo.events.PaymentAllocated;
import com.jeffgicharu.karo.events.PaymentChannel;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class MessageComposerTest {

    static final GuardianContact JAMES = new GuardianContact("James Mwangi", "254700000103", "en");
    static final GuardianContact AMINA = new GuardianContact("Amina Abdi", "254700000104", "sw");

    final MessageComposer composer = new MessageComposer(new SmsTemplates());

    @Test
    void writesAReceiptInEachGuardiansLanguage() {
        var messages = composer.receipt(allocated("Mwangaza Academy", "Faith Wanjiru Mwangi", 1_500_000, 1_400_000));

        assertThat(messages)
                .extracting(MessageComposer.Outgoing::body)
                .containsExactly(
                        "Mwangaza Academy: KES 15,000 received for Faith Wanjiru Mwangi (MA-2024-0031), M-Pesa QK7ABC1234."
                                + " Balance KES 14,000. Receipt RCT-000123.",
                        "Mwangaza Academy: Tumepokea KES 15,000 kwa Faith Wanjiru Mwangi (MA-2024-0031), M-Pesa QK7ABC1234."
                                + " Salio KES 14,000. Risiti RCT-000123.");
        assertThat(messages).extracting(MessageComposer.Outgoing::dedupeKey).doesNotHaveDuplicates();
    }

    @Test
    void saysWhenFeesAreFullyPaidOrInCredit() {
        assertThat(composer.receipt(allocated("Mwangaza Academy", "Joy Chebet", 2_650_050, 0))
                        .getFirst()
                        .body())
                .contains("KES 26,500.50")
                .contains("Fees fully paid.");
        assertThat(composer.receipt(allocated("Mwangaza Academy", "Joy Chebet", 2_700_000, -50_000))
                        .get(1)
                        .body())
                .contains("Ziada KES 500.");
    }

    @Test
    void keepsEveryMessageInPlainCharactersAndShortForRealisticNames() {
        String longSchool = "St. Bakhita Kiriri Girls Secondary School";
        String longName = "Wanjiku Nyambura Kamau-Odhiambo";
        Stream<MessageComposer.Outgoing> all = Stream.of(
                        composer.receipt(allocated(longSchool, longName, 12_345_650, 9_876_500)),
                        composer.reversal(reversed(longSchool, longName)),
                        composer.reminder(reminder(longSchool, longName, "600984")),
                        composer.reminder(reminder(longSchool, longName, null)))
                .flatMap(List::stream);

        assertThat(all).allSatisfy(message -> {
            assertThat(SmsText.isGsm(message.body())).as(message.body()).isTrue();
            assertThat(SmsText.segments(message.body())).as(message.body()).isLessThanOrEqualTo(2);
        });
        assertThat(composer.receipt(allocated("Mwangaza Academy", "Achieng Otieno", 1_850_000, 0)))
                .as("a typical receipt is one message")
                .allSatisfy(
                        message -> assertThat(SmsText.segments(message.body())).isEqualTo(1));
    }

    @Test
    void letsAReminderExpireAfterTwoDays() {
        var event = reminder("Mwangaza Academy", "Brian Kiprotich", "600984");

        assertThat(composer.reminder(event))
                .allSatisfy(message -> assertThat(message.expiresAt())
                        .isEqualTo(event.requestedAt().plus(MessageComposer.REMINDER_LIFETIME)));
        assertThat(composer.reminder(event).getFirst().body())
                .isEqualTo("Mwangaza Academy: Brian Kiprotich (MA-2024-0031) has a fee balance of KES 29,000."
                        + " Pay via M-Pesa paybill 600984, account MA-2024-0031. Thank you.");
    }

    @Test
    void formatsShillingsWithThousandsSeparators() {
        assertThat(MessageComposer.money(100)).isEqualTo("1");
        assertThat(MessageComposer.money(123_456_789)).isEqualTo("1,234,567.89");
    }

    private static PaymentAllocated allocated(String school, String student, long amount, long balanceAfter) {
        return new PaymentAllocated(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                school,
                UUID.randomUUID(),
                "MA-2024-0031",
                student,
                amount,
                "KES",
                balanceAfter,
                "RCT-000123",
                PaymentChannel.MPESA_C2B,
                "QK7ABC1234",
                Instant.parse("2027-01-06T07:00:00Z"),
                Instant.parse("2027-01-06T07:00:01Z"),
                List.of(JAMES, AMINA));
    }

    private static AllocationReversed reversed(String school, String student) {
        return new AllocationReversed(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                school,
                UUID.randomUUID(),
                "MA-2024-0031",
                student,
                12_345_650,
                "KES",
                22_222_200,
                "RCT-000123",
                Instant.parse("2027-01-06T09:00:00Z"),
                List.of(JAMES, AMINA));
    }

    private static FeeReminderRequested reminder(String school, String student, String paybill) {
        return new FeeReminderRequested(
                UUID.randomUUID(),
                UUID.randomUUID(),
                school,
                UUID.randomUUID(),
                "MA-2024-0031",
                student,
                2_900_000,
                "KES",
                paybill,
                "MA-2024-0031",
                Instant.parse("2027-01-06T09:00:00Z"),
                List.of(JAMES, AMINA));
    }
}
