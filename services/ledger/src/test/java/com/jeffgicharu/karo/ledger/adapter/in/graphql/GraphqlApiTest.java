package com.jeffgicharu.karo.ledger.adapter.in.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.PaymentReception;
import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.setup.SchoolSetup;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The dashboard and portal read API over HTTP, as the gateway calls it. */
@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@AutoConfigureMockMvc
@Import({KaroContainers.class, TestTokens.Trust.class})
class GraphqlApiTest {

    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Africa/Nairobi"));

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    SchoolSetup setup;

    @Autowired
    StudentDirectory directory;

    @Autowired
    Billing billing;

    @Autowired
    PaymentReception reception;

    @Autowired
    JdbcClient jdbc;

    UUID school;
    String paybill;
    String parentPhone;
    UUID faith;
    UUID halima;

    @BeforeEach
    void term() {
        school = onboarding.createSchool("Mwangaza Academy", "gql-" + UUID.randomUUID());
        paybill = String.valueOf(600_000 + (int) (Math.random() * 99_999));
        onboarding.addPaybill(school, paybill);
        parentPhone = "2547" + (10_000_000 + (int) (Math.random() * 89_999_999));
        faith = enrol("MA-2024-0031", "Faith Wanjiru Mwangi", "Grade 6", parentPhone);
        halima = enrol("MA-2022-0219", "Halima Abdi", "Grade 8", "0700000104");
        var term = setup.createTerm(school, "Term 1", TODAY.minusDays(10), TODAY.plusDays(60));
        var tuition = setup.createFeeItem(school, "TUITION", "Tuition", false);
        for (var schoolClass : setup.classes(school)) {
            long fee = schoolClass.name().equals("Grade 8") ? 2_200_000 : 2_000_000;
            setup.setFeeStructure(school, term.id(), schoolClass.id(), Map.of(tuition.id(), fee));
        }
        billing.issueTermInvoices(school, term.id(), "staff:test");
        pay("MA-2024-0031", 1_500_000);
        pay("MA-2022-0219", 2_200_000);
        pay("FEES", 300_000);
    }

    @Test
    void givesTheBursarTheDaysAndTheTermsFiguresByClass() throws Exception {
        JsonNode data = query(TestTokens.bursar(school), """
                {
                  viewer { name role schoolName }
                  overview {
                    today { payments receivedMinor appliedMinor waitingMinor byChannel { channel payments } }
                    term { term { name current } billedMinor collectedMinor outstandingMinor rate
                           classes { className students collectedMinor rate } }
                    queue { payments waitingMinor }
                    arrears { students owedMinor }
                    recentPayments { externalReference status amountMinor }
                  }
                }
                """);

        assertThat(data.at("/viewer/role").asString()).isEqualTo("BURSAR");
        assertThat(data.at("/viewer/schoolName").asString()).isEqualTo("Mwangaza Academy");
        JsonNode overview = data.get("overview");
        assertThat(overview.at("/today/payments").asInt()).isEqualTo(3);
        assertThat(overview.at("/today/receivedMinor").asLong()).isEqualTo(4_000_000);
        assertThat(overview.at("/today/appliedMinor").asLong()).isEqualTo(3_700_000);
        assertThat(overview.at("/today/waitingMinor").asLong()).isEqualTo(300_000);
        assertThat(overview.at("/term/term/current").asBoolean()).isTrue();
        assertThat(overview.at("/term/billedMinor").asLong()).isEqualTo(4_200_000);
        assertThat(overview.at("/term/collectedMinor").asLong()).isEqualTo(3_700_000);
        assertThat(overview.at("/term/outstandingMinor").asLong()).isEqualTo(500_000);
        assertThat(overview.at("/term/classes")
                        .valueStream()
                        .map(c -> c.get("className").asString() + " "
                                + c.get("rate").asDouble()))
                .containsExactly("Grade 6 0.75", "Grade 8 1.0");
        assertThat(overview.at("/queue/payments").asInt()).isEqualTo(1);
        assertThat(overview.at("/arrears/students").asInt()).isEqualTo(1);
        assertThat(overview.at("/arrears/owedMinor").asLong()).isEqualTo(500_000);
        assertThat(overview.at("/recentPayments")).hasSize(3);
    }

