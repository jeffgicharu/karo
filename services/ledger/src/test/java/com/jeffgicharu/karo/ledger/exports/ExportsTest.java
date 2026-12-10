package com.jeffgicharu.karo.ledger.exports;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.events.PaymentChannel;
import com.jeffgicharu.karo.events.PaymentReceived;
import com.jeffgicharu.karo.ledger.application.PaymentReception;
import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.billing.Billing;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipFile;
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
class ExportsTest {

    static final String TODAY = LocalDate.now(ZoneId.of("Africa/Nairobi")).toString();

    @Autowired
    MockMvc mvc;

    @Autowired
    SchoolOnboarding onboarding;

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

    @BeforeEach
    void school() {
        school = onboarding.createSchool("Mwangaza Academy", "exports-" + UUID.randomUUID());
        paybill = String.valueOf(600_000 + (int) (Math.random() * 99_999));
        onboarding.addPaybill(school, paybill);
        directory.enrolOrUpdate(
                school,
                new StudentDirectory.Enrolment(
                        "MA-2024-0031",
                        "Zoë Wanjiru, Mwangi",
                        "Grade 6",
                        null,
                        List.of(new StudentDirectory.GuardianDetails("James Mwangi", "0700000103", "Father")),
                        List.of()));
        UUID student = jdbc.sql("select id from student where school_id = :s")
                .param("s", school)
                .query(UUID.class)
                .single();
        billing.charge(
                school, student, "Term 1 tuition", 2_900_000, LocalDate.now(ZoneId.of("Africa/Nairobi")), "staff:test");
        pay("MA-2024-0031", 1_500_050, "JAMES MWANGI");
        pay("FEES", 300_000, "=HYPERLINK(\"http://example.invalid\")");
    }

    @Test
    void downloadsArrearsAsACsvThatExcelReadsCorrectly() throws Exception {
        byte[] file = mvc.perform(get("/exports/arrears.csv").header("Authorization", TestTokens.bursar(school)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=utf-8"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"arrears-" + TODAY + ".csv\""))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();

        String text = new String(file, UTF_8);
        assertThat(text)
                .startsWith(
                        "﻿Admission number,Student,Class,Overdue (KES),Overdue since,Days overdue,Total owed (KES)");
        assertThat(text.lines().toList().get(1))
                .startsWith("MA-2024-0031,\"Zoë Wanjiru, Mwangi\",Grade 6,13999.50,")
                .endsWith(",James Mwangi,254700000103");
    }

    @Test
    void neverLetsAPayersTextRunAsAFormula() throws Exception {
        String text = mvc.perform(get("/exports/payments.csv").header("Authorization", TestTokens.bursar(school)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(UTF_8);

        assertThat(text)
                .contains(",\"'=HYPERLINK(\"\"http://example.invalid\"\")\",")
                .doesNotContain(",=HYPERLINK");
        assertThat(TableWriter.defused("-500")).isEqualTo("'-500");
        assertThat(TableWriter.defused("Brian")).isEqualTo("Brian");
    }

    @Test
    void downloadsPaymentsAsAnExcelWorkbookAndRecordsTheExport() throws Exception {
        byte[] file = mvc.perform(get("/exports/payments.xlsx").header("Authorization", TestTokens.bursar(school)))
                .andExpect(status().isOk())
                .andExpect(header().string(
                                "Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();

        Map<String, String> parts = unzip(file);
        assertThat(parts).containsKey("xl/worksheets/sheet1.xml");
        assertThat(String.join("", parts.values()))
                .contains("MA-2024-0031")
                .contains("Paid at")
                .contains("15000.5");
        assertThat(jdbc.sql("select summary from audit_event where school_id = :s and action = 'DATA_EXPORTED'")
                        .param("s", school)
                        .query(String.class)
                        .single())
                .isEqualTo("Payments exported as XLSX, 2 rows");
    }

    @Test
    void isForStaffOnlyAndKnowsItsReports() throws Exception {
        mvc.perform(get("/exports/arrears.csv").header("Authorization", TestTokens.parent("254700000103")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/exports/salaries.csv").header("Authorization", TestTokens.bursar(school)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/exports/term-summary.csv").header("Authorization", TestTokens.bursar(school)))
                .andExpect(status().isNotFound());
    }

    /** Excel files are zip archives; ZipFile reads the size descriptors that streaming writers use. */
    private static Map<String, String> unzip(byte[] file) throws Exception {
        Path copy = Files.createTempFile("export", ".xlsx");
        try {
            Files.write(copy, file);
            Map<String, String> parts = new HashMap<>();
            try (var zip = new ZipFile(copy.toFile())) {
                for (var entry : java.util.Collections.list(zip.entries())) {
                    parts.put(
                            entry.getName(),
                            new String(zip.getInputStream(entry).readAllBytes(), UTF_8));
                }
            }
            return parts;
        } finally {
            Files.deleteIfExists(copy);
        }
    }

    private void pay(String reference, long amountMinor, String payer) {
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
                        payer,
                        null,
                        null,
                        null));
    }
}
