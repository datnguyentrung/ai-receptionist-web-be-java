package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.repository.Training.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.data.jpa.repository.Query;
import org.hibernate.cfg.Configuration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

/** SQL/JPQL integration contracts, using only an explicitly provided disposable DB.
 * Service behavior is covered separately by LeaveRequestServiceTest/ReconciliationServiceTest.
 */
@EnabledIfEnvironmentVariable(named = "TIMETABLE_TEST_DATABASE_URL", matches = ".+")
class TimetablePostgresIntegrationTest {
    static DriverManagerDataSource source;
    static JdbcTemplate jdbc;
    static TransactionTemplate transactions;
    static String schema;
    @BeforeAll static void setup() {
        String url = System.getenv("TIMETABLE_TEST_DATABASE_URL");
        if (!url.matches("jdbc:postgresql://(127[.]0[.]0[.]1|localhost):[0-9]+/taeklink_timetable_test_[a-z0-9_]+"))
            throw new IllegalStateException("Only a disposable loopback taeklink_timetable_test_* database is allowed");
        source = new DriverManagerDataSource(url, System.getenv("TIMETABLE_TEST_DATABASE_USER"), System.getenv("TIMETABLE_TEST_DATABASE_PASSWORD"));
        jdbc = new JdbcTemplate(source);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(source));
        schema = "timetable_it_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("create schema " + schema);
        jdbc.execute("create table " + schema + ".session(id uuid primary key)");
        jdbc.execute("create table " + schema + ".booking(id uuid primary key, session_id uuid references " + schema + ".session(id), request_id uuid unique)");
    }
    @AfterAll static void cleanup() {
        if (jdbc != null && schema != null) jdbc.execute("drop schema " + schema + " cascade");
    }

    @Test void sessionRowLockSerializesTwoContendersForOneRemainingSeat() throws Exception {
        UUID sessionId = UUID.randomUUID();
        jdbc.update("insert into " + schema + ".session values(?)", sessionId);
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        Callable<Void> contender = () -> {
            assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
            transactions.executeWithoutResult(tx -> {
                jdbc.execute("set local lock_timeout = '5s'");
                jdbc.queryForObject("select id from " + schema + ".session where id=? for update", UUID.class, sessionId);
                int count = jdbc.queryForObject("select count(*) from " + schema + ".booking where session_id=?", Integer.class, sessionId);
                if (count < 1) {
                    jdbc.update("insert into " + schema + ".booking values(?,?,?)", UUID.randomUUID(), sessionId, UUID.randomUUID());
                    accepted.incrementAndGet();
                }
            });
            return null;
        };
        try {
            var first = pool.submit(contender); var second = pool.submit(contender); start.countDown();
            first.get(10, TimeUnit.SECONDS); second.get(10, TimeUnit.SECONDS);
            assertThat(accepted.get()).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from " + schema + ".booking where session_id=?", Integer.class, sessionId)).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }

    @Test void failedRepairRollsBackAllBookingWrites() {
        UUID sessionId = UUID.randomUUID();
        jdbc.update("insert into " + schema + ".session values(?)", sessionId);
        assertThatThrownBy(() -> transactions.executeWithoutResult(tx -> {
            jdbc.queryForObject("select id from " + schema + ".session where id=? for update", UUID.class, sessionId);
            jdbc.update("insert into " + schema + ".booking values(?,?,?)", UUID.randomUUID(), sessionId, UUID.randomUUID());
            throw new IllegalStateException("attendance write failed");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("select count(*) from " + schema + ".booking where session_id=?", Integer.class, sessionId)).isZero();
    }

    @Test void timetableAndReconciliationQueriesCompileAgainstActualEntityMappings() throws Exception {
        var config = new Configuration();
        config.setProperty("hibernate.connection.url", source.getUrl());
        config.setProperty("hibernate.connection.username", source.getUsername());
        config.setProperty("hibernate.connection.password", Objects.toString(source.getPassword(), ""));
        config.setProperty("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect");
        config.setProperty("hibernate.boot.allow_jdbc_metadata_access", "false");
        config.setProperty("hibernate.hbm2ddl.auto", "none");
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(jakarta.persistence.Entity.class));
        for (var candidate : scanner.findCandidateComponents("com.dat.ai_receptionist_web.domain"))
            config.addAnnotatedClass(Class.forName(candidate.getBeanClassName()));
        try (var factory = config.buildSessionFactory(); var session = factory.openSession()) {
            for (Class<?> repository : List.of(ClassSessionRepository.class, LeaveRequestRepository.class,
                    StudentSessionBookingRepository.class, SessionAttendanceRepository.class)) {
                for (var method : repository.getMethods()) {
                    Query query = method.getAnnotation(Query.class);
                    if (query == null || query.nativeQuery()) continue;
                    // Parsing catches renamed fields, invalid joins, and parameter type mismatches without production data.
                    if (query.value().stripLeading().toLowerCase(Locale.ROOT).startsWith("select")
                            || query.value().stripLeading().toLowerCase(Locale.ROOT).startsWith("from"))
                        session.createQuery(query.value(), Object.class);
                    else session.createMutationQuery(query.value());
                    if (!query.countQuery().isBlank()) session.createQuery(query.countQuery(), Object.class);
                }
            }
        }
    }
}