    @Test
    void listsArrearsWithHowLongTheyHaveBeenOwed() throws Exception {
        JsonNode data = query(TestTokens.bursar(school), """
                {
                  arrears { total owedMinor items { fullName balanceMinor daysOwing guardianName guardianPhone } }
                  arrearsAgeing { label students owedMinor }
                }
                """);

        assertThat(data.at("/arrears/items")).singleElement().satisfies(row -> {
            assertThat(row.get("fullName").asString()).isEqualTo("Faith Wanjiru Mwangi");
            assertThat(row.get("balanceMinor").asLong()).isEqualTo(500_000);
            assertThat(row.get("daysOwing").asInt()).isZero();
            assertThat(row.get("guardianPhone").asString()).isEqualTo(parentPhone);
        });
        assertThat(data.at("/arrearsAgeing/0/label").asString()).isEqualTo("0 to 30 days");
        assertThat(data.at("/arrearsAgeing/0/students").asInt()).isEqualTo(1);
        assertThat(data.at("/arrearsAgeing/3/label").asString()).isEqualTo("More than 90 days");
    }

    @Test
    void reportsMatchingAndDailyTotalsAndSearchesPayments() throws Exception {
        JsonNode data = query(
                TestTokens.bursar(school),
                """
                query($from: Date!, $to: Date!) {
                  matchingStatistics(from: $from, to: $to) { payments automatic waiting automaticRate }
                  dailyCollections(from: $from, to: $to) { date receivedMinor }
                  payments(filter: { search: "fees" }) { total receivedMinor items { accountReference } }
                  students(search: "halima") { total items { fullName className balanceMinor } }
                  auditLog(filter: { action: "PAYMENT_ALLOCATED" }) { total items { actionLabel actorName summary } }
                  terms: auditLog(filter: { action: "TERM_CREATED" }) { items { summary } }
                  fees: auditLog(filter: { action: "FEE_STRUCTURE_SET" }) { items { summary } }
                }
                """,
                Map.of("from", TODAY.minusDays(1).toString(), "to", TODAY.toString()));

        assertThat(data.at("/matchingStatistics/payments").asInt()).isEqualTo(3);
        assertThat(data.at("/matchingStatistics/automatic").asInt()).isEqualTo(2);
        assertThat(data.at("/matchingStatistics/waiting").asInt()).isEqualTo(1);
        assertThat(data.at("/dailyCollections")).hasSize(2);
        assertThat(data.at("/dailyCollections/1/receivedMinor").asLong()).isEqualTo(4_000_000);
        assertThat(data.at("/payments/total").asLong()).isEqualTo(1);
        assertThat(data.at("/students/items/0/className").asString()).isEqualTo("Grade 8");
        assertThat(data.at("/students/items/0/balanceMinor").asLong()).isZero();
        assertThat(data.at("/auditLog/total").asLong()).isEqualTo(2);
        assertThat(data.at("/auditLog/items/0/actionLabel").asString()).isEqualTo("Payment applied");
        assertThat(data.at("/auditLog/items/0/actorName").asString()).isEqualTo("Automatic matching");
        assertThat(data.at("/terms/items/0/summary").asString())
                .startsWith("Term 1 created: ")
                .matches("Term 1 created: \\d{1,2} [A-Z][a-z]{2} \\d{4} to \\d{1,2} [A-Z][a-z]{2} \\d{4}");
        assertThat(data.at("/fees/items")
                        .valueStream()
                        .map(f -> f.get("summary").asString()))
                .contains("Fees for Grade 8 in Term 1: KES 22,000 for every student");
    }

