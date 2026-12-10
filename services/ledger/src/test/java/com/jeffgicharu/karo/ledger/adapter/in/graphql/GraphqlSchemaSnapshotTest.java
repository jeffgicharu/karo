package com.jeffgicharu.karo.ledger.adapter.in.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * The website renders the GraphQL reference from a copy of the schema kept beside it. This test fails when the
 * copy differs from the schema the ledger serves; run it with KARO_UPDATE_SNAPSHOTS=1 to rewrite it.
 */
class GraphqlSchemaSnapshotTest {

    static final Path SOURCE = Path.of("src/main/resources/graphql/schema.graphqls");
    static final Path PUBLISHED = Path.of("../../web/site/src/data/graphql/schema.graphqls");

    @Test
    void theWebsitesCopyOfTheSchemaIsCurrent() throws Exception {
        String schema = Files.readString(SOURCE);
        if (System.getenv("KARO_UPDATE_SNAPSHOTS") != null || !Files.exists(PUBLISHED)) {
            Files.createDirectories(PUBLISHED.getParent());
            Files.writeString(PUBLISHED, schema);
        }
        assertThat(Files.readString(PUBLISHED))
                .as("web/site/src/data/graphql/schema.graphqls is out of date: run this test with "
                        + "KARO_UPDATE_SNAPSHOTS=1 and commit the result")
                .isEqualTo(schema);
    }
}
