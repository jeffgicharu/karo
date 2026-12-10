package com.jeffgicharu.karo.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.testing.TestTokens;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(properties = "karo.security.public-paths=/open/**")
@AutoConfigureMockMvc
@Import(TestTokens.Trust.class)
class ServiceSecurityTest {

    static final UUID SCHOOL = UUID.randomUUID();

    @SpringBootApplication
    @Import(Endpoints.class) // classes nested in a test are skipped by component scanning
    static class TestApplication {}

    @RestController
    static class Endpoints {

        @GetMapping("/school")
        String school(@AuthenticationPrincipal KaroPrincipal principal) {
            return principal.requireSchool().toString();
        }

        @GetMapping("/finance")
        @PreAuthorize("hasRole('BURSAR')")
        String finance() {
            return "ok";
        }

        @GetMapping("/open/ping")
        String open() {
            return "pong";
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void rejectsRequestsWithoutAToken() throws Exception {
        mvc.perform(get("/school")).andExpect(status().isUnauthorized());
    }

    @Test
    void exposesTheCallersSchoolFromTheToken() throws Exception {
        mvc.perform(get("/school").header("Authorization", TestTokens.bursar(SCHOOL)))
                .andExpect(status().isOk())
                .andExpect(content().string(SCHOOL.toString()));
    }

    @Test
    void enforcesRoles() throws Exception {
        mvc.perform(get("/finance").header("Authorization", TestTokens.bursar(SCHOOL)))
                .andExpect(status().isOk());
        mvc.perform(get("/finance").header("Authorization", TestTokens.parent("254712345678")))
                .andExpect(status().isForbidden());
    }

    @Test
    void refusesSchoolScopedWorkForCallersWithoutASchool() throws Exception {
        mvc.perform(get("/school").header("Authorization", TestTokens.platformAdmin()))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsTokensForAnotherAudienceOrIssuer() throws Exception {
        String wrongAudience = TestTokens.bearer(
                UUID.randomUUID().toString(), Role.BURSAR, SCHOOL, null, TestTokens.ISSUER, "someone-else");
        String wrongIssuer = TestTokens.bearer(
                UUID.randomUUID().toString(), Role.BURSAR, SCHOOL, null, "https://evil.example", "karo-services");

        mvc.perform(get("/school").header("Authorization", wrongAudience)).andExpect(status().isUnauthorized());
        mvc.perform(get("/school").header("Authorization", wrongIssuer)).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsStaffTokensThatNameNoSchool() throws Exception {
        String noSchool = TestTokens.bearer(
                UUID.randomUUID().toString(), Role.BURSAR, null, null, TestTokens.ISSUER, "karo-services");

        mvc.perform(get("/school").header("Authorization", noSchool)).andExpect(status().isUnauthorized());
    }

    @Test
    void letsPublicPathsThrough() throws Exception {
        mvc.perform(get("/open/ping")).andExpect(status().isOk());
    }
}
