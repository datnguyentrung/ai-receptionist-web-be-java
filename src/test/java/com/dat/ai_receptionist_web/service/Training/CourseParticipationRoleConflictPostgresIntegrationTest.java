package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.config.TenantDataSourceConfig;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.dto.Finance.WalletCommandDTO;
import com.dat.ai_receptionist_web.dto.Training.CourseStaffAssignmentDTO;
import com.dat.ai_receptionist_web.dto.Training.StudentEnrollmentDTO;
import com.dat.ai_receptionist_web.dto.Training.StudentEnrollmentScheduleDTO;
import com.dat.ai_receptionist_web.enums.Training.AssignmentType;
import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseScheduleMapper;
import com.dat.ai_receptionist_web.mapper.Finance.WalletCommandMapper;
import com.dat.ai_receptionist_web.mapper.Training.CourseStaffAssignmentMapper;
import com.dat.ai_receptionist_web.mapper.Training.StudentEnrollmentMapper;
import com.dat.ai_receptionist_web.mapper.Training.StudentEnrollmentScheduleMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletTransactionRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Training.JdbcParticipationRoleConflictQueryRepository;
import com.dat.ai_receptionist_web.repository.Training.ParticipationRoleConflictQueryRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentScheduleRepository;
import com.dat.ai_receptionist_web.service.Catalog.TrainingPlanSchedulePolicy;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver;
import com.dat.ai_receptionist_web.service.Finance.WalletCommandService;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.CourseStaffAssignmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Real PostgreSQL integration and concurrency/race verification for STUDENT vs STAFF
 * participation role mutual exclusion.
 *
 * <p>Mirrors {@link TimetablePostgresIntegrationTest}: gated on {@code TIMETABLE_TEST_DATABASE_URL}
 * pointing strictly to a disposable loopback {@code taeklink_timetable_test_*} database, executes
 * full Flyway migrations (including V42 tenant-prefixed constraints and V43 FORCE RLS), wraps the
 * pool with {@link TenantDataSourceConfig}, and drives real Spring JPA/JDBC repositories and
 * production services across independent database connections.
 */
@EnabledIfEnvironmentVariable(named = "TIMETABLE_TEST_DATABASE_URL", matches = ".+")
class CourseParticipationRoleConflictPostgresIntegrationTest {

    private static final String LOOPBACK_TEST_DB_REGEX =
            "jdbc:postgresql://(127[.]0[.]0[.]1|localhost):[0-9]+/taeklink_timetable_test_[a-z0-9_]+";

    private static final String COUNT_CROSS_ROLE_OVERLAPS_SQL = """
            SELECT COUNT(*)
            FROM training.student_enrollment e
            JOIN training.student_enrollment_schedule ses
              ON ses.tenant_id = e.tenant_id
             AND ses.student_enrollment_id = e.student_enrollment_id
            JOIN catalog.course_schedule student_cs
              ON student_cs.tenant_id = ses.tenant_id
             AND student_cs.course_schedule_id = ses.course_schedule_id
            JOIN training.course_staff_assignment csa
              ON csa.tenant_id = e.tenant_id
             AND csa.staff_person_id = e.student_person_id
            JOIN catalog.course_schedule staff_cs
              ON staff_cs.tenant_id = csa.tenant_id
             AND staff_cs.course_schedule_id = csa.course_schedule_id
             AND staff_cs.course_id = student_cs.course_id
            WHERE e.tenant_id = ?
              AND e.status IN ('ACTIVE', 'PENDING_START', 'COMPLETED', 'EXPIRED')
              AND csa.assignment_status IN ('ACTIVE', 'PENDING', 'SUSPENDED', 'ENDED')
              AND csa.start_date <= e.end_date
              AND (csa.end_date IS NULL OR csa.end_date >= e.start_date)
            """;

    private static HikariDataSource rawDataSource;
    private static JdbcTemplate adminJdbc;
    private static AnnotationConfigApplicationContext context;
    private static TransactionTemplate txTemplate;
    private static PlatformTransactionManager txManager;
    private static CourseParticipationRoleGuard roleGuard;
    private static StudentEnrollmentService studentEnrollmentService;
    private static CourseStaffAssignmentService staffAssignmentService;
    private static StudentEnrollmentScheduleService enrollmentScheduleService;
    private static WalletCommandService walletCommandService;
    private static DualRoleTestPersonCodePolicy personCodePolicy;
    private static JdbcTemplate tenantJdbc;

    private static UUID tenantId;
    private static UUID adminUserId;
    private static UUID studentPositionId;
    private static UUID coachPositionId;
    private static UUID branchId;
    private static UUID courseAId;
    private static UUID courseBId;
    private static UUID scheduleA1Id;
    private static UUID scheduleA2Id;
    private static UUID scheduleB1Id;
    private static UUID planAId;

    @BeforeAll
    static void bootRealPostgresContext() {
        String url = System.getenv("TIMETABLE_TEST_DATABASE_URL");
        if (url == null || !url.matches(LOOPBACK_TEST_DB_REGEX)) {
            throw new IllegalStateException(
                    "Only a disposable loopback taeklink_timetable_test_* database is allowed");
        }
        String user = System.getenv("TIMETABLE_TEST_DATABASE_USER");
        String password = System.getenv("TIMETABLE_TEST_DATABASE_PASSWORD");

        HikariConfig hikariConfig = new HikariConfig();
        hikariConfig.setJdbcUrl(url);
        hikariConfig.setUsername(user);
        hikariConfig.setPassword(password);
        hikariConfig.setMaximumPoolSize(8);
        hikariConfig.setMinimumIdle(2);
        hikariConfig.setAutoCommit(false);
        rawDataSource = new HikariDataSource(hikariConfig);

        Flyway flyway = Flyway.configure()
                .dataSource(rawDataSource)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load();
        flyway.clean();
        flyway.migrate();

        adminJdbc = new JdbcTemplate(rawDataSource);

        TestPostgresConfig.rawSource = rawDataSource;
        context = new AnnotationConfigApplicationContext(TestPostgresConfig.class);
        txManager = context.getBean(PlatformTransactionManager.class);
        txTemplate = new TransactionTemplate(txManager);
        roleGuard = context.getBean(CourseParticipationRoleGuard.class);
        studentEnrollmentService = context.getBean(StudentEnrollmentService.class);
        staffAssignmentService = context.getBean(CourseStaffAssignmentService.class);
        enrollmentScheduleService = context.getBean(StudentEnrollmentScheduleService.class);
        walletCommandService = context.getBean(WalletCommandService.class);
        personCodePolicy = context.getBean(DualRoleTestPersonCodePolicy.class);
        tenantJdbc = new JdbcTemplate(context.getBean("tenantDataSource", DataSource.class));

        seedBaseTenantCatalog();
    }

