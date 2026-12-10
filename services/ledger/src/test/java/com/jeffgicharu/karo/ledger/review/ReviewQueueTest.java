package com.jeffgicharu.karo.ledger.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.LedgerAccounts;
import com.jeffgicharu.karo.ledger.application.PaymentReception;
import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.application.Students;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Messy payments through the matching rules, then the bursar's decisions in the review queue. */
@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@AutoConfigureMockMvc
@Import({KaroContainers.class, TestTokens.Trust.class})
class ReviewQueueTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    PaymentReception reception;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    StudentDirectory directory;

    @Autowired
    Students students;

    @Autowired
    LedgerAccounts accounts;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    JsonMapper json;

    UUID school;
    String paybill;
    String bursar;
    UUID faith;
    UUID kevin;
    UUID halima;

    @BeforeEach
    void school() {
        school = onboarding.createSchool("Mwangaza Academy", "mw-" + UUID.randomUUID());
        paybill = String.valueOf(600_000 + (int) (Math.random() * 99_999));
        onboarding.addPaybill(school, paybill);
        bursar = TestTokens.bursar(school);
        faith = enrol("MA-2024-0031", "Faith Wanjiru Mwangi", "James Mwangi", "0700000103");
        kevin = enrol("MA-2024-0032", "Kevin Mwangi", "James Mwangi", "0700000103");
        halima = enrol("MA-2022-0219", "Halima Abdi", "Amina Abdi", "0700000104");
    }

    @Test
    void appliesConfidentFuzzyMatchesAutomaticallyAndExplainsWhy() throws Exception {
        UUID payment = receive("halima", "254700000104", 2_000_000);

        mvc.perform(get("/payments/{id}", payment).header("Authorization", bursar))
                .andExpect(jsonPath("$.payment.status").value("MATCHED"))
                .andExpect(jsonPath("$.allocations[0].fullName").value("Halima Abdi"))
                .andExpect(jsonPath("$.allocations[0].method").value("RULE"))
                .andExpect(jsonPath("$.allocations[0].decidedBy").value("system:matching"))
                .andExpect(jsonPath("$.allocations[0].confidence").value(0.916))
                .andExpect(jsonPath("$.allocations[0].reason")
                        .value(org.hamcrest.Matchers.containsString("guardian's phone")));
    }

    @Test
    void appliesAnExactAdmissionNumberEvenFromAPhoneSharedWithASibling() throws Exception {
        UUID payment = receive("MA-2024-0032", "254700000103", 500_000);

        mvc.perform(get("/payments/{id}", payment).header("Authorization", bursar))
                .andExpect(jsonPath("$.payment.status").value("MATCHED"))
                .andExpect(jsonPath("$.allocations[0].fullName").value("Kevin Mwangi"))
                .andExpect(jsonPath("$.allocations[0].method").value("EXACT_REFERENCE"));
    }

    @Test
    void queuesASiblingSplitForTheBursarToApprove() throws Exception {
        UUID payment = receive("mwangi kids", "254700000103", 0); // amount set to their combined balance below

        JsonNode queue = read(get("/review-queue"));
        JsonNode item = find(queue, payment);
        assertThat(item.get("status").asString()).isEqualTo("UNMATCHED");
        JsonNode split = item.get("suggestions").get(0);
        assertThat(split.get("shares")).hasSize(2);

        mvc.perform(post("/payments/{id}/allocations", payment)
                        .header("Authorization", bursar)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shares": [{"studentId": "%s", "amountMinor": 2000000}, {"studentId": "%s", "amountMinor": 2000000}],
                                 "reason": "Father confirmed by phone: half each", "suggestionId": "%s"}""".formatted(faith, kevin, split.get("id").asString())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.payment.status").value("MATCHED"))
                .andExpect(jsonPath("$.allocations.length()").value(2))
                .andExpect(jsonPath("$.allocations[0].reason").value("Father confirmed by phone: half each"));
        assertThat(balance(faith)).isZero();
        assertThat(balance(kevin)).isZero();
    }

    @Test
    void reversesAMistakeWithoutEditingHistory() throws Exception {
        UUID payment = receive("halima", "254700000104", 2_000_000);
        String allocation = read(get("/payments/{id}", payment))
                .get("allocations")
                .get(0)
                .get("id")
                .asString();
        long entriesBefore = jdbc.sql("select count(*) from journal_entry where school_id = :s")
                .param("s", school)
                .query(Long.class)
                .single();

        mvc.perform(post("/allocations/{id}/reversal", allocation)
                        .header("Authorization", bursar)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Paid for the wrong child; parent called\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/payments/{id}", payment).header("Authorization", bursar))
                .andExpect(jsonPath("$.payment.status").value("UNMATCHED"))
                .andExpect(jsonPath("$.allocations[0].reversedAt").exists())
                .andExpect(jsonPath("$.decisions[0].action").value("ALLOCATION_REVERSED"))
                .andExpect(jsonPath("$.decisions[0].reason").value("Paid for the wrong child; parent called"));
        assertThat(balance(halima)).as("back to what she owed").isEqualTo(2_000_000);
        assertThat(jdbc.sql("select count(*) from journal_entry where school_id = :s")
                        .param("s", school)
                        .query(Long.class)
                        .single())
                .isEqualTo(entriesBefore + 1);
    }

    @Test
    void flagsAPaymentNobodyCanPlaceForRefund() throws Exception {
        UUID payment = receive("FEES", null, 500_000);

        mvc.perform(post("/payments/{id}/refund-request", payment)
                        .header("Authorization", bursar)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Not one of our families; paid to the wrong paybill\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.status").value("REFUND_REQUESTED"))
                .andExpect(jsonPath("$.decisions[0].action").value("REFUND_REQUESTED"));
        assertThat(find(read(get("/review-queue")), payment))
                .as("no longer in the queue")
                .isNull();
    }

    @Test
    void refusesToApplyMoreThanThePaymentHasLeft() throws Exception {
        UUID payment = receive("FEES", null, 500_000);

        mvc.perform(post("/payments/{id}/allocations", payment)
                        .header("Authorization", bursar)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shares": [{"studentId": "%s", "amountMinor": 600000}], "reason": "Guess"}""".formatted(halima)))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void letsTheHeadTeacherSeeDecisionsButNotMakeThem() throws Exception {
        UUID payment = receive("FEES", null, 500_000);
        String head = TestTokens.schoolAdmin(school);

        mvc.perform(get("/payments/{id}", payment).header("Authorization", head))
                .andExpect(status().isOk());
        mvc.perform(post("/payments/{id}/allocations", payment)
                        .header("Authorization", head)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shares": [{"studentId": "%s", "amountMinor": 500000}], "reason": "Head said so"}""".formatted(halima)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/reminders")
                        .header("Authorization", head)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"minimumBalanceMinor\": 100000}"))
                .andExpect(status().isForbidden());
    }

    private UUID receive(String reference, String phone, long amount) {
        long owed = amount == 0 ? 4_000_000 : amount;
        UUID id = UUID.randomUUID();
        reception.receive(
                UUID.randomUUID(),
                new PaymentReceived(
                        id,
                        PaymentChannel.MPESA_C2B,
                        paybill,
                        "Q" + UUID.randomUUID().toString().substring(0, 9).toUpperCase(),
                        reference,
                        owed,
                        "KES",
                        Instant.now(),
                        null,
                        phone,
                        phone == null ? null : sha256(phone),
                        null));
        return id;
    }

    private UUID enrol(String admission, String name, String guardian, String phone) {
        directory.enrolOrUpdate(
                school,
                new StudentDirectory.Enrolment(
                        admission,
                        name,
                        "Grade 6",
                        null,
                        List.of(new StudentDirectory.GuardianDetails(guardian, phone, "Parent")),
                        List.of()));
        UUID id = directory
                .search(school, null, admission, PageRequest.of(0, 1))
                .getContent()
                .getFirst()
                .id();
        // Each owes KES 20,000, so the siblings' combined balance is KES 40,000.
        var student = students.findById(school, id).orElseThrow();
        jdbc.sql("update ledger_account set balance_minor = 2000000 where id = :id")
                .param("id", student.receivableAccountId())
                .update();
        return id;
    }

    private long balance(UUID studentId) {
        return accounts.balanceOf(
                school, students.findById(school, studentId).orElseThrow().receivableAccountId());
    }

    private JsonNode read(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return json.readTree(mvc.perform(request.header("Authorization", bursar))
                .andReturn()
                .getResponse()
                .getContentAsString());
    }

    private static JsonNode find(JsonNode queue, UUID payment) {
        for (JsonNode item : queue.get("items")) {
            if (item.get("id").asString().equals(payment.toString())) {
                return item;
            }
        }
        return null;
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(java.security.MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
