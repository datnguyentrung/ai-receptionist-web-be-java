package com.dat.ai_receptionist_web.service.Game;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.sql.DriverManager;
import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in migration smoke test on a dedicated database. Does not prove reward concurrency. */
@EnabledIfEnvironmentVariable(named="V7_TEST_DATABASE_URL", matches=".+")
class V7MissionPostgresIntegrationTest {
    @Test void migrationsReachV73OnRealPostgres() throws Exception {
        String url = System.getenv("V7_TEST_DATABASE_URL");
        assertThat(url).matches("jdbc:postgresql://(127[.]0[.]0[.]1|localhost):[0-9]+/taeklink_v7_test_[a-z0-9_]+");
        String user = System.getenv("V7_TEST_DATABASE_USER");
        String password = System.getenv("V7_TEST_DATABASE_PASSWORD");
        var flyway = Flyway.configure().javaMigrations(new com.dat.ai_receptionist_web.migration.V63__migrate_marketing_tokens(new org.springframework.mock.env.MockEnvironment())).dataSource(url, user, password)
                .locations("classpath:db/migration").target("73").load();
        flyway.migrate();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("73");
        try (var connection = DriverManager.getConnection(url, user, password);
             var query = connection.createStatement();
             var result = query.executeQuery("SELECT version()")) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString(1)).contains("PostgreSQL");
        }
    }
}
