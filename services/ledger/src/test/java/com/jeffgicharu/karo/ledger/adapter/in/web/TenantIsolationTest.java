package com.jeffgicharu.karo.ledger.adapter.in.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.setup.SchoolSetup;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.time.LocalDate;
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
import org.springframework.test.web.servlet.MockMvc;

/**
 * Staff of one school must not see or change anything belonging to another. Every attempt looks like the
 * thing does not exist, so the API does not even confirm that it does.
 */
@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@AutoConfigureMockMvc
@Import({KaroContainers.class, TestTokens.Trust.class})
class TenantIsolationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    SchoolSetup setup;

    @Autowired
    StudentDirectory directory;

    UUID otherStudent;
    UUID otherTerm;
    UUID otherClass;
    String intruder;

    @BeforeEach
    void twoSchools() {
        UUID other = onboarding.createSchool("Other School", "other-" + UUID.randomUUID());
        directory.enrolOrUpdate(
                other, new StudentDirectory.Enrolment("OS-1", "Secret Student", "Grade 5", null, List.of(), List.of()));
        otherStudent = directory
                .search(other, null, "OS-1", PageRequest.of(0, 1))
                .getContent()
                .getFirst()
                .id();
        otherTerm = setup.createTerm(other, "Term 1 2027", LocalDate.of(2027, 1, 5), LocalDate.of(2027, 4, 2))
                .id();
        otherClass = setup.classes(other).getFirst().id();

        UUID mine = onboarding.createSchool("My School", "mine-" + UUID.randomUUID());
        intruder = TestTokens.schoolAdmin(mine);
    }

    @Test
    void cannotReadAnotherSchoolsStudent() throws Exception {
        mvc.perform(get("/students/{id}", otherStudent).header("Authorization", intruder))
                .andExpect(status().isNotFound());
        mvc.perform(get("/students/{id}/statement", otherStudent).header("Authorization", intruder))
                .andExpect(status().isNotFound());
    }

    @Test
    void cannotFindAnotherSchoolsStudentsBySearching() throws Exception {
        mvc.perform(get("/students").param("q", "Secret").header("Authorization", intruder))
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void cannotChargeOrCreditAnotherSchoolsStudent() throws Exception {
        mvc.perform(post("/students/{id}/charges", otherStudent)
                        .header("Authorization", intruder)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"x\",\"amountMinor\":100}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/students/{id}/credits", otherStudent)
                        .header("Authorization", intruder)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"WAIVER\",\"description\":\"x\",\"amountMinor\":100}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void cannotUseAnotherSchoolsTermsOrClasses() throws Exception {
        mvc.perform(put("/terms/{term}/fee-structures/{class}", otherTerm, otherClass)
                        .header("Authorization", intruder)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lines\":[{\"feeItemId\":\"%s\",\"amountMinor\":100}]}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        mvc.perform(post("/terms/{term}/invoices", otherTerm).header("Authorization", intruder))
                .andExpect(status().isNotFound());
        mvc.perform(get("/terms/{term}/fee-structures", otherTerm).header("Authorization", intruder))
                .andExpect(jsonPath("$.length()").value(0));
    }
}
