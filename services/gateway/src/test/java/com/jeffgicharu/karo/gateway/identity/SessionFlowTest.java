package com.jeffgicharu.karo.gateway.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.security.Role;
import com.jeffgicharu.karo.testing.PostgresContainer;
import com.jeffgicharu.karo.testing.RedisContainer;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainer.class, RedisContainer.class})
class SessionFlowTest {

    static final UUID SCHOOL = UUID.randomUUID();

    @Autowired
    MockMvc mvc;

    @Autowired
    StaffUsers staff;

    @Autowired
    PasswordEncoder passwords;

    String email;

    @BeforeEach
    void createBursar() {
        email = "wanjiru." + UUID.randomUUID() + "@example.ac.ke";
        staff.create(
                UUID.randomUUID(),
                email,
                "Wanjiru Kamau",
                passwords.encode("correct horse battery"),
                Role.BURSAR,
                SCHOOL);
    }

    @Test
    void signsInAndRemembersTheSessionWithoutExposingTokens() throws Exception {
        Csrf csrf = csrf();

        MvcResult login = mvc.perform(post("/api/session/login")
                        .cookie(csrf.cookie())
                        .header("X-XSRF-TOKEN", csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(email, "correct horse battery")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("BURSAR"))
                .andExpect(jsonPath("$.user.schoolId").value(SCHOOL.toString()))
                .andReturn();

        Cookie session = login.getResponse().getCookie("KARO_SESSION");
        assertThat(session).isNotNull();
        assertThat(login.getResponse().getHeader("Set-Cookie"))
                .contains("HttpOnly")
                .contains("SameSite=Lax");
        assertThat(login.getResponse().getContentAsString()).doesNotContain("eyJ");

        mvc.perform(get("/api/session").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.user.displayName").value("Wanjiru Kamau"));
    }

    @Test
    void refusesAWrongPasswordWithAMessageThatDoesNotRevealWhichPartWasWrong() throws Exception {
        Csrf csrf = csrf();

        mvc.perform(login(csrf, email, "wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("That email and password don't match an account."));
        mvc.perform(login(csrf, "nobody@example.ac.ke", "wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("That email and password don't match an account."));
    }

    @Test
    void locksAnAccountAfterRepeatedFailuresEvenForTheRightPassword() throws Exception {
        Csrf csrf = csrf();
        for (int attempt = 0; attempt < SignInThrottle.MAX_FAILURES_PER_ACCOUNT; attempt++) {
            mvc.perform(login(csrf, email, "guess-" + attempt)).andExpect(status().isUnauthorized());
        }

        mvc.perform(login(csrf, email, "correct horse battery")).andExpect(status().isTooManyRequests());
    }

    @Test
    void rejectsSignInWithoutTheCsrfToken() throws Exception {
        mvc.perform(post("/api/session/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(email, "correct horse battery")))
                .andExpect(status().isForbidden());
    }

    @Test
    void offersOneClickDemoPersonas() throws Exception {
        Csrf csrf = csrf();

        mvc.perform(post("/api/session/demo")
                        .cookie(csrf.cookie())
                        .header("X-XSRF-TOKEN", csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"persona\":\"bursar\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.displayName").value("Peter Otieno"))
                .andExpect(jsonPath("$.user.role").value("BURSAR"));
    }

    @Test
    void keepsTheApiClosedWithoutASession() throws Exception {
        mvc.perform(get("/api/ledger/anything")).andExpect(status().isUnauthorized());
    }

    private Csrf csrf() throws Exception {
        MvcResult result = mvc.perform(get("/api/session"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andReturn();
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie)
                .as("the web app needs a CSRF cookie before its first change")
                .isNotNull();
        return new Csrf(cookie, cookie.getValue());
    }

    private static org.springframework.test.web.servlet.RequestBuilder login(Csrf csrf, String email, String password) {
        return post("/api/session/login")
                .cookie(csrf.cookie())
                .header("X-XSRF-TOKEN", csrf.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content(credentials(email, password));
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private record Csrf(Cookie cookie, String token) {}
}
