package com.jeffgicharu.karo.ledger.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.jeffgicharu.karo.testing.PostgresContainer;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Migration V2 turns M1's free-text class names into class rows without losing any student's class. */
@Testcontainers
class ClassMigrationTest {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer(PostgresContainer.IMAGE);

    @Test
    void createsClassesFromExistingNamesAndLinksStudents() {
        DataSource dataSource = DataSourceBuilder.create()
                .url(postgres.getJdbcUrl())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        Flyway.configure()
                .dataSource(dataSource)
                .schemas("ledger_v1")
                .target("1")
                .load()
                .migrate();

        JdbcClient jdbc = JdbcClient.create(dataSource);
        UUID school = UUID.randomUUID();
        jdbc.sql("insert into ledger_v1.school (id, name, slug) values (:id, 'Old School', 'old')")
                .param("id", school)
                .update();
        Map<String, String> students =
                Map.of("A-1", "Grade 7 East", "A-2", "Grade 7 East", "A-3", "Form 1", "A-4", "PP2");
        students.forEach((admission, className) -> jdbc.sql("""
                                insert into ledger_v1.student (id, school_id, admission_number, full_name, class_name)
                                values (gen_random_uuid(), :school, :admission, 'Someone', :className)
                                """)
                .param("school", school)
                .param("admission", admission)
                .param("className", className)
                .update());

        Flyway.configure().dataSource(dataSource).schemas("ledger_v1").load().migrate();

        List<String> classes = jdbc.sql(
                        "select name || coalesce('/' || stream, '') from ledger_v1.school_class order by 1")
                .query(String.class)
                .list();
        assertThat(classes).containsExactly("Form 1", "Grade 7/East", "PP2");
        assertThat(jdbc.sql("select count(*) from ledger_v1.student where class_id is null")
                        .query(Long.class)
                        .single())
                .isZero();
    }
}