    @AfterAll
    static void shutdown() {
        TenantContext.clear();
        if (context != null) {
            context.close();
        }
        if (rawDataSource != null) {
            rawDataSource.close();
        }
    }

    @BeforeEach
    void resetPerTest() {
        personCodePolicy.allowDualRole(false);
        TenantContext.setTenantId(tenantId);
    }

    @AfterEach
    void clearTenantContext() {
        personCodePolicy.allowDualRole(false);
        TenantContext.clear();
    }

    @Test
    void concurrentStudentVsStaff_studentWinsFirst_staffGets409AndZeroOverlaps() throws Exception {
        UUID personId = createPerson("STUDENT", "VQ_RACE_S1");
        UUID purchaseId = createPurchaseFixture(personId, planAId);
        LocalDate start = LocalDate.of(2026, 6, 1);
        LocalDate end = LocalDate.of(2026, 8, 31);

        CountDownLatch studentHoldsLock = new CountDownLatch(1);
        CountDownLatch releaseStudentCommit = new CountDownLatch(1);
        CountDownLatch staffStarted = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Void> studentTx = pool.submit(() -> withTenant(() -> {
                txTemplate.executeWithoutResult(status -> {
                    roleGuard.assertNoStaffConflictForStudent(
                            personId, List.of(courseAId), start, end, StudentEnrollmentStatus.ACTIVE);
                    insertStudentEnrollmentWithSchedule(personId, purchaseId, scheduleA1Id, start, end, "ACTIVE");
                    studentHoldsLock.countDown();
                    awaitLatch(releaseStudentCommit);
                });
                return null;
            }));

            assertThat(studentHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> staffTx = pool.submit(() -> withTenant(() -> {
                staffStarted.countDown();
                try {
                    txTemplate.executeWithoutResult(status -> {
                        roleGuard.assertNoStudentConflictForStaff(
                                personId, List.of(courseAId), LocalDate.of(2026, 7, 1), LocalDate.of(2026, 9, 30),
                                CourseStaffAssignmentStatus.ACTIVE);
                        insertStaffAssignment(personId, scheduleA1Id, LocalDate.of(2026, 7, 1),
                                LocalDate.of(2026, 9, 30), "ACTIVE");
                    });
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            assertThat(staffStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitLockWaiterOnRelation("person");
            releaseStudentCommit.countDown();

            studentTx.get(10, TimeUnit.SECONDS);
            Throwable staffFailure = staffTx.get(10, TimeUnit.SECONDS);

            assertConflict409(staffFailure);
            assertZeroCrossRoleOverlaps();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentStudentVsStaff_staffWinsFirst_studentGets409AndZeroOverlaps() throws Exception {
        UUID personId = createPerson("COACH", "VQ_RACE_T1");
        UUID purchaseId = createPurchaseFixture(personId, planAId);
        LocalDate start = LocalDate.of(2026, 6, 1);
        LocalDate end = LocalDate.of(2026, 8, 31);

        CountDownLatch staffHoldsLock = new CountDownLatch(1);
        CountDownLatch releaseStaffCommit = new CountDownLatch(1);
        CountDownLatch studentStarted = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Void> staffTx = pool.submit(() -> withTenant(() -> {
                txTemplate.executeWithoutResult(status -> {
                    roleGuard.assertNoStudentConflictForStaff(
                            personId, List.of(courseAId), start, null, CourseStaffAssignmentStatus.ACTIVE);
                    insertStaffAssignment(personId, scheduleA1Id, start, null, "ACTIVE");
                    staffHoldsLock.countDown();
                    awaitLatch(releaseStaffCommit);
                });
                return null;
            }));

            assertThat(staffHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> studentTx = pool.submit(() -> withTenant(() -> {
                studentStarted.countDown();
                try {
                    txTemplate.executeWithoutResult(status -> {
                        roleGuard.assertNoStaffConflictForStudent(
                                personId, List.of(courseAId), LocalDate.of(2026, 7, 1), end,
                                StudentEnrollmentStatus.ACTIVE);
                        insertStudentEnrollmentWithSchedule(personId, purchaseId, scheduleA1Id,
                                LocalDate.of(2026, 7, 1), end, "ACTIVE");
                    });
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            assertThat(studentStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitLockWaiterOnRelation("person");
            releaseStaffCommit.countDown();

            staffTx.get(10, TimeUnit.SECONDS);
            Throwable studentFailure = studentTx.get(10, TimeUnit.SECONDS);

            assertConflict409(studentFailure);
            assertZeroCrossRoleOverlaps();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rollbackOfFirstLockHolderAllowsSecondTransactionToSucceed() throws Exception {
        UUID personId = createPerson("COACH", "VQ_RACE_RB");
        UUID purchaseId = createPurchaseFixture(personId, planAId);
        LocalDate start = LocalDate.of(2026, 6, 1);
        LocalDate end = LocalDate.of(2026, 8, 31);

        CountDownLatch firstHoldsLock = new CountDownLatch(1);
        CountDownLatch releaseRollback = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Throwable> firstTx = pool.submit(() -> withTenant(() -> {
                try {
                    txTemplate.executeWithoutResult(status -> {
                        roleGuard.assertNoStaffConflictForStudent(
                                personId, List.of(courseAId), start, end, StudentEnrollmentStatus.ACTIVE);
                        insertStudentEnrollmentWithSchedule(personId, purchaseId, scheduleA1Id, start, end, "ACTIVE");
                        firstHoldsLock.countDown();
                        awaitLatch(releaseRollback);
                        throw new IllegalStateException("simulated rollback");
                    });
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            assertThat(firstHoldsLock.await(5, TimeUnit.SECONDS)).isTrue();

            Future<UUID> secondTx = pool.submit(() -> withTenant(() -> {
                secondStarted.countDown();
                return txTemplate.execute(status -> {
                    roleGuard.assertNoStudentConflictForStaff(
                            personId, List.of(courseAId), start, end, CourseStaffAssignmentStatus.ACTIVE);
                    return insertStaffAssignment(personId, scheduleA1Id, start, end, "ACTIVE");
                });
            }));

            assertThat(secondStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitLockWaiterOnRelation("person");
            releaseRollback.countDown();

            assertThat(firstTx.get(10, TimeUnit.SECONDS)).isInstanceOf(IllegalStateException.class);
            UUID createdStaffId = secondTx.get(10, TimeUnit.SECONDS);
            assertThat(createdStaffId).isNotNull();
            assertZeroCrossRoleOverlaps();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void createStaffVsUpdateEnrollmentExtendingEndDate_serializesExactlyOneWinner() throws Exception {
        personCodePolicy.allowDualRole(true);
        UUID personId = createPerson("STUDENT", "VQ_RACE_UPD");
        UUID purchaseId = createPurchaseFixture(personId, planAId);

        StudentEnrollmentDTO.Response created = studentEnrollmentService.create(
                new StudentEnrollmentDTO.CreateRequest(
                        personId, purchaseId, List.of(scheduleA1Id),
                        LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 30), StudentEnrollmentStatus.ACTIVE));

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Throwable> updateEnrollment = pool.submit(() -> withTenant(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    studentEnrollmentService.update(
                            created.studentEnrollmentId(),
                            new StudentEnrollmentDTO.UpdateRequest(
                                    personId, purchaseId, List.of(scheduleA1Id),
                                    LocalDate.of(2026, 6, 1), LocalDate.of(2026, 8, 31),
                                    StudentEnrollmentStatus.ACTIVE));
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            Future<Throwable> createStaff = pool.submit(() -> withTenant(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    staffAssignmentService.create(new CourseStaffAssignmentDTO.CreateRequest(
                            personId, scheduleA2Id, AssignmentType.ASSISTANT_COACH,
                            LocalDate.of(2026, 7, 15), LocalDate.of(2026, 9, 15),
                            CourseStaffAssignmentStatus.ACTIVE, "race"));
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            assertExactlyOneSucceededAndOne409(updateEnrollment.get(10, TimeUnit.SECONDS),
                    createStaff.get(10, TimeUnit.SECONDS));
            assertZeroCrossRoleOverlaps();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void addScheduleLinkVsCreateStaff_serializesExactlyOneWinner() throws Exception {
        personCodePolicy.allowDualRole(true);
        UUID personId = createPerson("STUDENT", "VQ_RACE_LNK");
        UUID purchaseId = createPurchaseFixture(personId, planAId);

        StudentEnrollmentDTO.Response enrollment = studentEnrollmentService.create(
                new StudentEnrollmentDTO.CreateRequest(
                        personId, purchaseId, List.of(scheduleA1Id),
                        LocalDate.of(2026, 6, 1), LocalDate.of(2026, 8, 31), StudentEnrollmentStatus.ACTIVE));

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Throwable> addScheduleLink = pool.submit(() -> withTenant(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    enrollmentScheduleService.create(
                            enrollment.studentEnrollmentId(),
                            new StudentEnrollmentScheduleDTO.UpsertRequest(scheduleB1Id));
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            Future<Throwable> createStaffOnCourseB = pool.submit(() -> withTenant(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    staffAssignmentService.create(new CourseStaffAssignmentDTO.CreateRequest(
                            personId, scheduleB1Id, AssignmentType.ASSISTANT_COACH,
                            LocalDate.of(2026, 7, 1), LocalDate.of(2026, 9, 30),
                            CourseStaffAssignmentStatus.ACTIVE, "race-b"));
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            assertExactlyOneSucceededAndOne409(addScheduleLink.get(10, TimeUnit.SECONDS),
                    createStaffOnCourseB.get(10, TimeUnit.SECONDS));
            assertZeroCrossRoleOverlaps();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void batchStaffCreateVsPurchaseTrainingPlan_rollsBackWalletLedgerAndPurchaseOn409() throws Exception {
        personCodePolicy.allowDualRole(true);
        UUID personId = createPerson("STUDENT", "VQ_RACE_WAL");
        BigDecimal initialBalance = BigDecimal.valueOf(500_000);
        UUID walletId = createWalletFixture(personId, initialBalance);

        // First: deterministic 409 on purchaseTrainingPlan when staff assignment already exists,
        // proving wallet balance, wallet_transaction, course_purchase, and student_enrollment remain untouched.
        staffAssignmentService.createBatch(new CourseStaffAssignmentDTO.BatchCreateRequest(
                personId, List.of(scheduleA1Id, scheduleA2Id), AssignmentType.ASSISTANT_COACH,
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 9, 30),
                CourseStaffAssignmentStatus.ACTIVE, "batch-staff"));

        WalletCommandDTO.TrainingPlanPurchaseRequest purchaseReq = new WalletCommandDTO.TrainingPlanPurchaseRequest(
                personId,
                planAId,
                LocalDate.of(2026, 7, 1),
                List.of(new WalletCommandDTO.RecurringScheduleSelection(scheduleA1Id)),
                "ext-ref-409-" + UUID.randomUUID(),
                "should roll back");

        assertThatThrownBy(() -> walletCommandService.purchaseTrainingPlan(purchaseReq, adminUserId))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        assertThat(queryWalletBalance(walletId)).isEqualByComparingTo(initialBalance);
        assertThat(countRows("finance.wallet_transaction", "wallet_id", walletId)).isZero();
        assertThat(countRows("finance.course_purchase", "student_person_id", personId)).isZero();
        assertThat(countRows("training.student_enrollment", "student_person_id", personId)).isZero();

        // Second: simultaneous race between batch staff create and purchaseTrainingPlan on a fresh person
        UUID racePersonId = createPerson("STUDENT", "VQ_RACE_W2");
        UUID raceWalletId = createWalletFixture(racePersonId, initialBalance);
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Throwable> batchStaff = pool.submit(() -> withTenant(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    staffAssignmentService.createBatch(new CourseStaffAssignmentDTO.BatchCreateRequest(
                            racePersonId, List.of(scheduleA1Id, scheduleA2Id), AssignmentType.ASSISTANT_COACH,
                            LocalDate.of(2026, 6, 1), LocalDate.of(2026, 9, 30),
                            CourseStaffAssignmentStatus.ACTIVE, "batch-race"));
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            Future<Throwable> purchase = pool.submit(() -> withTenant(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    walletCommandService.purchaseTrainingPlan(
                            new WalletCommandDTO.TrainingPlanPurchaseRequest(
                                    racePersonId,
                                    planAId,
                                    LocalDate.of(2026, 7, 1),
                                    List.of(new WalletCommandDTO.RecurringScheduleSelection(scheduleA1Id)),
                                    "ext-ref-race-" + UUID.randomUUID(),
                                    "race-purchase"),
                            adminUserId);
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            Throwable staffResult = batchStaff.get(10, TimeUnit.SECONDS);
            Throwable purchaseResult = purchase.get(10, TimeUnit.SECONDS);
            assertExactlyOneSucceededAndOne409(staffResult, purchaseResult);
            if (purchaseResult != null) {
                assertThat(queryWalletBalance(raceWalletId)).isEqualByComparingTo(initialBalance);
                assertThat(countRows("finance.wallet_transaction", "wallet_id", raceWalletId)).isZero();
                assertThat(countRows("finance.course_purchase", "student_person_id", racePersonId)).isZero();
            }
            assertZeroCrossRoleOverlaps();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void transitionedPersonFullServiceFlow_provesGuardExecutesPastPersonCodePolicy() {
        // Real PersonCodePolicy enforcement active (no dual-role bypass)
        personCodePolicy.allowDualRole(false);

        // Direction 1: STUDENT enrolls -> promoted to COACH -> staff assignment rejected by guard (NOT PersonCodePolicy)
        UUID studentToCoachId = createPerson("STUDENT", "VQ_TRN_S2C");
        UUID purchaseId1 = createPurchaseFixture(studentToCoachId, planAId);
        studentEnrollmentService.create(new StudentEnrollmentDTO.CreateRequest(
                studentToCoachId, purchaseId1, List.of(scheduleA1Id),
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 8, 31), StudentEnrollmentStatus.ACTIVE));

        transitionPersonPosition(studentToCoachId, coachPositionId);

        assertThatThrownBy(() -> staffAssignmentService.create(new CourseStaffAssignmentDTO.CreateRequest(
                studentToCoachId, scheduleA2Id, AssignmentType.ASSISTANT_COACH,
                LocalDate.of(2026, 7, 1), LocalDate.of(2026, 9, 30),
                CourseStaffAssignmentStatus.ACTIVE, "promoted-coach")))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        // Direction 2: COACH assigned -> transitions to STUDENT -> enrollment rejected by guard (NOT PersonCodePolicy)
        UUID coachToStudentId = createPerson("COACH", "VQ_TRN_C2S");
        staffAssignmentService.create(new CourseStaffAssignmentDTO.CreateRequest(
                coachToStudentId, scheduleA1Id, AssignmentType.ASSISTANT_COACH,
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 8, 31),
                CourseStaffAssignmentStatus.ACTIVE, "initial-coach"));

        transitionPersonPosition(coachToStudentId, studentPositionId);
        UUID purchaseId2 = createPurchaseFixture(coachToStudentId, planAId);

        assertThatThrownBy(() -> studentEnrollmentService.create(new StudentEnrollmentDTO.CreateRequest(
                coachToStudentId, purchaseId2, List.of(scheduleA2Id),
                LocalDate.of(2026, 7, 1), LocalDate.of(2026, 9, 30), StudentEnrollmentStatus.ACTIVE)))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        assertZeroCrossRoleOverlaps();
    }

    @Test
    void nonConflictingDimensionsAndBoundaryDatesBehaveCorrectly() {
        personCodePolicy.allowDualRole(false);
        UUID person1 = createPerson("STUDENT", "VQ_BND_P1");
        UUID person2 = createPerson("COACH", "VQ_BND_P2");
        UUID purchase1 = createPurchaseFixture(person1, planAId);

        // Person 1 enrolls in Course A for [2026-06-01, 2026-06-30]
        studentEnrollmentService.create(new StudentEnrollmentDTO.CreateRequest(
                person1, purchase1, List.of(scheduleA1Id),
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 30), StudentEnrollmentStatus.ACTIVE));

        // Different person + same course + same dates -> succeeds
        staffAssignmentService.create(new CourseStaffAssignmentDTO.CreateRequest(
                person2, scheduleA1Id, AssignmentType.ASSISTANT_COACH,
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 30),
                CourseStaffAssignmentStatus.ACTIVE, "different-person"));

        // Transition person 1 to COACH
        transitionPersonPosition(person1, coachPositionId);

        // Same person + different course (Course B) + same dates -> succeeds
        staffAssignmentService.create(new CourseStaffAssignmentDTO.CreateRequest(
                person1, scheduleB1Id, AssignmentType.ASSISTANT_COACH,
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 30),
                CourseStaffAssignmentStatus.ACTIVE, "different-course"));

        // Adjacent non-overlapping dates (endDate + 1 day = 2026-07-01) -> succeeds
        staffAssignmentService.create(new CourseStaffAssignmentDTO.CreateRequest(
                person1, scheduleA1Id, AssignmentType.ASSISTANT_COACH,
                LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31),
                CourseStaffAssignmentStatus.ACTIVE, "adjacent-next-day"));

        // Same boundary day (2026-06-30 == enrollment.endDate) -> conflicts with 409
        assertThatThrownBy(() -> staffAssignmentService.create(new CourseStaffAssignmentDTO.CreateRequest(
                person1, scheduleA2Id, AssignmentType.ASSISTANT_COACH,
                LocalDate.of(2026, 6, 30), LocalDate.of(2026, 7, 15),
                CourseStaffAssignmentStatus.ACTIVE, "same-boundary-day")))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

        assertZeroCrossRoleOverlaps();
    }

    @Test
    void tenantDataSourceConfigWithExplicitReadCommitted_hasZeroIsolationErrorsAndSeesFreshCommits() throws Exception {
        UUID personId = createPerson("COACH", "VQ_RC_TEST");
        UUID purchaseId = createPurchaseFixture(personId, planAId);
        LocalDate start = LocalDate.of(2026, 10, 1);
        LocalDate end = LocalDate.of(2026, 10, 31);

        TransactionTemplate explicitReadCommitted = new TransactionTemplate(txManager);
        explicitReadCommitted.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        CountDownLatch holderLocked = new CountDownLatch(1);
        CountDownLatch allowCommit = new CountDownLatch(1);
        CountDownLatch waiterStarted = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> tx1 = pool.submit(() -> withTenant(() -> explicitReadCommitted.execute(status -> {
                String tenantGuc = tenantJdbc.queryForObject("SELECT current_setting('app.tenant_id', true)", String.class);
                roleGuard.assertNoStaffConflictForStudent(
                        personId, List.of(courseAId), start, end, StudentEnrollmentStatus.ACTIVE);
                insertStudentEnrollmentWithSchedule(personId, purchaseId, scheduleA1Id, start, end, "ACTIVE");
                holderLocked.countDown();
                awaitLatch(allowCommit);
                return tenantGuc;
            })));

            assertThat(holderLocked.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> tx2 = pool.submit(() -> withTenant(() -> {
                waiterStarted.countDown();
                try {
                    explicitReadCommitted.executeWithoutResult(status ->
                            roleGuard.assertNoStudentConflictForStaff(
                                    personId, List.of(courseAId), start, end, CourseStaffAssignmentStatus.ACTIVE));
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));

            assertThat(waiterStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitLockWaiterOnRelation("person");
            allowCommit.countDown();

            assertThat(tx1.get(10, TimeUnit.SECONDS)).isEqualTo(tenantId.toString());
            assertConflict409(tx2.get(10, TimeUnit.SECONDS));
            assertZeroCrossRoleOverlaps();
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- Fixture and concurrency helpers ----

    private static void seedBaseTenantCatalog() {
        tenantId = UUID.randomUUID();
        adminUserId = UUID.randomUUID();
        studentPositionId = UUID.randomUUID();
        coachPositionId = UUID.randomUUID();
        branchId = UUID.randomUUID();
        courseAId = UUID.randomUUID();
        courseBId = UUID.randomUUID();
        scheduleA1Id = UUID.randomUUID();
        scheduleA2Id = UUID.randomUUID();
        scheduleB1Id = UUID.randomUUID();
        planAId = UUID.randomUUID();

        adminJdbc.update(
                "INSERT INTO core.tenant(tenant_id, code, name, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'ACTIVE', now(), now())",
                tenantId, "TKD_IT_" + tenantId.toString().substring(0, 6), "Integration Test Tenant");

        adminJdbc.update(
                "INSERT INTO core.position(position_id, tenant_id, code, name, status, created_at, updated_at) "
                        + "VALUES (?, ?, 'STUDENT', 'Student', 'ACTIVE', now(), now())",
                studentPositionId, tenantId);
        adminJdbc.update(
                "INSERT INTO core.position(position_id, tenant_id, code, name, status, created_at, updated_at) "
                        + "VALUES (?, ?, 'COACH', 'Coach', 'ACTIVE', now(), now())",
                coachPositionId, tenantId);

        adminJdbc.update(
                "INSERT INTO security.users(user_id, tenant_id, username, password_hash, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'noop', 'ACTIVE', now(), now())",
                adminUserId, tenantId, "admin_it_" + adminUserId.toString().substring(0, 8));

        adminJdbc.update(
                "INSERT INTO core.branch(branch_id, tenant_id, code, name, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Main Branch', 'ACTIVE', now(), now())",
                branchId, tenantId, "BR_" + branchId.toString().substring(0, 6));

        adminJdbc.update(
                "INSERT INTO catalog.course(course_id, tenant_id, branch_id, name, level, capacity, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Course A', 'BEGINNER', 30, 'ACTIVE', now(), now())",
                courseAId, tenantId, branchId);
        adminJdbc.update(
                "INSERT INTO catalog.course(course_id, tenant_id, branch_id, name, level, capacity, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Course B', 'BEGINNER', 30, 'ACTIVE', now(), now())",
                courseBId, tenantId, branchId);

        LocalDate schedStart = LocalDate.of(2026, 1, 1);
        LocalDate schedEnd = LocalDate.of(2026, 12, 31);
        insertCourseSchedule(scheduleA1Id, courseAId, "MONDAY", LocalTime.of(18, 0), LocalTime.of(19, 0), schedStart, schedEnd);
        insertCourseSchedule(scheduleA2Id, courseAId, "WEDNESDAY", LocalTime.of(18, 0), LocalTime.of(19, 0), schedStart, schedEnd);
        insertCourseSchedule(scheduleB1Id, courseBId, "FRIDAY", LocalTime.of(18, 0), LocalTime.of(19, 0), schedStart, schedEnd);

        adminJdbc.update(
                "INSERT INTO catalog.training_plan("
                        + "training_plan_id, tenant_id, course_id, required_sessions_per_week, "
                        + "standard_sessions_per_week, duration_months, included_session_count, "
                        + "base_price, final_price, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 1, 2, 2, 16, 100000, 100000, 'ACTIVE', now(), now())",
                planAId, tenantId, courseAId);
    }

    private static void insertCourseSchedule(
            UUID scheduleId, UUID courseId, String weekday, LocalTime start, LocalTime end,
            LocalDate startDate, LocalDate endDate) {
        adminJdbc.update(
                "INSERT INTO catalog.course_schedule("
                        + "course_schedule_id, tenant_id, course_id, weekday, start_time, end_time, "
                        + "start_date, end_date, session_type, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'STANDARD', 'ACTIVE', now(), now())",
                scheduleId, tenantId, courseId, weekday, start, end, Date.valueOf(startDate), Date.valueOf(endDate));
    }

    private UUID createPerson(String positionCode, String codePrefix) {
        UUID personId = UUID.randomUUID();
        UUID posId = "STUDENT".equals(positionCode) ? studentPositionId : coachPositionId;
        String personCode = codePrefix + "_" + personId.toString().substring(0, 6).toUpperCase();
        adminJdbc.update(
                "INSERT INTO core.person(person_id, tenant_id, position_id, person_code, full_name, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'ACTIVE', now(), now())",
                personId, tenantId, posId, personCode, "Test " + personCode);
        return personId;
    }

    private void transitionPersonPosition(UUID personId, UUID newPositionId) {
        adminJdbc.update(
                "UPDATE core.person SET position_id = ?, updated_at = now() WHERE tenant_id = ? AND person_id = ?",
                newPositionId, tenantId, personId);
    }

    private UUID createWalletFixture(UUID personId, BigDecimal balance) {
        UUID walletId = UUID.randomUUID();
        adminJdbc.update(
                "INSERT INTO finance.wallet(wallet_id, tenant_id, person_id, balance, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 'ACTIVE', now(), now())",
                walletId, tenantId, personId, balance);
        return walletId;
    }

    private UUID createPurchaseFixture(UUID studentPersonId, UUID trainingPlanId) {
        UUID walletId = createWalletFixture(studentPersonId, BigDecimal.valueOf(1_000_000));
        UUID debitTxId = UUID.randomUUID();
        UUID purchaseId = UUID.randomUUID();
        adminJdbc.update(
                "INSERT INTO finance.wallet_transaction("
                        + "wallet_transaction_id, tenant_id, wallet_id, type, amount, balance_before, balance_after, "
                        + "external_reference, created_by_user_id, created_at) "
                        + "VALUES (?, ?, ?, 'TRAINING_PLAN_PURCHASE', 100000, 1000000, 900000, ?, ?, now())",
                debitTxId, tenantId, walletId, "seed-tx-" + debitTxId, adminUserId);
        adminJdbc.update(
                "INSERT INTO finance.course_purchase("
                        + "course_purchase_id, tenant_id, student_person_id, training_plan_id, debit_transaction_id) "
                        + "VALUES (?, ?, ?, ?, ?)",
                purchaseId, tenantId, studentPersonId, trainingPlanId, debitTxId);
        return purchaseId;
    }

    private UUID insertStudentEnrollmentWithSchedule(
            UUID studentPersonId, UUID purchaseId, UUID scheduleId,
            LocalDate startDate, LocalDate endDate, String status) {
        UUID enrollmentId = UUID.randomUUID();
        tenantJdbc.update(
                "INSERT INTO training.student_enrollment("
                        + "student_enrollment_id, tenant_id, student_person_id, course_purchase_id, "
                        + "start_date, end_date, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, now(), now())",
                enrollmentId, tenantId, studentPersonId, purchaseId,
                Date.valueOf(startDate), Date.valueOf(endDate), status);
        tenantJdbc.update(
                "INSERT INTO training.student_enrollment_schedule("
                        + "student_enrollment_schedule_id, tenant_id, student_enrollment_id, course_schedule_id, "
                        + "effective_from, effective_to, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', now(), now())",
                UUID.randomUUID(), tenantId, enrollmentId, scheduleId,
                Date.valueOf(startDate), Date.valueOf(endDate));
        return enrollmentId;
    }

    private UUID insertStaffAssignment(
            UUID staffPersonId, UUID scheduleId, LocalDate startDate, LocalDate endDate, String status) {
        UUID assignmentId = UUID.randomUUID();
        tenantJdbc.update(
                "INSERT INTO training.course_staff_assignment("
                        + "course_staff_assignment_id, tenant_id, staff_person_id, course_schedule_id, "
                        + "assignment_type, start_date, end_date, assignment_status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 'ASSISTANT_COACH', ?, ?, ?, now(), now())",
                assignmentId, tenantId, staffPersonId, scheduleId,
                Date.valueOf(startDate), endDate != null ? Date.valueOf(endDate) : null, status);
        return assignmentId;
    }

    private BigDecimal queryWalletBalance(UUID walletId) {
        return adminJdbc.queryForObject(
                "SELECT balance FROM finance.wallet WHERE tenant_id = ? AND wallet_id = ?",
                BigDecimal.class, tenantId, walletId);
    }

    private int countRows(String table, String column, UUID id) {
        Integer count = adminJdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE tenant_id = ? AND " + column + " = ?",
                Integer.class, tenantId, id);
        return count == null ? 0 : count;
    }

    private void assertZeroCrossRoleOverlaps() {
        Integer overlaps = adminJdbc.queryForObject(COUNT_CROSS_ROLE_OVERLAPS_SQL, Integer.class, tenantId);
        assertThat(overlaps).as("Expected zero overlapping STUDENT vs STAFF rows in PostgreSQL").isZero();
    }

    private static void assertConflict409(Throwable failure) {
        assertThat(failure).isInstanceOf(ApiException.class);
        assertThat(((ApiException) failure).getErrorCode())
                .isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT);
    }

    private static void assertExactlyOneSucceededAndOne409(Throwable first, Throwable second) {
        List<Throwable> failures = new ArrayList<>();
        if (first != null) failures.add(first);
        if (second != null) failures.add(second);
        assertThat(failures)
                .as("Exactly one concurrent transaction must commit and the other must fail with 409")
                .hasSize(1);
        assertConflict409(failures.get(0));
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting on coordination latch");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting on latch", e);
        }
    }

    /**
     * Waits deterministically until PostgreSQL reports an ungranted row/transaction lock waiter
     * on the given table (proving the second transaction has actually reached {@code FOR UPDATE}).
     */
    private static void awaitLockWaiterOnRelation(String tableName) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Integer waiting = adminJdbc.queryForObject("""
                    SELECT COUNT(*)
                    FROM pg_locks l
                    JOIN pg_stat_activity a ON a.pid = l.pid
                    WHERE NOT l.granted
                      AND a.wait_event_type = 'Lock'
                      AND a.query ILIKE ?
                    """, Integer.class, "%" + tableName + "%");
            if (waiting != null && waiting > 0) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        throw new IllegalStateException("Timed out waiting for second transaction to block on PostgreSQL lock");
    }

    private static <T> T withTenant(Callable<T> action) throws Exception {
        TenantContext.setTenantId(tenantId);
        try {
            return action.call();
        } finally {
            TenantContext.clear();
        }
    }

    static class DualRoleTestPersonCodePolicy extends PersonCodePolicy {
        private final AtomicBoolean dualRoleAllowed = new AtomicBoolean(false);

        void allowDualRole(boolean allow) {
            dualRoleAllowed.set(allow);
        }

        @Override
        public void requireStudent(Person person) {
            if (!dualRoleAllowed.get()) {
                super.requireStudent(person);
            }
        }

        @Override
        public void requireSystemEmployee(Person person) {
            if (!dualRoleAllowed.get()) {
                super.requireSystemEmployee(person);
            }
        }
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaAuditing
    @EnableJpaRepositories(basePackages = "com.dat.ai_receptionist_web.repository")
    static class TestPostgresConfig {
        static DataSource rawSource;

        @Bean(name = "tenantDataSource")
        DataSource tenantDataSource() {
            return (DataSource) new TenantDataSourceConfig().postProcessAfterInitialization(rawSource, "dataSource");
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource tenantDataSource) {
            LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
            emf.setDataSource(tenantDataSource);
            emf.setPackagesToScan("com.dat.ai_receptionist_web.domain");
            emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            Properties props = new Properties();
            props.put("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect");
            props.put("hibernate.hbm2ddl.auto", "validate");
            props.put("hibernate.jdbc.time_zone", "Asia/Ho_Chi_Minh");
            emf.setJpaProperties(props);
            return emf;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }

        @Bean
        NamedParameterJdbcTemplate namedParameterJdbcTemplate(DataSource tenantDataSource) {
            return new NamedParameterJdbcTemplate(tenantDataSource);
        }

        @Bean
        ParticipationRoleConflictQueryRepository participationRoleConflictQueryRepository(
                NamedParameterJdbcTemplate namedParameterJdbcTemplate) {
            return new JdbcParticipationRoleConflictQueryRepository(namedParameterJdbcTemplate);
        }

        @Bean
        CourseParticipationRoleGuard courseParticipationRoleGuard(
                PersonRepository personRepository,
                ParticipationRoleConflictQueryRepository conflictQueryRepository) {
            return new CourseParticipationRoleGuard(personRepository, conflictQueryRepository);
        }

        @Bean
        DualRoleTestPersonCodePolicy personCodePolicy() {
            return new DualRoleTestPersonCodePolicy();
        }

        @Bean
        CurrentAccessContextResolver currentAccessContextResolver() {
            CurrentAccessContextResolver resolver = mock(CurrentAccessContextResolver.class);
            when(resolver.current()).thenAnswer(inv -> new AccessContext(
                    adminUserId, null, null, null, Set.of("SUPER_ADMIN"), Set.of()));
            return resolver;
        }

        @Bean
        StudentEnrollmentAccessPolicy studentEnrollmentAccessPolicy() {
            StudentEnrollmentAccessPolicy policy = mock(StudentEnrollmentAccessPolicy.class);
            TrainingAccessScope unrestricted = new TrainingAccessScope(true, false, false, false, false);
            when(policy.resolveReadScope(any())).thenReturn(unrestricted);
            when(policy.resolveWriteScope(any())).thenReturn(unrestricted);
            return policy;
        }

        @Bean
        CourseStaffAssignmentAccessPolicy courseStaffAssignmentAccessPolicy() {
            CourseStaffAssignmentAccessPolicy policy = mock(CourseStaffAssignmentAccessPolicy.class);
            TrainingAccessScope unrestricted = new TrainingAccessScope(true, false, false, false, false);
            when(policy.resolveReadScope(any())).thenReturn(unrestricted);
            when(policy.resolveWriteScope(any())).thenReturn(unrestricted);
            return policy;
        }

        @Bean
        StudentEnrollmentService studentEnrollmentService(
                StudentEnrollmentRepository repository,
                PersonRepository personRepository,
                CoursePurchaseRepository coursePurchaseRepository,
                CourseScheduleRepository courseScheduleRepository,
                StudentEnrollmentScheduleRepository studentEnrollmentScheduleRepository,
                DualRoleTestPersonCodePolicy personCodePolicy,
                CurrentAccessContextResolver currentAccessContextResolver,
                StudentEnrollmentAccessPolicy accessPolicy,
                CourseParticipationRoleGuard participationRoleGuard) {
            StudentEnrollmentMapper mapper = mock(StudentEnrollmentMapper.class);
            when(mapper.toResponse(any())).thenAnswer(inv -> {
                var e = (com.dat.ai_receptionist_web.domain.Training.StudentEnrollment) inv.getArgument(0);
                return new StudentEnrollmentDTO.Response(
                        e.getStudentEnrollmentId(), null,
                        e.getCoursePurchase() != null ? e.getCoursePurchase().getCoursePurchaseId() : null,
                        List.of(), e.getStartDate(), e.getEndDate(), e.getStatus(),
                        e.getCreatedAt(), e.getUpdatedAt());
            });
            return new StudentEnrollmentService(
                    repository,
                    mock(PersonFaceImageUrlResolver.class),
                    mapper,
                    personRepository,
                    coursePurchaseRepository,
                    courseScheduleRepository,
                    mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class),
                    studentEnrollmentScheduleRepository,
                    mock(CourseScheduleMapper.class),
                    personCodePolicy,
                    currentAccessContextResolver,
                    accessPolicy,
                    mock(CourseScheduleLearningProgressService.class),
                    participationRoleGuard);
        }

        @Bean
        CourseStaffAssignmentService courseStaffAssignmentService(
                CourseStaffAssignmentRepository repository,
                PersonRepository personRepository,
                CourseScheduleRepository courseScheduleRepository,
                DualRoleTestPersonCodePolicy personCodePolicy,
                CurrentAccessContextResolver currentAccessContextResolver,
                CourseStaffAssignmentAccessPolicy accessPolicy,
                CourseParticipationRoleGuard participationRoleGuard) {
            CourseStaffAssignmentMapper mapper = mock(CourseStaffAssignmentMapper.class);
            when(mapper.toResponse(any())).thenAnswer(inv -> {
                var a = (com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment) inv.getArgument(0);
                return new CourseStaffAssignmentDTO.Response(
                        a.getCourseStaffAssignmentId(), null, null,
                        a.getAssignmentType(), a.getStartDate(), a.getEndDate(),
                        a.getAssignmentStatus(), a.getNote(), a.getCreatedAt(), a.getUpdatedAt());
            });
            return new CourseStaffAssignmentService(
                    repository,
                    mapper,
                    personRepository,
                    courseScheduleRepository,
                    personCodePolicy,
                    currentAccessContextResolver,
                    accessPolicy,
                    mock(CourseScheduleLearningProgressService.class),
                    participationRoleGuard);
        }

        @Bean
        StudentEnrollmentScheduleService studentEnrollmentScheduleService(
                StudentEnrollmentRepository studentEnrollmentRepository,
                StudentEnrollmentScheduleRepository repository,
                CourseScheduleRepository courseScheduleRepository,
                CurrentAccessContextResolver currentAccessContextResolver,
                StudentEnrollmentAccessPolicy accessPolicy,
                CourseParticipationRoleGuard participationRoleGuard) {
            EnrollmentQuotaService quotaService = mock(EnrollmentQuotaService.class);
            when(quotaService.weeklyQuota(any(), any(), any())).thenReturn(5L);
            StudentEnrollmentScheduleMapper mapper = mock(StudentEnrollmentScheduleMapper.class);
            when(mapper.toResponse(any())).thenAnswer(inv -> {
                var l = (com.dat.ai_receptionist_web.domain.Training.StudentEnrollmentSchedule) inv.getArgument(0);
                return new StudentEnrollmentScheduleDTO.Response(
                        l.getStudentEnrollmentScheduleId(),
                        l.getStudentEnrollment().getStudentEnrollmentId(),
                        null,
                        l.getSlotType());
            });
            return new StudentEnrollmentScheduleService(
                    quotaService,
                    studentEnrollmentRepository,
                    repository,
                    courseScheduleRepository,
                    mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class),
                    mapper,
                    currentAccessContextResolver,
                    accessPolicy,
                    participationRoleGuard);
        }

        @Bean
        WalletCommandService walletCommandService(
                WalletRepository walletRepository,
                WalletTransactionRepository transactionRepository,
                CoursePurchaseRepository purchaseRepository,
                TrainingPlanRepository trainingPlanRepository,
                CourseScheduleRepository courseScheduleRepository,
                StudentEnrollmentRepository enrollmentRepository,
                CurrentAccessContextResolver accessContextResolver,
                UserRepository userRepository,
                DualRoleTestPersonCodePolicy personCodePolicy,
                CourseParticipationRoleGuard participationRoleGuard) {
            WalletCommandMapper mapper = mock(WalletCommandMapper.class);
            return new WalletCommandService(
                    walletRepository,
                    transactionRepository,
                    purchaseRepository,
                    trainingPlanRepository,
                    courseScheduleRepository,
                    new TrainingPlanSchedulePolicy(),
                    enrollmentRepository,
                    accessContextResolver,
                    userRepository,
                    personCodePolicy,
                    mapper,
                    participationRoleGuard);
        }
    }
}
