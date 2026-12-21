package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Filter;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingAnalyticsRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
/** Opt in using an EMPTY, disposable loopback PostgreSQL database. Never uses application datasource properties. */
@EnabledIfEnvironmentVariable(named="MARKETING_TEST_DATABASE_URL",matches=".+")
class MarketingPostgresIntegrationTest {
    private static JdbcTemplate jdbc;
    private static MarketingAnalyticsRepository analytics;
    private static UUID legacyLead;
    private UUID tenant,otherTenant,user,otherUser;
    @BeforeAll static void migrate()
    throws Exception {
        String url=System.getenv("MARKETING_TEST_DATABASE_URL");
        if(!url.matches("jdbc:postgresql://(127[.]0[.]0[.]1|localhost):[0-9]+/taeklink_marketing_test_[a-z0-9_]+")) throw new IllegalStateException("Only a dedicated loopback taeklink_marketing_test_* database is allowed");
        var source=new DriverManagerDataSource(url,System.getenv("MARKETING_TEST_DATABASE_USER"),System.getenv("MARKETING_TEST_DATABASE_PASSWORD")) {
            @Override
            public java.sql.Connection getConnection()throws java.sql.SQLException {
                var c=super.getConnection();
                try(var statement=c.prepareStatement("SELECT set_config('app.tenant_id',?,false)")) {
                    var id=com.dat.ai_receptionist_web.context.TenantContext.getTenantIdOrNull();
                    statement.setString(1,id==null?"":id.toString());
                    statement.execute();
                }
                return c;
            }
        };
        jdbc=new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema NOT IN ('pg_catalog','information_schema')",
        Integer.class)).as("database must be empty").isZero();
        jdbc.execute("""
            CREATE SCHEMA core; CREATE SCHEMA security; CREATE SCHEMA crm;
            CREATE SCHEMA finance; CREATE SCHEMA training;
            CREATE TABLE core.tenant(tenant_id uuid PRIMARY KEY);
            CREATE TABLE security.users(user_id uuid PRIMARY KEY);
            CREATE TABLE security.permission(permission_id integer PRIMARY KEY,code varchar(100));
            CREATE TABLE security.role_permission(tenant_id uuid,role_id varchar(50),permission_id integer);
            CREATE TABLE security.user_role(tenant_id uuid,user_id uuid,role_id varchar(50));
            CREATE TABLE core.tenant_membership(tenant_id uuid REFERENCES core.tenant,user_id uuid REFERENCES security.users,status varchar(30),UNIQUE(tenant_id,user_id));
            CREATE TABLE core.person(person_id uuid PRIMARY KEY,tenant_id uuid,start_date date,full_name text);
            CREATE TABLE core.user_person(user_person_id uuid PRIMARY KEY,tenant_id uuid,user_id uuid,person_id uuid,active boolean);
            CREATE TABLE crm.lead(lead_id uuid PRIMARY KEY,tenant_id uuid REFERENCES core.tenant,created_at timestamp NOT NULL,converted_person_id uuid,assigned_user_id uuid,last_contacted_at timestamp,next_follow_up_at timestamp,status varchar(30),birth_date date,UNIQUE(tenant_id,lead_id));
            CREATE TABLE crm.trial_registration(tenant_id uuid,lead_id uuid,status varchar(30),checked_in_at timestamp,class_session_id uuid);
            CREATE TABLE finance.wallet_transaction(wallet_transaction_id uuid PRIMARY KEY,tenant_id uuid,type varchar(40),status varchar(30),direction varchar(20),amount numeric,created_at timestamp,external_reference varchar(255));
            CREATE TABLE finance.course_purchase(course_purchase_id uuid PRIMARY KEY,tenant_id uuid,student_person_id uuid,debit_transaction_id uuid);
            CREATE TABLE training.student_enrollment(student_enrollment_id uuid PRIMARY KEY,tenant_id uuid,course_purchase_id uuid,status varchar(30));
            CREATE TABLE training.student_lifecycle_event(tenant_id uuid,student_person_id uuid,event_type varchar(30),event_status varchar(30),event_date date);
            CREATE FUNCTION security.current_tenant_id() RETURNS uuid LANGUAGE sql STABLE AS $$ SELECT NULLIF(current_setting('app.tenant_id',true),'')::uuid $$;
            """);
        UUID legacyTenant=UUID.randomUUID();
        legacyLead=UUID.randomUUID();
        jdbc.update("INSERT INTO core.tenant VALUES(?)",legacyTenant);
        jdbc.update("INSERT INTO crm.lead(lead_id,tenant_id,created_at,status) VALUES(?,?,CURRENT_TIMESTAMP,'NEW')",legacyLead,
        legacyTenant);
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration/V46__create_marketing_management.sql")));
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration/V62__marketing_shared_accounts.sql")));
        try(var connection=source.getConnection()) {
            var context=org.mockito.Mockito.mock(org.flywaydb.core.api.migration.Context.class);
            org.mockito.Mockito.when(context.getConnection()).thenReturn(connection);
            new com.dat.ai_receptionist_web.migration.V63__migrate_marketing_tokens(new org.springframework.mock.env.MockEnvironment()).migrate(context);
        }
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration/V64__finalize_marketing_shared_accounts.sql")));
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration/V65__marketing_account_team_tenant_default.sql")));
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration/V68__lead_intake_channel.sql")));
        // This fixture retains the V46 user constraints for its migration assertions.
        // The production schema also has person_id from V47 and retains user_id through V66.
        jdbc.execute("ALTER TABLE marketing.marketing_team_member ADD COLUMN person_id uuid REFERENCES core.person(person_id)");
        analytics=new MarketingAnalyticsRepository(new NamedParameterJdbcTemplate(source));
    }
    @BeforeEach void setup()
    {
        tenant=UUID.randomUUID();
        com.dat.ai_receptionist_web.context.TenantContext.setTenantId(tenant);
        otherTenant=UUID.randomUUID();
        user=UUID.randomUUID();
        otherUser=UUID.randomUUID();
        jdbc.update("INSERT INTO core.tenant VALUES(?),(?)",tenant,otherTenant);
        jdbc.update("INSERT INTO security.users VALUES(?),(?)",user,otherUser);
        jdbc.update("INSERT INTO core.tenant_membership VALUES(?,?,'ACTIVE'),(?,?,'ACTIVE')",tenant,user,otherTenant,otherUser);
    }
    @AfterEach void clearTenant()
    {
        com.dat.ai_receptionist_web.context.TenantContext.clear();
    }
    private UUID team() {
        UUID team=UUID.randomUUID();
        jdbc.update("INSERT INTO marketing.marketing_team(tenant_id,marketing_team_id,name,status,created_at,updated_at,version) VALUES(?,?,'Team','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)",
        tenant,team);
        return team;
    }
    private void member(UUID team,UUID person,String role) {
        jdbc.update("INSERT INTO marketing.marketing_team_member(tenant_id,marketing_team_member_id,marketing_team_id,user_id,role,joined_at,created_at,updated_at,version) VALUES(?,?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)",
        tenant,UUID.randomUUID(),team,person,role);
    }
    @Test void migrationPreservesLegacyLeadAndCreatesNineProtectedTables()
    {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema='marketing'",Integer.class)).isEqualTo(9);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.lead WHERE lead_id=?",Integer.class,legacyLead)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_policies WHERE schemaname='marketing'",Integer.class)).isEqualTo(9);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE schemaname='marketing' AND indexdef LIKE '%WHERE%'",
        Integer.class)).isGreaterThanOrEqualTo(7);
    }
    @Test void duplicateActiveMembershipAndCrossTenantUserAreRejected()
    {
        UUID team=team();
        member(team,user,"LEADER");
        assertThatThrownBy(()->member(team,user,"MEMBER")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(()->member(team,otherUser,"MEMBER")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void twoLeadersAreRejectedButLeavingRetainsHistory()
    {
        UUID team=team();
        UUID next=UUID.randomUUID();
        jdbc.update("INSERT INTO security.users VALUES(?)",next);
        jdbc.update("INSERT INTO core.tenant_membership VALUES(?,?,'ACTIVE')",tenant,next);
        member(team,user,"LEADER");
        assertThatThrownBy(()->member(team,next,"LEADER")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update("UPDATE marketing.marketing_team_member SET left_at=joined_at+interval '1 second' WHERE tenant_id=? AND marketing_team_id=?",
        tenant,team);
        member(team,next,"LEADER");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM marketing.marketing_team_member WHERE tenant_id=? AND marketing_team_id=?",
        Integer.class,tenant,team)).isEqualTo(2);
    }
    @Test void analyticsDeduplicatesTrialsAndExcludesTopupRenewalAndRefund()
    {
        UUID person=UUID.randomUUID(),lead=UUID.randomUUID(),purchase=UUID.randomUUID(),tx=UUID.randomUUID();
        jdbc.update("INSERT INTO core.person VALUES(?,?,'2026-11-01')",person,tenant);
        jdbc.update("INSERT INTO crm.lead(lead_id,tenant_id,created_at,status,converted_person_id,referred_by_user_id) VALUES(?,?,'2026-11-01','CONVERTED',?,?)",
        lead,tenant,person,user);
        jdbc.update("INSERT INTO crm.trial_registration(tenant_id,lead_id,status,checked_in_at) VALUES(?,?,'ATTENDED','2026-11-02'),(?,?,'ATTENDED','2026-11-03')",
        tenant,lead,tenant,lead);
        jdbc.update("INSERT INTO finance.wallet_transaction VALUES(?,?,'TRAINING_PLAN_PURCHASE','APPROVED','DEBIT',100,'2026-11-05',null)",
        tx,tenant);
        jdbc.update("INSERT INTO finance.course_purchase VALUES(?,?,?,?)",purchase,tenant,person,tx);
        jdbc.update("INSERT INTO training.student_enrollment VALUES(?,?,?,'ACTIVE')",UUID.randomUUID(),tenant,purchase);
        jdbc.update("INSERT INTO finance.wallet_transaction VALUES(?,?,'TOP_UP','APPROVED','CREDIT',100,'2026-11-06',null)",
        UUID.randomUUID(),tenant);
        var f=new Filter(LocalDate.of(2026,11,1),LocalDate.of(2026,12,1),null,null,null,null,null,null,false,null,null);
        var params=analytics.params(tenant,f.fromDate(),f.toDate(),f);
        var result=analytics.recruitment(params);
        assertThat(result.leadCount()).isEqualTo(1);
        assertThat(result.trialAttendedCount()).isEqualTo(1);
        assertThat(result.twoTrialsCount()).isEqualTo(1);
        assertThat(result.paidEnrollmentCount()).isEqualTo(1);
        assertThat(analytics.recruitmentBuckets(params,"day")).hasSize(1);
        assertThat(analytics.performance(params,false,"PAID_ENROLLMENT","PAID_ENROLLMENT","MONTHLY",org.springframework.data.domain.PageRequest.of(0,
        10)).getContent()).hasSize(1);
        var staffFilter = new Filter(f.fromDate(), f.toDate(), null, user, null, null, null, null, false, null, null);
        var staffParams = analytics.params(tenant, f.fromDate(), f.toDate(), staffFilter);
        assertThat(analytics.staffRecruitment(staffParams)).satisfies(staff -> {
            assertThat(staff.trialAttendedCount()).isEqualTo(result.trialAttendedCount());
            assertThat(staff.paidEnrollmentCount()).isEqualTo(result.paidEnrollmentCount());
            assertThat(staff.conversionPercentage()).isEqualTo(100.0);
        });
        assertThat(analytics.staffMonths(staffParams)).singleElement().satisfies(month -> {
            assertThat(month.month()).isEqualTo(YearMonth.of(2026, 11));
            assertThat(month.paidEnrollmentCount()).isEqualTo(1);
        });
        jdbc.update("INSERT INTO finance.wallet_transaction VALUES(?,?,'REFUND','APPROVED','CREDIT',100,'2026-11-07',?)",
        UUID.randomUUID(),tenant,tx.toString());
        assertThat(analytics.recruitment(params).paidEnrollmentCount()).isZero();
        assertThat(analytics.staffRecruitment(staffParams).paidEnrollmentCount()).isZero();
        assertThat(analytics.staffMonths(staffParams).getFirst().paidEnrollmentCount()).isZero();
    }

    @Test void staffProfileUsesOnlyVisibleMembershipsAndFallsBackToTheLinkedPerson() {
        UUID team = team(), person = UUID.randomUUID(), viewer = UUID.randomUUID();
        jdbc.update("INSERT INTO core.person VALUES(?,?,null,'Nhân sự A')", person, tenant);
        jdbc.update("INSERT INTO core.user_person VALUES(?,?,?,?,true)", UUID.randomUUID(), tenant, user, person);
        jdbc.update("INSERT INTO security.users VALUES(?)", viewer);
        jdbc.update("INSERT INTO core.tenant_membership VALUES(?,?,'ACTIVE')", tenant, viewer);
        member(team, user, "MEMBER");
        jdbc.update("UPDATE marketing.marketing_team_member SET person_id=? WHERE tenant_id=? AND user_id=?", person, tenant, user);

        assertThat(analytics.staffProfile(tenant, user, viewer, false, true, false).teamNames()).isEmpty();
        assertThat(analytics.staffProfile(tenant, user, viewer, false, true, false).fullName()).isNull();
        member(team, viewer, "MEMBER");
        var roster = analytics.staffProfile(tenant, user, viewer, false, true, false);
        assertThat(roster.teamNames()).containsExactly("Team");
        assertThat(roster.fullName()).isEqualTo("Nhân sự A");
        var performanceOnly = analytics.staffProfile(tenant, user, user, false, false, true);
        assertThat(performanceOnly.teamNames()).isEmpty();
        assertThat(performanceOnly.fullName()).isEqualTo("Nhân sự A");

        var f = new Filter(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1), null, user, null, null,
                null, null, false, null, null);
        var params = analytics.params(tenant, f.fromDate(), f.toDate(), f);
        assertThat(analytics.staffContent(params)).satisfies(content -> {
            assertThat(content.contentPrimary()).isZero();
            assertThat(content.contentParticipated()).isZero();
            assertThat(content.primaryViews()).isNull();
        });
        assertThat(analytics.staffReferral(params).newVisitors()).isEqualTo(analytics.referral(params).newVisitors());
        jdbc.update("UPDATE marketing.marketing_team_member SET left_at=joined_at+interval '1 second' WHERE tenant_id=? AND user_id=?",
                tenant, user);
        assertThat(analytics.staffContent(params)).isNull();
    }
    @Test void sharedAccountLinksRejectCrossTenantAndDuplicates() {
        UUID team=team(),account=UUID.randomUUID();
        jdbc.update("INSERT INTO marketing.marketing_social_account(tenant_id,marketing_social_account_id,platform,external_account_id,display_name,active,created_at,updated_at,version) VALUES(?,?,'INSTAGRAM','123','Account',true,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0)",tenant,account);
        jdbc.update("INSERT INTO marketing.marketing_social_account_team VALUES(?,?,?)",tenant,account,team);
        assertThatThrownBy(()->jdbc.update("INSERT INTO marketing.marketing_social_account_team VALUES(?,?,?)",tenant,account,team)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("INSERT INTO marketing.marketing_social_account_team VALUES(?,?,?)",otherTenant,account,team)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM marketing.marketing_social_account_team WHERE tenant_id=? AND marketing_social_account_id=?",Integer.class,tenant,account)).isEqualTo(1);
    }

    @Test void intakeMigrationRetainsUnknownAndRejectsReclassification() {
        assertThat(jdbc.queryForObject("SELECT intake_channel FROM crm.lead WHERE lead_id=?",String.class,legacyLead)).isNull();
        assertThat(jdbc.queryForObject("SELECT tbot_conversation_id FROM crm.lead WHERE lead_id=?",UUID.class,legacyLead)).isNull();
        assertThatThrownBy(()->jdbc.update("UPDATE crm.lead SET intake_channel='STAFF_APP' WHERE lead_id=?",legacyLead))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test void groupsIntakeAndAssistanceWithoutCountingConvertedStudentTwice() {
        UUID person=UUID.randomUUID(),tbot=UUID.randomUUID(),staff=UUID.randomUUID(),unknown=UUID.randomUUID();
        UUID purchase=UUID.randomUUID(),tx=UUID.randomUUID();
        jdbc.update("INSERT INTO core.person VALUES(?,?,'2026-11-01')",person,tenant);
        jdbc.update("INSERT INTO crm.lead(lead_id,tenant_id,created_at,status,converted_person_id,intake_channel) VALUES(?,?,'2026-11-01','CONVERTED',?,'TBOT'),(?,?,'2026-11-02','CONVERTED',?,'STAFF_APP'),(?,?,'2026-11-03','NEW',null,null)",tbot,tenant,person,staff,tenant,person,unknown,tenant);
        jdbc.update("INSERT INTO finance.wallet_transaction VALUES(?,?,'TRAINING_PLAN_PURCHASE','APPROVED','DEBIT',100,'2026-11-05',null)",tx,tenant);
        jdbc.update("INSERT INTO finance.course_purchase VALUES(?,?,?,?)",purchase,tenant,person,tx);
        jdbc.update("INSERT INTO training.student_enrollment VALUES(?,?,?,'ACTIVE')",UUID.randomUUID(),tenant,purchase);
        var f=new Filter(LocalDate.of(2026,11,1),LocalDate.of(2026,12,1),null,null,null,null,null,null,false,null,null);
        var params=analytics.params(tenant,f.fromDate(),f.toDate(),f);
        var groups=analytics.recruitmentBuckets(params,"intake");
        assertThat(groups).extracting(b->b.key()).containsExactlyInAnyOrder("TBOT","STAFF_APP","UNKNOWN");
        assertThat(groups.stream().mapToLong(b->b.recruitment().registeredCount()).sum()).isEqualTo(1);
        assertThat(groups.stream().mapToLong(b->b.recruitment().paidEnrollmentCount()).sum()).isEqualTo(1);
        assertThat(analytics.recruitmentBuckets(params,"assistance")).hasSize(2);
        var assisted=new Filter(f.fromDate(),f.toDate(),null,null,null,null,null,null,false,null,true);
        assertThat(analytics.recruitment(analytics.params(tenant,f.fromDate(),f.toDate(),assisted)).leadCount()).isEqualTo(1);
    }

    private void event(UUID eventTenant, UUID lead, UUID visit, UUID visitor, String type) {
        jdbc.update("INSERT INTO marketing.marketing_referral_event(tenant_id,marketing_referral_event_id,visitor_id,visit_id,event_type,lead_id,event_key,occurred_at) VALUES(?,?,?,?,?,?,?,'2026-11-01')",
            eventTenant,UUID.randomUUID(),visitor,visit,type,lead,UUID.randomUUID().toString());
    }

    @Test void assistanceRequiresSameTenantVisitorAndLinkedJourneyWithoutMultiplication() {
        UUID lead=UUID.randomUUID(),visit=UUID.randomUUID(),visitor=UUID.randomUUID();
        jdbc.update("INSERT INTO crm.lead(lead_id,tenant_id,created_at,status,intake_channel) VALUES(?,?,'2026-11-01','NEW','STAFF_APP')",lead,tenant);
        event(tenant,lead,visit,visitor,"LEAD_CREATED");
        event(tenant,null,visit,UUID.randomUUID(),"CHAT_STARTED");
        event(otherTenant,null,visit,visitor,"CHAT_STARTED");
        var f=new Filter(LocalDate.of(2026,11,1),LocalDate.of(2026,12,1),null,null,null,null,null,null,false,null,true);
        var params=analytics.params(tenant,f.fromDate(),f.toDate(),f);
        assertThat(analytics.recruitment(params).leadCount()).isZero();
        event(tenant,null,visit,visitor,"CHAT_STARTED");
        event(tenant,null,visit,visitor,"CHAT_STARTED");
        assertThat(analytics.recruitment(params).leadCount()).isEqualTo(1);
        assertThat(analytics.recruitmentBuckets(params,"assistance")).singleElement()
            .satisfies(b->{assertThat(b.key()).isEqualTo("TBOT_ASSISTED");assertThat(b.recruitment().leadCount()).isEqualTo(1);});
        var unassisted=new Filter(f.fromDate(),f.toDate(),null,null,null,null,null,null,false,null,false);
        assertThat(analytics.recruitment(analytics.params(tenant,f.fromDate(),f.toDate(),unassisted)).leadCount()).isZero();
    }
}
