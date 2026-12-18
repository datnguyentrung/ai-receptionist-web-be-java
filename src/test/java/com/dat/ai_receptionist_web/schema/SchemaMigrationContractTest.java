package com.dat.ai_receptionist_web.schema;

import org.junit.jupiter.api.Test;

import java.nio.file.*;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaMigrationContractTest {
    @Test
    void v17MovesLevelToCourseAndPreservesSessionSnapshot() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V17__move_schedule_level_to_course.sql"));

        assertThat(sql)
                .contains("ALTER TABLE catalog.course ADD COLUMN level VARCHAR(20)")
                .contains("COUNT(DISTINCT schedule.level) <> 1")
                .contains("RAISE EXCEPTION")
                .contains("ALTER COLUMN level SET NOT NULL")
                .contains("ck_course_level")
                .contains("DROP CONSTRAINT IF EXISTS ck_schedule_level")
                .contains("ALTER TABLE catalog.class_schedule DROP COLUMN level")
                .doesNotContain("ALTER TABLE training.class_session DROP COLUMN schedule_level")
                .doesNotContain("ALTER TABLE skill.fitness DROP COLUMN schedule_level");
    }

    @Test
    void finalBootstrapContainsExactFinancialEnumsAndNoTuitionLegacy() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V1__create_final_domain_schema.sql"));

        assertThat(sql).contains("CREATE TABLE finance.wallet (")
                .contains("UNIQUE REFERENCES core.person(person_id)")
                .contains("'TOP_UP', 'COURSE_PURCHASE', 'SUPPLY_PURCHASE', 'REFUND', 'MANUAL_ADJUSTMENT'")
                .contains("ck_wallet_tx_status CHECK (status IN ('PENDING', 'PROCESSING', 'APPROVED', 'REJECTED'))")
                .contains("ck_wallet_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED'))")
                .contains("'PENDING_START', 'ACTIVE', 'COMPLETED', 'EXPIRED', 'CANCELLED'")
                .contains("'SYSTEM', 'ATTENDANCE', 'TUITION', 'CLASS_SCHEDULE', 'COACH_TIMESHEET'")
                .doesNotContain("DEDUCT")
                .doesNotContain("tuition_payment")
                .doesNotContain("tuition_payment_detail")
                .doesNotContain("active_context_type");
    }

    @Test
    void v5NormalizesPersonCodesAndAttendanceFk() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V5__normalize_person_codes_and_attendance_fk.sql"));

        assertThat(sql)
                .contains("VQT_SUPER_ADMIN")
                .contains("VQT_SYSTEM_ADMIN")
                .contains("ALTER TABLE core.person ALTER COLUMN person_code SET NOT NULL")
                .contains("ck_person_code_prefix CHECK (")
                .contains("person_code LIKE 'VQ\\_%' OR person_code LIKE 'VQT\\_%'")
                .contains("VALIDATE CONSTRAINT fk_student_attendance_coach_assignment")
                .contains("ADD COLUMN IF NOT EXISTS name VARCHAR(255)");
    }

    @Test
    void v6KeepsScheduleStateOnCourseWithoutAuditTables() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V6__add_course_pending_schedule.sql"));

        assertThat(sql)
                .contains("next_schedule_id")
                .contains("next_schedule_effective_from")
                .contains("ck_course_next_schedule_pair")
                .contains("uk_class_session_course_date_active")
                .contains("idx_class_session_lifecycle")
                .contains("idx_enrollment_status_period")
                .doesNotContain("course_schedule_change")
                .doesNotContain("course_schedule_impact");
    }

    @Test
    void v7AddsPolicyAuthorizationFactsAndCourseStaffAssignment() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V7__hybrid_policy_authorization_facts.sql"));

        assertThat(sql)
                .contains("WHERE code = 'COACH_ASSIGNMENT_READ'")
                .contains("code = 'COURSE_STAFF_ASSIGNMENT_READ'")
                .contains("WHERE code = 'COACH_ASSIGNMENT_CREATE'")
                .contains("code = 'COURSE_STAFF_ASSIGNMENT_CREATE'")
                .contains("RENAME TO course_staff_assignment")
                .contains("RENAME COLUMN coach_assignment_id TO course_staff_assignment_id")
                .contains("RENAME COLUMN coach_person_id TO staff_person_id")
                .contains("assignment_type")
                .contains("ck_course_staff_assignment_period")
                .contains("ck_student_enrollment_period")
                .contains("attendance_reopened_until")
                .contains("idx_course_staff_assignment_person_course_period")
                .contains("idx_user_person_user_relationship_person_active");
    }

    @Test
    void v9AddsPositionAndGeneralSessionAttendance() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V9__position_and_session_attendance.sql"));

        assertThat(sql)
                .contains("CREATE TABLE core.position")
                .contains("COACH_JUNIOR", "ASSISTANT_1", "MANAGER_1")
                .contains("ADD COLUMN position_id UUID REFERENCES core.position(position_id)")
                .contains("uk_course_staff_assignment_course_staff_type")
                .contains("RENAME TO session_attendance")
                .contains("RENAME COLUMN student_attendance_id TO session_attendance_id")
                .contains("ALTER COLUMN student_enrollment_id DROP NOT NULL")
                .contains("ck_session_attendance_exactly_one_participant")
                .contains("uk_session_attendance_session_staff_assignment")
                .contains("idx_session_attendance_course_staff_assignment")
                .contains("STUDENT_ATTENDANCE", "SESSION_ATTENDANCE");
    }

    @Test
    void v18NormalizesVqtCodesAndDefaultsInvalidLegacyStaffToAssistantOne() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V18__normalize_person_codes_to_vq_and_validate_staff_positions.sql"));

        assertThat(sql)
                .contains("Cannot normalize VQT_ person codes")
                .contains("training.course_staff_assignment")
                .contains("Active ASSISTANT_1 position is required")
                .contains("SET position_id = assistant.position_id")
                .contains("COACH_JUNIOR", "ASSISTANT_3", "MANAGER_1")
                .contains("SET person_code = 'VQ_' || substring(person_code FROM 5)")
                .contains("DROP CONSTRAINT IF EXISTS ck_person_code_prefix")
                .contains("CHECK (person_code LIKE 'VQ\\_%')");
    }

    @Test
    void v26RetiresCoursePriceOnlyAfterEveryPurchaseHasItsTrainingPlan() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V26__retire_legacy_course_price.sql"));

        assertThat(sql)
                .contains("training_plan_id IS NULL OR home_course_id IS NULL")
                .contains("RAISE EXCEPTION")
                .contains("SET type = 'TRAINING_PLAN_PURCHASE'")
                .contains("ALTER COLUMN training_plan_id SET NOT NULL")
                .contains("ALTER COLUMN home_course_id SET NOT NULL")
                .contains("DROP COLUMN course_price_id")
                .contains("DROP COLUMN legacy_course_price_id")
                .contains("DROP TABLE catalog.course_price");
    }

    @Test
    void v79RemovesTenantScopingFromGameSchema() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V79__remove_tenant_from_game_schema.sql"));

        assertThat(sql)
                .contains("DROP POLICY IF EXISTS tenant_isolation_policy ON game.%I")
                .contains("DISABLE ROW LEVEL SECURITY")
                .contains("ALTER TABLE game.game_player DROP COLUMN IF EXISTS tenant_id")
                .contains("ALTER TABLE game.game_mission_day DROP COLUMN IF EXISTS tenant_id")
                .contains("ALTER TABLE game.game_content_catalog DROP COLUMN IF EXISTS tenant_id")
                .contains("UNIQUE (student_id, business_date, mission_group)")
                .contains("ON game.game_content_catalog (code, content_version)");
    }
}
