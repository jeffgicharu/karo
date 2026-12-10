package com.jeffgicharu.karo.notify;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.notify.sms.Masking;
import com.jeffgicharu.karo.security.Role;
import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.util.UUID;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import({KaroContainers.class, TestTokens.Trust.class})
class InternalSmsTest {

    static final String GATEWAY =
            TestTokens.bearer("gateway", Role.SERVICE, null, null, TestTokens.ISSUER, "karo-services");

    @Autowired
    MockMvc mvc;

    @Test
    void acceptsMessagesFromOtherServices() throws Exception {
        mvc.perform(
                        post("/internal/sms")
                                .header("Authorization", GATEWAY)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"to\":\"254712345678\",\"text\":\"Your code is 123456\",\"purpose\":\"SIGN_IN_CODE\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.messageId").exists());
    }

    @Test
    void refusesPeopleEvenWhenSignedIn() throws Exception {
        mvc.perform(post("/internal/sms")
                        .header("Authorization", TestTokens.bursar(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"to\":\"254712345678\",\"text\":\"x\",\"purpose\":\"SIGN_IN_CODE\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void reportsHealthyWhenStarted() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void masksPhoneNumbersForLogs() {
        Assertions.assertThat(Masking.phone("254712345678")).isEqualTo("2547*****678");
    }
}
