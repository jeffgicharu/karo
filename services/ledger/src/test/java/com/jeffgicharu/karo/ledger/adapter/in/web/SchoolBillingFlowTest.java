package com.jeffgicharu.karo.ledger.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A school's term, end to end through the API: set-up, import, invoices, credits and statements. */
@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@AutoConfigureMockMvc
@Import({KaroContainers.class, TestTokens.Trust.class})
class SchoolBillingFlowTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    JsonMapper json;

    UUID school;
    String admin;
    String bursar;

    @BeforeEach
    void newSchool() {
        school = onboarding.createSchool("Baraka Hills School", "baraka-" + UUID.randomUUID());
        admin = TestTokens.schoolAdmin(school);
        bursar = TestTokens.bursar(school);
    }

    @Test
    void billsATermFromSpreadsheetToStatement() throws Exception {
        String term = id(postJson("/terms", admin, """
                {"name": "Term 1 2027", "startsOn": "2027-01-05", "endsOn": "2027-04-02"}"""));
        String tuition = id(postJson("/fee-items", admin, """
                {"code": "TUITION", "name": "Tuition", "optional": false}"""));
        String transport = id(postJson("/fee-items", admin, """
                {"code": "TRANSPORT", "name": "School bus", "optional": true}"""));

        String csv = """
                admission_number,full_name,class,stream,guardian_name,guardian_phone,guardian_relationship,optional_items
                BH-001,Otieno Baraka,Form 1,,Esther Atieno,0712 345 678,Mother,TRANSPORT
                BH-002,Wanjiku Muthoni,Form 1,,Samuel Kariuki,+254722000111,Father,
                BH-003,Kamau Njoroge,Form 1,,Lucy Wairimu,07123,Mother,
                BH-004,,Form 1,,,,
                """;
        mvc.perform(multipart("/students/import")
                        .file(new MockMultipartFile(
                                "file", "students.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", bursar))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(2))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[0].row").value(4))
                .andExpect(jsonPath("$.errors[0].message").value("Not a Kenyan mobile number: 07123"))
                .andExpect(jsonPath("$.errors[1].message").value("full_name is empty"));

        JsonNode classes = read(get("/classes"), bursar);
        String form1 = classes.get(0).get("id").asString();
        assertThat(classes.get(0).get("displayName").asString()).isEqualTo("Form 1");

        mvc.perform(put("/terms/{term}/fee-structures/{class}", term, form1)
                        .header("Authorization", bursar)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines": [{"feeItemId": "%s", "amountMinor": 2500000},
                                           {"feeItemId": "%s", "amountMinor": 900000}]}""".formatted(tuition, transport)))
                .andExpect(status().isOk());

        mvc.perform(post("/terms/{term}/invoices", term).header("Authorization", bursar))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issued").value(2))
                .andExpect(jsonPath("$.totalMinor").value(2500000 + 900000 + 2500000));
        mvc.perform(post("/terms/{term}/invoices", term).header("Authorization", bursar))
                .andExpect(jsonPath("$.issued").value(0));

        String otieno = studentId("BH-001");
        mvc.perform(get("/students/{id}", otieno).header("Authorization", bursar))
                .andExpect(jsonPath("$.balanceMinor").value(3400000))
                .andExpect(jsonPath("$.className").value("Form 1"))
                .andExpect(jsonPath("$.guardians[0].phone").value("254712345678"))
                .andExpect(jsonPath("$.guardians[0].primary").value(true));

        mvc.perform(post("/students/{id}/credits", otieno)
                        .header("Authorization", bursar)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"BURSARY\",\"description\":\"CDF bursary\",\"amountMinor\":1000000}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/students/{id}/credits", otieno)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"BURSARY\",\"description\":\"CDF bursary\",\"amountMinor\":1000000}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/students/{id}/charges", otieno)
                        .header("Authorization", bursar)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Science trip\",\"amountMinor\":150000}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/students/{id}/statement", otieno).header("Authorization", bursar))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceMinor").value(3400000 - 1000000 + 150000))
                .andExpect(jsonPath("$.lines.length()").value(3))
                .andExpect(jsonPath("$.lines[0].type").value("INVOICE"))
                .andExpect(jsonPath("$.lines[0].chargedMinor").value(3400000))
                .andExpect(jsonPath("$.lines[1].description").value("Bursary: CDF bursary"))
                .andExpect(jsonPath("$.lines[1].paidMinor").value(1000000))
                .andExpect(jsonPath("$.lines[1].balanceAfterMinor").value(2400000))
                .andExpect(jsonPath("$.lines[2].chargedMinor").value(150000));
    }

    @Test
    void searchesStudentsByNameOrAdmissionNumber() throws Exception {
        mvc.perform(postJson("/students", bursar, """
                        {"admissionNumber": "BH-101", "fullName": "Akinyi Odhiambo", "className": "Form 2", "stream": "Blue"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.className").value("Form 2 Blue"));
        mvc.perform(postJson("/students", bursar, """
                        {"admissionNumber": "BH-102", "fullName": "Mutua Kioko", "className": "Form 2", "stream": "Blue"}""")).andExpect(status().isCreated());

        mvc.perform(get("/students").param("q", "akin").header("Authorization", bursar))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].fullName").value("Akinyi Odhiambo"))
                .andExpect(jsonPath("$.items[0].className").value("Form 2 Blue"));
        mvc.perform(get("/students").param("q", "BH-10").header("Authorization", bursar))
                .andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void letsSchoolAdminsAddTheAccountsTheSchoolCollectsInto() throws Exception {
        String number = "0120" + (int) (Math.random() * 1_000_000);

        mvc.perform(postJson("/collection-accounts", bursar, """
                        {"channel": "BANK_ACCOUNT", "accountNumber": "%s", "label": "Harambee Bank"}""".formatted(number)))
                .andExpect(status().isForbidden());
        mvc.perform(postJson("/collection-accounts", admin, """
                        {"channel": "BANK_ACCOUNT", "accountNumber": "%s", "label": "Harambee Bank"}""".formatted(number)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.label").value("Harambee Bank " + number));
        mvc.perform(get("/collection-accounts").header("Authorization", bursar))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].channel").value("BANK_ACCOUNT"))
                .andExpect(jsonPath("$[0].accountNumber").value(number));

        UUID otherSchool = onboarding.createSchool("Rival School", "rival-" + UUID.randomUUID());
        mvc.perform(postJson("/collection-accounts", TestTokens.schoolAdmin(otherSchool), """
                        {"channel": "BANK_ACCOUNT", "accountNumber": "%s"}""".formatted(number)))
                .andExpect(status().isConflict());
    }

    @Test
    void refusesPeopleWhoAreNotSchoolStaff() throws Exception {
        mvc.perform(get("/students").header("Authorization", TestTokens.parent("254712345678")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/students")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsTermsThatEndBeforeTheyStart() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/terms")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Backwards\",\"startsOn\":\"2027-04-02\",\"endsOn\":\"2027-01-05\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("A term must end after it starts"));
    }

    private String studentId(String admissionNumber) throws Exception {
        return read(get("/students").param("q", admissionNumber), bursar)
                .get("items")
                .get(0)
                .get("id")
                .asString();
    }

    private String id(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        String body = mvc.perform(request)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return json.readTree(body).get("id").asString();
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder postJson(
            String path, String token, String body) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private JsonNode read(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, String token)
            throws Exception {
        String body = mvc.perform(request.header("Authorization", token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return json.readTree(body);
    }
}
