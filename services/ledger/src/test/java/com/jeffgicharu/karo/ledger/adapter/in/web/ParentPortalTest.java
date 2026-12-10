package com.jeffgicharu.karo.ledger.adapter.in.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.ledger.application.SchoolOnboarding;
import com.jeffgicharu.karo.ledger.setup.StudentDirectory;
import com.jeffgicharu.karo.security.Role;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;

/** A parent sees their own children, at every school, and nobody else's. */
@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@AutoConfigureMockMvc
@Import({KaroContainers.class, TestTokens.Trust.class})
class ParentPortalTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    SchoolOnboarding onboarding;

    @Autowired
    StudentDirectory directory;

    String parentPhone;
    UUID strangersChild;

    @BeforeEach
    void families() {
        parentPhone = "2547" + String.format("%08d", (long) (Math.random() * 99_999_999));
        UUID primary = onboarding.createSchool("Mwangaza Primary", "mp-" + UUID.randomUUID());
        onboarding.addPaybill(primary, String.valueOf(600_000 + (int) (Math.random() * 99_999)));
        UUID secondary = onboarding.createSchool("Uhuru Secondary", "us-" + UUID.randomUUID());
        enrol(primary, "P-1", "Kevin Mwangi", parentPhone);
        enrol(secondary, "S-1", "Faith Mwangi", parentPhone);
        enrol(primary, "P-2", "Somebody Else", "254799000001");
        strangersChild = directory
                .search(primary, null, "P-2", PageRequest.of(0, 1))
                .getContent()
                .getFirst()
                .id();
    }

    @Test
    void listsTheParentsChildrenAcrossSchoolsWithHowToPay() throws Exception {
        mvc.perform(get("/parent/children").header("Authorization", TestTokens.parent(parentPhone)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].schoolName").value("Mwangaza Primary"))
                .andExpect(jsonPath("$[0].fullName").value("Kevin Mwangi"))
                .andExpect(jsonPath("$[0].admissionNumber").value("P-1"))
                .andExpect(jsonPath("$[0].paybill").exists())
                .andExpect(jsonPath("$[1].schoolName").value("Uhuru Secondary"));
    }

    @Test
    void hidesOtherPeoplesChildren() throws Exception {
        mvc.perform(get("/parent/children/{id}/statement", strangersChild)
                        .header("Authorization", TestTokens.parent(parentPhone)))
                .andExpect(status().isNotFound());
    }

    @Test
    void keepsStaffOutOfTheParentPortal() throws Exception {
        mvc.perform(get("/parent/children").header("Authorization", TestTokens.bursar(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    void answersGuardianChecksOnlyForOtherServices() throws Exception {
        String gateway = TestTokens.bearer("gateway", Role.SERVICE, null, null, TestTokens.ISSUER, "karo-services");

        mvc.perform(get("/internal/guardians").param("phone", parentPhone).header("Authorization", gateway))
                .andExpect(jsonPath("$.exists").value(true))
                .andExpect(jsonPath("$.name").value("Guardian of Kevin"));
        mvc.perform(get("/internal/guardians").param("phone", "254700999999").header("Authorization", gateway))
                .andExpect(jsonPath("$.exists").value(false));
        mvc.perform(get("/internal/guardians")
                        .param("phone", parentPhone)
                        .header("Authorization", TestTokens.parent(parentPhone)))
                .andExpect(status().isForbidden());
    }

    private void enrol(UUID school, String admission, String name, String phone) {
        String firstName = name.split(" ")[0];
        directory.enrolOrUpdate(
                school,
                new StudentDirectory.Enrolment(
                        admission,
                        name,
                        "Grade 4",
                        null,
                        List.of(new StudentDirectory.GuardianDetails("Guardian of " + firstName, phone, "Parent")),
                        List.of()));
    }
}
