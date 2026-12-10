package com.jeffgicharu.karo.ledger.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jeffgicharu.karo.testing.KaroContainers;
import com.jeffgicharu.karo.testing.TestTokens;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The website publishes the API reference from a copy of the OpenAPI document kept in the repository. This
 * test fails when the copy no longer matches the code; run it with KARO_UPDATE_SNAPSHOTS=1 to rewrite it.
 */
@SpringBootTest(properties = "karo.messaging.outbox.relay-enabled=false")
@AutoConfigureMockMvc
@Import({KaroContainers.class, TestTokens.Trust.class})
class OpenApiSnapshotTest {

    static final Path PUBLISHED = Path.of("../../web/site/src/data/openapi/ledger.json");

    @Autowired
    MockMvc mvc;

    @Test
    void theWebsitesCopyOfTheApiDescriptionIsCurrent() throws Exception {
        String body = mvc.perform(get("/v3/api-docs").header("Authorization", TestTokens.bursar(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        JsonMapper json = JsonMapper.builder()
                .enable(SerializationFeature.INDENT_OUTPUT)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .build();
        JsonNode current = json.readTree(body);
        String pretty = json.writeValueAsString(json.treeToValue(current, Object.class)) + "\n";

        if (System.getenv("KARO_UPDATE_SNAPSHOTS") != null || !Files.exists(PUBLISHED)) {
            Files.createDirectories(PUBLISHED.getParent());
            Files.writeString(PUBLISHED, pretty);
        }
        assertThat(json.readTree(Files.readString(PUBLISHED)))
                .as("web/site/src/data/openapi/ledger.json is out of date: run this test with "
                        + "KARO_UPDATE_SNAPSHOTS=1 and commit the result")
                .isEqualTo(current);
    }
}