    @Test
    void showsAParentOnlyTheirOwnChildren() throws Exception {
        String parent = TestTokens.parent(parentPhone);
        JsonNode data = query(parent, """
                query($faith: ID!, $halima: ID!) {
                  myChildren { fullName balanceMinor paybill }
                  faith: myChild(id: $faith) { child { fullName } statement { type details paidMinor items { description amountMinor } } receipts { receiptNumber } }
                  halima: myChild(id: $halima) { child { fullName } }
                }
                """, Map.of("faith", faith.toString(), "halima", halima.toString()));

        assertThat(data.at("/myChildren")).singleElement().satisfies(child -> {
            assertThat(child.get("fullName").asString()).isEqualTo("Faith Wanjiru Mwangi");
            assertThat(child.get("balanceMinor").asLong()).isEqualTo(500_000);
            assertThat(child.get("paybill").asString()).isEqualTo(paybill);
        });
        assertThat(data.at("/faith/receipts/0/receiptNumber").asString()).isEqualTo("RCT-000001");
        assertThat(data.at("/faith/statement")
                        .valueStream()
                        .map(line -> line.get("type").asString()))
                .contains("INVOICE", "ALLOCATION");
        assertThat(data.get("halima").isNull()).as("another family's child").isTrue();
        assertThat(data.at("/faith/statement/0/details").asString())
                .as("a term that has started is due the day it is invoiced")
                .isEqualTo("Term 1 fees · INV-000001 · due "
                        + TODAY.format(
                                java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.UK)));
        assertThat(data.at("/faith/statement/0/items/0/description").asString()).isEqualTo("Tuition");
        assertThat(data.at("/faith/statement/0/items/0/amountMinor").asLong()).isEqualTo(2_000_000);
    }

    @Test
    void keepsSchoolsAndRolesApart() throws Exception {
        JsonNode otherSchool = query(TestTokens.bursar(UUID.randomUUID()), """
                query($id: ID!) { student(id: $id) { student { fullName } } students { total } }
                """, Map.of("id", faith.toString()));
        assertThat(otherSchool.get("student").isNull()).isTrue();
        assertThat(otherSchool.at("/students/total").asLong()).isZero();

        JsonNode response = raw(TestTokens.parent(parentPhone), "{ overview { queue { payments } } }", Map.of());
        assertThat(response.at("/errors/0/extensions/classification").asString())
                .isEqualTo("FORBIDDEN");
        assertThat(response.get("data").isNull())
                .as("overview cannot be null, so the denial empties the whole response")
                .isTrue();
    }

    private JsonNode query(String token, String query) throws Exception {
        return query(token, query, Map.of());
    }

    private JsonNode query(String token, String query, Map<String, Object> variables) throws Exception {
        JsonNode response = raw(token, query, variables);
        assertThat(response.get("errors"))
                .as(String.valueOf(response.get("errors")))
                .isNull();
        return response.get("data");
    }

    private JsonNode raw(String token, String query, Map<String, Object> variables) throws Exception {
        String body = json.writeValueAsString(Map.of("query", query, "variables", variables));
        // The GraphQL endpoint answers asynchronously, so the result comes from a second, async dispatch.
        var started = mvc.perform(post("/graphql")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(request().asyncStarted())
                .andReturn();
        String response = mvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return json.readTree(response);
    }

    private UUID enrol(String admission, String name, String className, String phone) {
        directory.enrolOrUpdate(
                school,
                new StudentDirectory.Enrolment(
                        admission,
                        name,
                        className,
                        null,
                        List.of(new StudentDirectory.GuardianDetails("Guardian of " + name, phone, "Parent")),
                        List.of()));
        return jdbc.sql("select id from student where school_id = :s and admission_number = :a")
                .param("s", school)
                .param("a", admission)
                .query(UUID.class)
                .single();
    }

    private void pay(String reference, long amountMinor) {
        reception.receive(
                UUID.randomUUID(),
                new PaymentReceived(
                        UUID.randomUUID(),
                        PaymentChannel.MPESA_C2B,
                        paybill,
                        "Q" + UUID.randomUUID().toString().substring(0, 9).toUpperCase(),
                        reference,
                        amountMinor,
                        "KES",
                        Instant.now(),
                        "A PARENT",
                        null,
                        null,
                        null));
    }
}
