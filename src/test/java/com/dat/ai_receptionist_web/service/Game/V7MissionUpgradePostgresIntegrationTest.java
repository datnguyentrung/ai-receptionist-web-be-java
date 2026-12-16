package com.dat.ai_receptionist_web.service.Game;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="PHASE5_UPGRADE_DB", matches="taeklink_v7_test_upgrade_[a-z0-9]+")
class V7MissionUpgradePostgresIntegrationTest {
    private final String url = "jdbc:postgresql://127.0.0.1:55436/" + System.getenv("PHASE5_UPGRADE_DB");
    private static final String TENANT = "00000000-0000-4000-8000-000000000001";

    private Connection open(String user) throws SQLException {
        return DriverManager.getConnection(url, user, "");
    }

    private void migrate(String version) {
        Flyway.configure().javaMigrations(new com.dat.ai_receptionist_web.migration.V63__migrate_marketing_tokens(new org.springframework.mock.env.MockEnvironment())).dataSource(url, "postgres", "").target(version).load().migrate();
    }

    private int count(Statement stmt, String query) throws SQLException {
        try (var rs = stmt.executeQuery(query)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    @Test
    void upgradeAndRaceAsRestrictedApplication() throws Exception {
        UUID assignment = UUID.randomUUID(), student = UUID.randomUUID();
        try (var owner = open("postgres"); var sql = owner.createStatement()) {
            assertEquals(0, count(sql, "select count(*) from pg_namespace where nspname in ('game','core')"));
            migrate("43");
            sql.execute(Files.readString(Path.of("src/test/resources/phase5-owner.sql")));
            migrate("72");
            sql.execute("""
                insert into game.game_mission_assignment
                (assignment_id,tenant_id,student_id,local_date,mission_group,template_id,params_json,catalog_version)
                values ('%s','%s','%s',current_date,'FITNESS','legacy','{}','7')
                """.formatted(assignment, TENANT, student));
            migrate("73");
            sql.execute("""
                grant usage on schema game,security to phase5_app,phase5_check;
                grant select on all tables in schema game to phase5_check;
                grant select,insert,update,delete on all tables in schema game to phase5_app;
                """);
            assertEquals(1, count(sql,"select count(*) from flyway_schema_history where version='73' and success"));
            assertEquals(8, count(sql, """
                select count(*) from pg_class where relnamespace='game'::regnamespace
                and relname in ('game_v7_daily_slot','game_v7_mission_template','game_v7_mission_entitlement',
                'game_v7_quiz_question','game_v7_quiz_review_queue','game_v7_student_stat_form',
                'game_v7_coach_rest_override','game_v7_student_difficulty_unlock')
                and relrowsecurity and relforcerowsecurity
                """));
        }
        try (var app = open("phase5_app"); var sql = app.createStatement()) {
            assertEquals(0, count(sql,"select count(*) from pg_roles where rolname=current_user and (rolsuper or rolbypassrls)"));
            sql.execute("set app.tenant_id='" + TENANT + "'");
            assertEquals(10, count(sql,"select count(*) from game.game_v7_mission_template"));
            assertEquals(6, count(sql,"select count(*) from game.game_v7_quiz_question"));
            assertEquals(1, count(sql,"select count(*) from game.game_mission_assignment where template_id='legacy'"));
            String insert = """
                insert into game.game_v7_mission_entitlement
                (entitlement_id,tenant_id,student_id,daily_assignment_id,slot_id,entitlement_index,source,status,unlock_proof_id)
                values (gen_random_uuid(),'%s','%s','%s','A',%d,'QUIZ','AVAILABLE','%s')
                """;
            UUID proof = UUID.randomUUID();
            sql.execute(insert.formatted(TENANT,student,assignment,3,proof));
            assertEquals("23505",assertThrows(SQLException.class, () ->
                sql.execute(insert.formatted(TENANT,student,assignment,4,proof))).getSQLState());
            assertEquals("23514",assertThrows(SQLException.class, () ->
                sql.execute(insert.formatted(TENANT,student,assignment,5,UUID.randomUUID()))).getSQLState());
            sql.execute("set app.tenant_id='" + UUID.randomUUID() + "'");
            assertEquals(0,count(sql,"select count(*) from game.game_v7_mission_entitlement"));
            assertEquals(0,count(sql,"select count(*) from game.game_mission_assignment"));
            assertEquals("42501",assertThrows(SQLException.class, () ->
                sql.execute(insert.formatted(TENANT,student,assignment,4,UUID.randomUUID()))).getSQLState());
        }
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (String[] change : new String[][]{{"AVAILABLE","RESERVED"},{"RESERVED","CONSUMED"}}) {
                var gate = new CyclicBarrier(2);
                Callable<Integer> task = () -> {
                    try (var app = open("phase5_app"); var sql = app.createStatement()) {
                        sql.execute("set app.tenant_id='" + TENANT + "'");
                        gate.await(10, TimeUnit.SECONDS);
                        return sql.executeUpdate("update game.game_v7_mission_entitlement set status='" +
                            change[1] + "' where status='" + change[0] + "'");
                    }
                };
                var first = pool.submit(task);
                var second = pool.submit(task);
                assertEquals(1,first.get()+second.get());
            }
        }
        try (var verifier = open("phase5_check"); var sql = verifier.createStatement()) {
            sql.execute("set app.tenant_id='" + TENANT + "'");
            assertEquals(1,count(sql,"select count(*) from game.game_v7_mission_entitlement where status='CONSUMED'"));
        }
    }
}


