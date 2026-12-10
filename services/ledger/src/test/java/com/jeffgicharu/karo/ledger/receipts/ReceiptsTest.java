package com.jeffgicharu.karo.ledger.receipts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.PaymentReception;
import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.review.ReviewQueue;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@AutoConfigureMockMvc
@Import({KaroContainers.class, TestTokens.Trust.class})
class ReceiptsTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    PaymentReception reception;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    StudentDirectory directory;

    @Autowired
    Billing billing;

    @Autowired
    ReviewQueue queue;

    @Autowired
    JdbcClient jdbc;

    UUID school;
    String paybill;
    String parentPhone;
    UUID allocation;

    @BeforeEach
    void paid() {
        school = onboarding.createSchool("Mwangaza Academy", "receipts-" + UUID.randomUUID());
        paybill = String.valueOf(600_000 + (int) (Math.random() * 99_999));
        onboarding.addPaybill(school, paybill);
        parentPhone = "2547" + (10_000_000 + (int) (Math.random() * 89_999_999));
        directory.enrolOrUpdate(
                school,
                new StudentDirectory.Enrolment(
                        "MA-2024-0031",
                        "Faith Wanjiru Mwangi",
                        "Grade 6",
                        "West",
                        List.of(new StudentDirectory.GuardianDetails("James Mwangi", parentPhone, "Father")),
                        List.of()));
        UUID student = jdbc.sql("select id from student where school_id = :s")
                .param("s", school)
                .query(UUID.class)
                .single();
        billing.charge(school, student, "Term 1 tuition", 2_900_000, "test");
        reception.receive(
                UUID.randomUUID(),
                new PaymentReceived(
                        UUID.randomUUID(),
                        PaymentChannel.MPESA_C2B,
                        paybill,
                        "QK7ABC1234",
                        "MA-2024-0031",
                        1_500_000,
                        "KES",
                        Instant.parse("2027-01-06T07:00:00Z"),
                        "JAMES MWANGI",
                        null,
                        null,
                        null));
        allocation = jdbc.sql("select id from payment_allocation where school_id = :s")
                .param("s", school)
                .query(UUID.class)
                .single();
    }

    @Test
    void givesTheBursarAPrintableReceipt() throws Exception {
        var response = mvc.perform(get("/receipts/{id}", allocation).header("Authorization", TestTokens.bursar(school)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", "inline; filename=\"RCT-000001.pdf\""))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn()
                .getResponse();

        String text = text(response.getContentAsByteArray());
        assertThat(text)
                .contains("Mwangaza Academy")
                .contains("RCT-000001")
                .contains("Faith Wanjiru Mwangi")
                .contains("Grade 6 West")
                .contains("KES 15,000.00")
                .contains("Fifteen thousand shillings only")
                .contains("M-Pesa, reference QK7ABC1234")
                .contains("6 January 2027, 10:00")
                .contains("Balance after this payment")
                .contains("KES 14,000.00")
                .doesNotContain("REVERSED");
    }

    @Test
    void marksAReversedReceipt() throws Exception {
        queue.reverseAllocation(school, allocation, "Paid for the wrong child", "staff:test");

        byte[] pdf = mvc.perform(get("/receipts/{id}", allocation).header("Authorization", TestTokens.bursar(school)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsByteArray();

        assertThat(text(pdf)).contains("REVERSED").contains("no longer stands");
    }

    @Test
    void printsAStatementForStaffAndForTheRightParentOnly() throws Exception {
        UUID student = jdbc.sql("select id from student where school_id = :s")
                .param("s", school)
                .query(UUID.class)
                .single();

        byte[] pdf = mvc.perform(
                        get("/students/{id}/statement.pdf", student).header("Authorization", TestTokens.bursar(school)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", "inline; filename=\"statement-MA-2024-0031.pdf\""))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        assertThat(text(pdf))
                .contains("Statement of account")
                .contains("Faith Wanjiru Mwangi")
                .contains("Term 1 tuition")
                .contains("Payment QK7ABC1234")
                .contains("29,000.00")
                .contains("Balance owed")
                .contains("14,000.00")
                .contains("business number " + paybill)
                .contains("Page 1 of 1");

        mvc.perform(get("/parent/children/{id}/statement.pdf", student)
                        .header("Authorization", TestTokens.parent(parentPhone)))
                .andExpect(status().isOk());
        mvc.perform(get("/parent/children/{id}/statement.pdf", student)
                        .header("Authorization", TestTokens.parent("254799999998")))
                .andExpect(status().isNotFound());
    }

    @Test
    void showsAParentOnlyTheirOwnChildrensReceipts() throws Exception {
        mvc.perform(get("/parent/receipts/{id}", allocation).header("Authorization", TestTokens.parent(parentPhone)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"));
        mvc.perform(get("/parent/receipts/{id}", allocation).header("Authorization", TestTokens.parent("254799999999")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/receipts/{id}", allocation).header("Authorization", TestTokens.bursar(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/receipts/{id}", allocation).header("Authorization", TestTokens.parent(parentPhone)))
                .andExpect(status().isForbidden());
    }

    private static String text(byte[] pdf) throws Exception {
        try (var document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }
}
