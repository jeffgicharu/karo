package com.jeffgicharu.karo.ledger.demo;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** The simulator's balances answer only direct calls from inside the deployment. */
@SpringBootTest(properties = {"karo.messaging.outbox.relay-enabled=false", "karo.demo.simulator-feed=true"})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@Import({KaroContainers.class, TestTokens.Trust.class})
class SimulatorFeedTest {

    @Autowired
    MockMvc mvc;

    @Test
    void givesTheSimulatorWhoOwesAndHowMuch() throws Exception {
        mvc.perform(get("/internal/demo/balances").with(request -> {
                    request.setRemoteAddr("172.18.0.7");
                    return request;
                }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(48))
                .andExpect(jsonPath("$[0].admissionNumber").isNotEmpty())
                .andExpect(jsonPath("$[0].guardianPhoneHash").isNotEmpty())
                .andExpect(jsonPath("$[0].balanceMinor").isNumber())
                .andExpect(jsonPath("$[0].fullName").doesNotExist());
    }

    @Test
    void isNotThereForCallersOutsideThePrivateNetworkOrBehindAProxy() throws Exception {
        mvc.perform(get("/internal/demo/balances").with(request -> {
                    request.setRemoteAddr("203.0.113.9");
                    return request;
                }))
                .andExpect(status().isNotFound());
        mvc.perform(get("/internal/demo/balances").header("X-Forwarded-For", "203.0.113.9"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/internal/demo/balances").header("Forwarded", "for=203.0.113.9"))
                .andExpect(status().isNotFound());
    }
}
