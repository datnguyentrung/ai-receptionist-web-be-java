package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Independent aggregates prevent trial/contributor/snapshot join multiplication.
 */
@Repository
@RequiredArgsConstructor
public class MarketingAnalyticsRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public MapSqlParameterSource params(
            UUID tenant,
            LocalDate from,
            LocalDate to,
            Filter f) {
        return new MapSqlParameterSource("tenant", tenant).addValue("from", from.atStartOfDay()).addValue("to", to.atStartOfDay()).addValue("anchor", LocalDate.now().isBefore(from) ? from : LocalDate.now().isBefore(to) ? LocalDate.now() : to.minusDays(1)).addValue("team", f.teamId()).addValue("user", f.userId()).addValue("platform", f.platform() == null ? null : f.platform().name()).addValue("source", f.acquisitionSource() == null ? null : f.acquisitionSource().name()).addValue("intake",f.intakeChannel()==null?null:f.intakeChannel().name()).addValue("assisted",f.tbotAssisted());
    }

    private String participant(
            String user,
            String tenant) {
        return "(EXISTS(SELECT 1 FROM security.user_role ur JOIN security.role_permission rp ON rp.tenant_id=ur.tenant_id AND rp.role_id=ur.role_id JOIN security.permission permission ON permission.permission_id=rp.permission_id WHERE ur.tenant_id=" + tenant + " AND ur.user_id=" + user + " AND permission.code IN ('MARKETING_CONTENT_CREATE','MARKETING_REFERRAL_READ')) OR EXISTS(SELECT 1 FROM marketing.marketing_team_member participant WHERE participant.tenant_id=" + tenant + " AND participant.user_id=" + user + " AND participant.left_at IS NULL) OR EXISTS(SELECT 1 FROM marketing.marketing_content owned WHERE owned.tenant_id=" + tenant + " AND owned.primary_user_id=" + user + ") OR EXISTS(SELECT 1 FROM marketing.marketing_content_contributor cc WHERE cc.tenant_id=" + tenant + " AND cc.user_id=" + user + ") OR EXISTS(SELECT 1 FROM crm.lead referred WHERE referred.tenant_id=" + tenant + " AND referred.referred_by_user_id=" + user + ") OR EXISTS(SELECT 1 FROM marketing.marketing_target assigned WHERE assigned.tenant_id=" + tenant + " AND assigned.user_id=" + user + "))";
    }

    public boolean participant(
            UUID tenant,
            UUID user) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT " + participant(":user", ":tenant"), new MapSqlParameterSource("tenant", tenant).addValue("user", user), Boolean.class));
    }

    private String leadWhere(MapSqlParameterSource p) {
        String s = " l.tenant_id=:tenant AND l.created_at>=:from AND l.created_at<:to ";
        if (p.getValue("user") != null) s += " AND l.referred_by_user_id=:user";
        if (p.getValue("source") != null) s += " AND l.acquisition_source=:source";
        if (p.getValue("intake") != null) s += " AND l.intake_channel=:intake";
        if (p.getValue("assisted") != null) s += " AND (" + TBOT_ASSISTED + ")=:assisted";
        if (p.getValue("team") != null)
            s += " AND (EXISTS (SELECT 1 FROM marketing.marketing_referral_event re WHERE re.tenant_id=l.tenant_id AND re.lead_id=l.lead_id AND re.marketing_team_id=:team) OR (NOT EXISTS(SELECT 1 FROM marketing.marketing_referral_event re WHERE re.tenant_id=l.tenant_id AND re.lead_id=l.lead_id) AND EXISTS (SELECT 1 FROM marketing.marketing_content mc WHERE mc.tenant_id=l.tenant_id AND mc.marketing_content_id=l.marketing_content_id AND mc.marketing_team_id=:team)))";
        if (p.getValue("platform") != null)
            s += " AND EXISTS(SELECT 1 FROM marketing.marketing_content mc WHERE mc.tenant_id=l.tenant_id AND mc.marketing_content_id=l.marketing_content_id AND mc.platform=:platform)";
        return s;
    }

    // Existing trusted journey events are evidence of assistance, never a conversation UUID guess.
    private static final String TBOT_ASSISTED = """
        (coalesce(l.intake_channel,'')='TBOT' OR EXISTS(
            SELECT 1 FROM marketing.marketing_referral_event le
            WHERE le.tenant_id=l.tenant_id AND le.lead_id=l.lead_id AND le.event_type='LEAD_CREATED'
            AND EXISTS(SELECT 1 FROM marketing.marketing_referral_event ch
                WHERE ch.tenant_id=le.tenant_id AND ch.visit_id=le.visit_id AND ch.visitor_id=le.visitor_id
                AND ch.event_type='CHAT_STARTED')))
        """;
    private static final String CANONICAL_CONVERSION = " l.lead_id=(SELECT original.lead_id FROM crm.lead original WHERE original.tenant_id=l.tenant_id AND original.converted_person_id=l.converted_person_id ORDER BY original.created_at,original.lead_id LIMIT 1) ";

    // First lifetime training-plan purchase, excluding cancellation/refund/reactivation. TOP_UP never qualifies.
    private static final String PAID = """
            EXISTS (SELECT 1 FROM finance.course_purchase cp
            JOIN finance.wallet_transaction wt ON wt.tenant_id=cp.tenant_id AND wt.wallet_transaction_id=cp.debit_transaction_id
            JOIN training.student_enrollment en ON en.tenant_id=cp.tenant_id AND en.course_purchase_id=cp.course_purchase_id
            JOIN core.person pe ON pe.tenant_id=cp.tenant_id AND pe.person_id=cp.student_person_id
            WHERE cp.tenant_id=l.tenant_id AND cp.student_person_id=l.converted_person_id
            AND wt.type='TRAINING_PLAN_PURCHASE' AND wt.status='APPROVED' AND wt.direction='DEBIT' AND wt.amount>0
            AND en.status<>'CANCELLED' AND pe.start_date>=CAST(l.created_at AS date)
            AND l.lead_id=(SELECT attributed.lead_id FROM crm.lead attributed WHERE attributed.tenant_id=l.tenant_id AND attributed.converted_person_id=l.converted_person_id ORDER BY attributed.created_at,attributed.lead_id LIMIT 1)
            AND wt.created_at>=l.created_at AND wt.created_at<:to
            AND NOT EXISTS(SELECT 1 FROM finance.course_purchase oldcp
            JOIN finance.wallet_transaction oldwt ON oldwt.tenant_id=oldcp.tenant_id AND oldwt.wallet_transaction_id=oldcp.debit_transaction_id
            WHERE oldcp.tenant_id=cp.tenant_id AND oldcp.student_person_id=cp.student_person_id
            AND (oldwt.created_at,oldwt.wallet_transaction_id)<(wt.created_at,wt.wallet_transaction_id))
            AND NOT EXISTS(SELECT 1 FROM finance.wallet_transaction refund WHERE refund.tenant_id=wt.tenant_id AND refund.type='REFUND'
            AND refund.status='APPROVED' AND refund.external_reference=CAST(wt.wallet_transaction_id AS text))
            AND NOT EXISTS(SELECT 1 FROM training.student_lifecycle_event life WHERE life.tenant_id=cp.tenant_id
            AND life.student_person_id=cp.student_person_id AND life.event_status='VALID'
            AND life.event_type IN ('LEAVE','REACTIVATED') AND life.event_date<=CAST(wt.created_at AS date)))
            """;

    private static final String ATTENDED = """
            count(*) FILTER(WHERE EXISTS(SELECT 1 FROM crm.trial_registration tr
                WHERE tr.tenant_id=l.tenant_id AND tr.lead_id=l.lead_id
                AND tr.status='ATTENDED' AND tr.checked_in_at IS NOT NULL))
            """;
    private static final String PAID_COUNT = "count(DISTINCT l.converted_person_id) FILTER(WHERE " + PAID + ")";
    private static final String OVERDUE = """
            count(*) FILTER(WHERE l.next_follow_up_at<CURRENT_TIMESTAMP AND l.status NOT IN ('CONVERTED','LOST'))
            """;

    private String recruitmentSelect() {
        return """
                SELECT count(*) AS leads,
                count(*) FILTER(WHERE l.last_contacted_at IS NOT NULL) AS contacted,
                count(*) FILTER(WHERE EXISTS(SELECT 1 FROM crm.trial_registration tr WHERE tr.tenant_id=l.tenant_id AND tr.lead_id=l.lead_id AND tr.status<>'CANCELLED')) AS booked,
                """ + ATTENDED + """
                AS attended,
                count(*) FILTER(WHERE (SELECT count(DISTINCT coalesce(CAST(tr.class_session_id AS text),CAST(CAST(tr.checked_in_at AS date) AS text))) FROM crm.trial_registration tr WHERE tr.tenant_id=l.tenant_id AND tr.lead_id=l.lead_id AND tr.status='ATTENDED' AND tr.checked_in_at IS NOT NULL)>=2) AS two_trials,
                count(DISTINCT l.converted_person_id) FILTER(WHERE EXISTS(SELECT 1 FROM training.student_enrollment registration JOIN finance.course_purchase registered_purchase ON registered_purchase.tenant_id=registration.tenant_id AND registered_purchase.course_purchase_id=registration.course_purchase_id WHERE registration.tenant_id=l.tenant_id AND registered_purchase.student_person_id=l.converted_person_id AND registration.status<>'CANCELLED') AND """ + CANONICAL_CONVERSION + """
                ) AS registered,
                """ + PAID_COUNT + """
                AS paid,
                count(*) FILTER(WHERE l.assigned_user_id IS NULL AND l.status NOT IN ('CONVERTED','LOST')) AS unassigned,
                """ + OVERDUE + """
                AS overdue
                FROM crm.lead l WHERE
                """;
    }

    private Recruitment recruitment(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Recruitment(rs.getLong("leads"), rs.getLong("contacted"), rs.getLong("booked"), rs.getLong("attended"), rs.getLong("two_trials"), rs.getLong("registered"), rs.getLong("paid"), rs.getLong("unassigned"), rs.getLong("overdue"));
    }

    public Recruitment recruitment(MapSqlParameterSource p) {
        return jdbc.queryForObject(recruitmentSelect() + leadWhere(p), p, (rs, i) -> recruitment(rs));
    }

    public StaffRecruitment staffRecruitment(MapSqlParameterSource p) {
        String sql = "SELECT count(*) AS leads," + ATTENDED + " AS attended,"
                + PAID_COUNT + " AS paid," + OVERDUE + " AS overdue FROM crm.lead l WHERE " + leadWhere(p);
        return jdbc.queryForObject(sql, p, (rs, i) -> {
            long leads = rs.getLong("leads");
            long paid = rs.getLong("paid");
            return new StaffRecruitment(paid, leads, rs.getLong("attended"),
                    leads == 0 ? null : 100.0 * paid / leads, rs.getLong("overdue"));
        });
    }

    public List<StaffMonth> staffMonths(MapSqlParameterSource p) {
        String sql = "SELECT date_trunc('month', l.created_at)::date AS month," + PAID_COUNT
                + " AS paid FROM crm.lead l WHERE " + leadWhere(p) + " GROUP BY 1 ORDER BY 1";
        return jdbc.query(sql, p, (rs, i) -> new StaffMonth(
                java.time.YearMonth.from(rs.getObject("month", LocalDate.class)), rs.getLong("paid")));
    }

    private String activeStaffParticipant() {
        return "EXISTS(SELECT 1 FROM core.tenant_membership membership WHERE membership.tenant_id=:tenant "
                + "AND membership.user_id=:user AND membership.status='ACTIVE' AND "
                + participant("membership.user_id", "membership.tenant_id") + ")";
    }

    public StaffProfile staffProfile(UUID tenant, UUID user, UUID actor, boolean administrator,
                                     boolean readRoster, boolean readPerformance) {
        var p = new MapSqlParameterSource("tenant", tenant).addValue("user", user).addValue("actor", actor);
        String visibleMembers = readRoster ? """
                SELECT t.marketing_team_id, t.name AS team_name, person.full_name, tm.joined_at, tm.marketing_team_member_id
                FROM marketing.marketing_team_member tm
                JOIN marketing.marketing_team t ON t.tenant_id=tm.tenant_id AND t.marketing_team_id=tm.marketing_team_id
                LEFT JOIN core.person person ON person.tenant_id=tm.tenant_id AND person.person_id=tm.person_id
                WHERE tm.tenant_id=:tenant AND tm.user_id=:user AND tm.left_at IS NULL
                """ + (administrator ? "" : """
                AND EXISTS (SELECT 1 FROM marketing.marketing_team_member viewer
                    WHERE viewer.tenant_id=tm.tenant_id AND viewer.marketing_team_id=tm.marketing_team_id
                    AND viewer.user_id=:actor AND viewer.left_at IS NULL)
                """) : """
                SELECT NULL::uuid AS marketing_team_id, NULL::text AS team_name, NULL::text AS full_name, NULL::timestamp AS joined_at,
                       NULL::uuid AS marketing_team_member_id WHERE false
                """;
        String fallbackName = readPerformance ? """
                (SELECT person.full_name FROM core.user_person up
                 JOIN core.person person ON person.tenant_id=up.tenant_id AND person.person_id=up.person_id
                 WHERE up.tenant_id=:tenant AND up.user_id=:user AND up.active
                   AND NULLIF(btrim(person.full_name), '') IS NOT NULL AND
                """ + activeStaffParticipant() + " ORDER BY up.user_person_id LIMIT 1)" : "NULL";
        String sql = "WITH visible_members AS (" + visibleMembers + ") SELECT COALESCE("
                + "(SELECT full_name FROM visible_members WHERE NULLIF(btrim(full_name), '') IS NOT NULL "
                + "ORDER BY joined_at, marketing_team_member_id LIMIT 1), " + fallbackName + ") AS full_name, "
                + "ARRAY(SELECT team_name FROM visible_members GROUP BY marketing_team_id, team_name "
                + "ORDER BY team_name, marketing_team_id) AS team_names";
        return jdbc.queryForObject(sql, p, (rs, i) -> new StaffProfile(
                rs.getString("full_name"), List.of((String[]) rs.getArray("team_names").getArray())));
    }

    public StaffContent staffContent(MapSqlParameterSource p) {
        String sql = """
                SELECT primary_content.total, primary_content.views,
                    (SELECT count(*) FROM marketing.marketing_content_contributor cc
                     JOIN marketing.marketing_content c ON c.tenant_id=cc.tenant_id
                        AND c.marketing_content_id=cc.marketing_content_id
                     WHERE cc.tenant_id=:tenant AND cc.user_id=:user
                        AND c.published_at>=:from AND c.published_at<:to) AS participated
                FROM (SELECT count(*) AS total, sum(c.view_count) AS views
                      FROM marketing.marketing_content c WHERE c.tenant_id=:tenant
                      AND c.primary_user_id=:user AND c.published_at>=:from AND c.published_at<:to) primary_content
                WHERE
                """ + activeStaffParticipant();
        return jdbc.query(sql, p, (rs, i) -> new StaffContent(rs.getLong("total"), rs.getLong("participated"),
                number(rs, "views"))).stream().findFirst().orElse(null);
    }

    public List<Bucket> recruitmentBuckets(
            MapSqlParameterSource p,
            String group) {
        String expr = switch (group) {
            case "source" -> "coalesce(l.acquisition_source,'UNKNOWN')";
            case "intake" -> "coalesce(l.intake_channel,'UNKNOWN')";
            case "assistance" -> "CASE WHEN l.tbot_assisted THEN 'TBOT_ASSISTED' ELSE 'NOT_ASSISTED' END";
            case "week" -> "CAST(date_trunc('week',l.created_at) AS text)";
            case "month" -> "CAST(date_trunc('month',l.created_at) AS text)";
            default -> "CAST(CAST(l.created_at AS date) AS text)";
        };
        String select=recruitmentSelect();
        if("assistance".equals(group))select=select.replace("FROM crm.lead l WHERE",
            "FROM (SELECT base.*,"+TBOT_ASSISTED.replace("l.","base.")+" AS tbot_assisted FROM crm.lead base) l WHERE");
        return jdbc.query(select.replaceFirst(java.util.regex.Pattern.quote("SELECT count(*)"), "SELECT " + expr + " AS bucket, count(*)") + leadWhere(p) + " GROUP BY " + expr + " ORDER BY " + expr, p, (rs, i) -> bucket(rs));
    }

    private Bucket bucket(java.sql.ResultSet rs) throws java.sql.SQLException {
        var value = recruitment(rs);
        return new Bucket(rs.getString("bucket"), value, value.leadCount() == 0 ? null : 100.0 * value.paidEnrollmentCount() / value.leadCount());
    }

    private String contentWhere(MapSqlParameterSource p) {
        String s = " c.tenant_id=:tenant AND c.published_at>=:from AND c.published_at<:to ";
        if (p.getValue("team") != null) s += " AND c.marketing_team_id=:team";
        if (p.getValue("platform") != null) s += " AND c.platform=:platform";
        if (p.getValue("user") != null)
            s += " AND (c.primary_user_id=:user OR EXISTS(SELECT 1 FROM marketing.marketing_content_contributor cc WHERE cc.tenant_id=c.tenant_id AND cc.marketing_content_id=c.marketing_content_id AND cc.user_id=:user))";
        return s;
    }

    private static final String CONTENT = "count(*) AS count,sum(view_count) AS views,sum(like_count) AS likes,sum(comment_count) AS comments,sum(share_count) AS shares";

    private Long number(
            java.sql.ResultSet r,
            String name) throws java.sql.SQLException {
        var n = (Number) r.getObject(name);
        return n == null ? null : n.longValue();
    }

    private Content content(java.sql.ResultSet r) throws java.sql.SQLException {
        return new Content(r.getLong("count"), number(r, "views"), number(r, "likes"), number(r, "comments"), number(r, "shares"));
    }

    public Content content(MapSqlParameterSource p) {
        return jdbc.queryForObject("SELECT " + CONTENT + " FROM marketing.marketing_content c WHERE " + contentWhere(p), p, (rs, i) -> content(rs));
    }

    public List<PlatformContent> platforms(MapSqlParameterSource p) {
        return jdbc.query("SELECT platform," + CONTENT + " FROM marketing.marketing_content c WHERE " + contentWhere(p) + " GROUP BY platform ORDER BY platform", p, (rs, i) -> new PlatformContent(rs.getString("platform"), content(rs)));
    }

    private static final String REFERRAL_COUNTS = """
            count(DISTINCT v.visitor_id) FILTER(WHERE NOT EXISTS(SELECT 1 FROM marketing.marketing_referral_event old WHERE old.tenant_id=v.tenant_id AND old.visitor_id=v.visitor_id AND old.event_type='VISIT' AND (old.occurred_at,old.marketing_referral_event_id)<(v.occurred_at,v.marketing_referral_event_id))) AS new_visitors,
            count(*) FILTER(WHERE EXISTS(SELECT 1 FROM marketing.marketing_referral_event ch WHERE ch.tenant_id=v.tenant_id AND ch.visit_id=v.visit_id AND ch.event_type='CHAT_STARTED' AND ch.occurred_at<:to)) AS chats,
            coalesce(sum((SELECT count(*) FROM marketing.marketing_referral_event le WHERE le.tenant_id=v.tenant_id AND le.visit_id=v.visit_id AND le.event_type='LEAD_CREATED' AND le.occurred_at<:to)),0) AS leads,
            coalesce(sum((SELECT count(DISTINCT l.converted_person_id) FROM marketing.marketing_referral_event le JOIN crm.lead l ON l.tenant_id=le.tenant_id AND l.lead_id=le.lead_id WHERE le.tenant_id=v.tenant_id AND le.visit_id=v.visit_id AND le.event_type='LEAD_CREATED' AND le.occurred_at<:to AND $PAID$)),0) AS paid
            """.replace("$PAID$", PAID);

    private String referralVisits(MapSqlParameterSource p) {
        String extra = "";
        if (p.getValue("team") != null) extra += " AND v.marketing_team_id=:team";
        if (p.getValue("user") != null) extra += " AND v.referrer_user_id=:user";
        return " FROM marketing.marketing_referral_event v WHERE v.tenant_id=:tenant AND v.event_type='VISIT'"
                + " AND v.occurred_at>=:from AND v.occurred_at<:to" + extra;
    }

    private String referralSql(MapSqlParameterSource p) {
        return """
                SELECT count(*) AS visits,count(DISTINCT v.visitor_id) AS visitors,
                """ + REFERRAL_COUNTS + """
                ,
                count(*) FILTER(WHERE EXISTS(SELECT 1 FROM marketing.marketing_referral_event le WHERE le.tenant_id=v.tenant_id AND le.visit_id=v.visit_id AND le.event_type='LEAD_CREATED' AND le.occurred_at<:to)) AS journeys,
                count(*) FILTER(WHERE EXISTS(SELECT 1 FROM marketing.marketing_referral_event ch WHERE ch.tenant_id=v.tenant_id AND ch.visit_id=v.visit_id AND ch.event_type='CHAT_STARTED' AND ch.occurred_at<:to) AND EXISTS(SELECT 1 FROM marketing.marketing_referral_event le WHERE le.tenant_id=v.tenant_id AND le.visit_id=v.visit_id AND le.event_type='LEAD_CREATED' AND le.occurred_at<:to)) AS chat_journeys
                """ + referralVisits(p);
    }

    public StaffReferral staffReferral(MapSqlParameterSource p) {
        return jdbc.queryForObject("SELECT " + REFERRAL_COUNTS + referralVisits(p), p, (rs, i) ->
                new StaffReferral(rs.getLong("new_visitors"), rs.getLong("chats"), rs.getLong("leads"),
                        rs.getLong("paid")));
    }

    private Referral referral(java.sql.ResultSet rs) throws java.sql.SQLException {
        long visits = rs.getLong("visits"), chats = rs.getLong("chats"), journeys = rs.getLong("journeys");
        return new Referral(visits, rs.getLong("visitors"), rs.getLong("new_visitors"), chats, journeys, rs.getLong("leads"), visits == 0 ? null : 100.0 * chats / visits, visits == 0 ? null : 100.0 * journeys / visits, rs.getLong("paid"), chats == 0 ? null : 100.0 * rs.getLong("chat_journeys") / chats, rs.getLong("leads") == 0 ? null : 100.0 * rs.getLong("paid") / rs.getLong("leads"));
    }

    public Referral referral(MapSqlParameterSource p) {
        return jdbc.queryForObject(referralSql(p), p, (rs, i) -> referral(rs));
    }

    public List<ReferralBucket> referralTrends(
            MapSqlParameterSource p,
            String granularity) {
        String unit = "WEEKLY".equals(granularity) ? "week" : "MONTHLY".equals(granularity) ? "month" : "day";
        String expr = "date_trunc('" + unit + "',v.occurred_at)";
        String sql = referralSql(p).replace("SELECT count(*) AS visits", "SELECT " + expr + " AS bucket,count(*) AS visits") + " GROUP BY " + expr + " ORDER BY " + expr;
        return jdbc.query(sql, p, (rs, i) -> new ReferralBucket(rs.getTimestamp("bucket").toLocalDateTime(), referral(rs)));
    }

    public org.springframework.data.domain.Page<Performance> performance(
            MapSqlParameterSource p,
            boolean teams,
            String metric,
            String kpiType,
            String kpiPeriod,
            org.springframework.data.domain.Pageable page) {
        String order = switch (metric) {
            case "PAID_ENROLLMENT" -> "paid";
            case "LEAD_GENERATED" -> "leads";
            case "TRIAL_ATTENDED" -> "attended";
            case "CONTENT_PUBLISHED" -> "published";
            case "CONTENT_PRIMARY" -> "primary_count";
            case "CONTENT_PARTICIPATED" -> "participated";
            case "REFERRAL_VISITS" -> "visits";
            case "REFERRAL_CONVERSION" -> "conversion_percentage";
            case "KPI_COMPLETION" -> "kpi_completion";
            default ->
                    throw com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.invalid("Unsupported ranking metric");
        };
        String subject = teams ? "l.marketing_team_id" : "l.referred_by_user_id";
        // A lead's team is derived from its immutable journey, then its linked post, never current memberships.
        String leadSource = teams ? "(SELECT base.*,CASE WHEN EXISTS(SELECT 1 FROM marketing.marketing_referral_event re WHERE re.tenant_id=base.tenant_id AND re.lead_id=base.lead_id) THEN (SELECT re.marketing_team_id FROM marketing.marketing_referral_event re WHERE re.tenant_id=base.tenant_id AND re.lead_id=base.lead_id ORDER BY re.occurred_at LIMIT 1) ELSE (SELECT mc.marketing_team_id FROM marketing.marketing_content mc WHERE mc.tenant_id=base.tenant_id AND mc.marketing_content_id=base.marketing_content_id) END marketing_team_id FROM crm.lead base)" : "crm.lead";
        String recruitment = recruitmentSelect().replaceFirst(java.util.regex.Pattern.quote("SELECT count(*)"), "SELECT " + subject + " AS subject, count(*)").replace("FROM crm.lead l WHERE", "FROM " + leadSource + " l WHERE") + leadWhere(p) + " GROUP BY " + subject;
        String contentSubject = teams ? "c.marketing_team_id" : "c.primary_user_id";
        String referSubject = teams ? "v.marketing_team_id" : "v.referrer_user_id";
        String entities = teams ? "SELECT marketing_team_id AS subject FROM marketing.marketing_team WHERE tenant_id=:tenant UNION SELECT CAST(NULL AS uuid) AS subject" : "SELECT membership.user_id AS subject FROM core.tenant_membership membership WHERE membership.tenant_id=:tenant AND membership.status='ACTIVE' AND " + participant("membership.user_id", "membership.tenant_id");
        String cwhere = contentWhere(p);
        String union = teams ? "SELECT c.marketing_team_id AS subject,c.marketing_content_id FROM marketing.marketing_content c WHERE " + cwhere : "SELECT c.primary_user_id AS subject,c.marketing_content_id FROM marketing.marketing_content c WHERE " + cwhere + " UNION SELECT cc.user_id AS subject,c.marketing_content_id FROM marketing.marketing_content c JOIN marketing.marketing_content_contributor cc ON cc.tenant_id=c.tenant_id AND cc.marketing_content_id=c.marketing_content_id WHERE " + cwhere;
        String participated = teams ? "SELECT CAST(NULL AS uuid) AS subject,0 AS count WHERE false" : "SELECT cc.user_id AS subject,count(*) AS count FROM marketing.marketing_content c JOIN marketing.marketing_content_contributor cc ON cc.tenant_id=c.tenant_id AND cc.marketing_content_id=c.marketing_content_id WHERE " + cwhere + " GROUP BY cc.user_id";
        String activeMembers = teams ? "(SELECT count(*) FROM marketing.marketing_team_member tm WHERE tm.tenant_id=:tenant AND tm.marketing_team_id=e.subject AND tm.left_at IS NULL)" : "CAST(NULL AS bigint)";
        boolean includeKpi = metric.equals("KPI_COMPLETION");
        String kpiJoin = "";
        String kpiSelect = "CAST(NULL AS numeric) AS kpi_completion,'NOT_REQUESTED' AS kpi_status";
        if (includeKpi) {
            String periodCondition = kpiPeriod.equals("CUSTOM") ? "t.period_start=CAST(:from AS date) AND t.period_end=CAST(:to AS date)" : "t.period_start<=:anchor AND t.period_end>:anchor";
            p.addValue("kpiType", kpiType).addValue("kpiPeriod", kpiPeriod);
            String scope = teams ? "t.scope='TEAM' AND t.marketing_team_id=e.subject" : "((t.scope='USER' AND t.user_id=e.subject) OR t.scope='USER_DEFAULT')";
            String actual = targetActualExpression("e.subject").replace("CAST(t.period_end AS timestamp)", "LEAST(CAST(t.period_end AS timestamp),:to)");
            kpiJoin = " LEFT JOIN LATERAL (SELECT t.target_value," + actual + " AS actual FROM marketing.marketing_target t WHERE t.tenant_id=:tenant AND t.target_type=:kpiType AND t.period_type=:kpiPeriod AND " + periodCondition + " AND " + scope + " ORDER BY CASE WHEN t.scope='USER' THEN 0 ELSE 1 END LIMIT 1) kpi ON true";
            kpiSelect = "100.0*kpi.actual/nullif(kpi.target_value,0) AS kpi_completion,CASE WHEN kpi.target_value IS NULL THEN 'UNASSIGNED' ELSE 'AVAILABLE' END AS kpi_status";
        }
        String sql = "WITH recruitment AS (" + recruitment + "),primary_content AS (SELECT " + contentSubject + " AS subject,count(*) AS count,sum(c.view_count) AS views FROM marketing.marketing_content c WHERE " + cwhere + " GROUP BY " + contentSubject + "),participated AS (" + participated + "),published AS (SELECT subject,count(*) AS count FROM (" + union + ") u GROUP BY subject),referrals AS (SELECT " + referSubject + " AS subject,count(*) AS visits,count(*) FILTER(WHERE EXISTS(SELECT 1 FROM marketing.marketing_referral_event le WHERE le.tenant_id=v.tenant_id AND le.visit_id=v.visit_id AND le.event_type='LEAD_CREATED' AND le.occurred_at<:to)) AS conversions FROM marketing.marketing_referral_event v WHERE v.tenant_id=:tenant AND v.event_type='VISIT' AND v.occurred_at>=:from AND v.occurred_at<:to GROUP BY " + referSubject + "),subjects AS (" + entities + ") SELECT e.subject,coalesce(r.leads,0) leads,coalesce(r.attended,0) attended,coalesce(r.paid,0) paid,coalesce(pc.count,0) primary_count,pc.views,coalesce(part.count,0) participated,coalesce(pub.count,0) published,coalesce(ref.visits,0) visits,coalesce(ref.conversions,0) conversions,100.0*ref.conversions/nullif(ref.visits,0) conversion_percentage," + activeMembers + " active_members," + kpiSelect + " FROM subjects e LEFT JOIN recruitment r ON r.subject IS NOT DISTINCT FROM e.subject LEFT JOIN primary_content pc ON pc.subject IS NOT DISTINCT FROM e.subject LEFT JOIN participated part ON part.subject IS NOT DISTINCT FROM e.subject LEFT JOIN published pub ON pub.subject IS NOT DISTINCT FROM e.subject LEFT JOIN referrals ref ON ref.subject IS NOT DISTINCT FROM e.subject" + kpiJoin + " WHERE 1=1";
        if (teams && p.getValue("team") != null) sql += " AND e.subject=:team";
        if (!teams && p.getValue("user") != null) sql += " AND e.subject=:user";
        if (!teams && p.getValue("team") != null)
            sql += " AND EXISTS(SELECT 1 FROM marketing.marketing_team_member tm WHERE tm.tenant_id=:tenant AND tm.marketing_team_id=:team AND tm.user_id=e.subject AND tm.left_at IS NULL)";
        long count = jdbc.queryForObject("SELECT count(*) FROM (" + sql + ") counted", p, Long.class);
        p.addValue("limit", page.getPageSize()).addValue("offset", page.getOffset());
        var rows = jdbc.query(sql + " ORDER BY " + order + " DESC NULLS LAST,e.subject LIMIT :limit OFFSET :offset", p, (rs, i) -> new Performance(rs.getObject("subject", UUID.class), null, rs.getLong("leads"), rs.getLong("attended"), rs.getLong("paid"), rs.getLong("primary_count"), rs.getLong("participated"), rs.getLong("published"), number(rs, "views"), rs.getLong("visits"), rs.getLong("conversions"), rs.getObject("conversion_percentage") == null ? null : ((Number) rs.getObject("conversion_percentage")).doubleValue(), number(rs, "active_members"), rs.getObject("kpi_completion") == null ? null : ((Number) rs.getObject("kpi_completion")).doubleValue(), rs.getString("kpi_status")));
        return new org.springframework.data.domain.PageImpl<>(rows, page, count);
    }

    private String targetActualExpression(String effective) {
        String leadScope = " l.tenant_id=t.tenant_id AND l.created_at>=CAST(t.period_start AS timestamp) AND l.created_at<CAST(t.period_end AS timestamp) AND (t.scope='TENANT' OR (t.scope IN ('USER','USER_DEFAULT') AND l.referred_by_user_id=coalesce(t.user_id,:effective)) OR (t.scope='TEAM' AND (EXISTS(SELECT 1 FROM marketing.marketing_referral_event re WHERE re.tenant_id=l.tenant_id AND re.lead_id=l.lead_id AND re.marketing_team_id=t.marketing_team_id) OR (NOT EXISTS(SELECT 1 FROM marketing.marketing_referral_event re WHERE re.tenant_id=l.tenant_id AND re.lead_id=l.lead_id) AND EXISTS(SELECT 1 FROM marketing.marketing_content mc WHERE mc.tenant_id=l.tenant_id AND mc.marketing_content_id=l.marketing_content_id AND mc.marketing_team_id=t.marketing_team_id)))))";
        String contentScope = " c.tenant_id=t.tenant_id AND c.published_at>=CAST(t.period_start AS timestamp) AND c.published_at<CAST(t.period_end AS timestamp) AND (t.scope='TENANT' OR (t.scope='TEAM' AND c.marketing_team_id=t.marketing_team_id) OR (t.scope IN ('USER','USER_DEFAULT') AND ((t.target_type IN ('CONTENT_PUBLISHED','CONTENT_PRIMARY') AND c.primary_user_id=coalesce(t.user_id,:effective)) OR (t.target_type IN ('CONTENT_PUBLISHED','CONTENT_PARTICIPATED') AND EXISTS(SELECT 1 FROM marketing.marketing_content_contributor cc WHERE cc.tenant_id=c.tenant_id AND cc.marketing_content_id=c.marketing_content_id AND cc.user_id=coalesce(t.user_id,:effective))))))";
        return ("CASE WHEN t.target_type='LEAD_GENERATED' THEN (SELECT count(*) FROM crm.lead l WHERE " + leadScope + ") WHEN t.target_type='PAID_ENROLLMENT' THEN (SELECT count(DISTINCT l.converted_person_id) FROM crm.lead l WHERE " + leadScope + " AND " + PAID.replace(":to", "CAST(t.period_end AS timestamp)") + ") ELSE (SELECT count(*) FROM marketing.marketing_content c WHERE " + contentScope + ") END").replace(":effective", effective);
    }

    public Map<UUID, Long> targetActuals(
            UUID tenant,
            List<UUID> ids,
            UUID effectiveUser) {
        if (ids.isEmpty()) return Map.of();
        String sql = "SELECT t.marketing_target_id," + targetActualExpression(":effective") + " AS actual FROM marketing.marketing_target t WHERE t.tenant_id=:tenant AND t.marketing_target_id IN (:ids)";
        var result = new HashMap<UUID, Long>();
        jdbc.query(sql, new MapSqlParameterSource("tenant", tenant).addValue("ids", ids).addValue("effective", effectiveUser, java.sql.Types.OTHER), (org.springframework.jdbc.core.RowCallbackHandler) rs -> result.put(rs.getObject("marketing_target_id", UUID.class), rs.getLong("actual")));
        return result;
    }

    public TargetStatistics targetStatistics(
            UUID tenant,
            UUID user) {
        String scope = user == null ? "" : " AND ((t.scope='USER' AND t.user_id=:user) OR (t.scope='USER_DEFAULT' AND NOT EXISTS(SELECT 1 FROM marketing.marketing_target override WHERE override.tenant_id=t.tenant_id AND override.scope='USER' AND override.user_id=:user AND override.target_type=t.target_type AND override.period_type=t.period_type AND override.period_start=t.period_start AND override.period_end=t.period_end)))";
        String actual = targetActualExpression(":effective");
        String evaluable = user == null ? "scope<>'USER_DEFAULT'" : "true";
        String sql = "SELECT count(*) assigned,count(*) FILTER(WHERE " + evaluable + " AND actual>=target_value) completed,count(*) FILTER(WHERE " + evaluable + " AND actual<target_value) in_progress,count(*) FILTER(WHERE " + (user == null ? "scope='USER_DEFAULT'" : "false") + ") requires_user FROM (SELECT t.scope,t.target_value," + actual + " AS actual FROM marketing.marketing_target t WHERE t.tenant_id=:tenant AND t.period_start<=CURRENT_DATE AND t.period_end>CURRENT_DATE" + scope + ") evaluated";
        return jdbc.queryForObject(sql, new MapSqlParameterSource("tenant", tenant).addValue("effective", user, java.sql.Types.OTHER).addValue("user", user, java.sql.Types.OTHER), (rs, i) -> new TargetStatistics(rs.getLong("assigned"), rs.getLong("completed"), rs.getLong("in_progress"), rs.getLong("requires_user")));
    }

    public long personnelBehindKpi(MapSqlParameterSource p) {
        String filter = " AND " + participant("membership.user_id", "membership.tenant_id");
        if (p.getValue("user") != null) filter += " AND membership.user_id=:user";
        if (p.getValue("team") != null)
            filter += " AND EXISTS(SELECT 1 FROM marketing.marketing_team_member tm WHERE tm.tenant_id=membership.tenant_id AND tm.user_id=membership.user_id AND tm.marketing_team_id=:team AND tm.left_at IS NULL)";
        String actual = targetActualExpression("membership.user_id").replace("CAST(t.period_end AS timestamp)", "LEAST(CAST(t.period_end AS timestamp),:to)");
        String sql = "SELECT count(DISTINCT subject) FROM (SELECT membership.user_id AS subject,t.target_value,t.period_start,t.period_end," + actual + " AS actual FROM core.tenant_membership membership JOIN marketing.marketing_target t ON t.tenant_id=membership.tenant_id AND ((t.scope='USER' AND t.user_id=membership.user_id) OR (t.scope='USER_DEFAULT' AND NOT EXISTS(SELECT 1 FROM marketing.marketing_target override WHERE override.tenant_id=t.tenant_id AND override.scope='USER' AND override.user_id=membership.user_id AND override.target_type=t.target_type AND override.period_type=t.period_type AND override.period_start=t.period_start AND override.period_end=t.period_end))) WHERE membership.tenant_id=:tenant AND membership.status='ACTIVE' AND t.period_start<=:anchor AND t.period_end>:anchor" + filter + ") evaluated WHERE actual<target_value*CAST(CAST(:anchor AS date)-period_start AS numeric)/nullif(period_end-period_start,0)";
        return jdbc.queryForObject(sql, p, Long.class);
    }

    public List<Alert> alerts(
            MapSqlParameterSource params,
            int acceptMinutes,
            int followUpHours,
            int reassignHours,
            int trialHours) {
        var now = LocalDateTime.now();
        params.addValue("acceptBefore", now.minusMinutes(acceptMinutes)).addValue("followBefore", now.minusHours(followUpHours)).addValue("reassignBefore", now.minusHours(reassignHours)).addValue("trialBefore", now.minusHours(trialHours));
        String sql = """
                SELECT count(*) FILTER(WHERE l.assigned_user_id IS NULL AND l.created_at<:acceptBefore) AS unassigned,
                count(*) FILTER(WHERE coalesce(l.last_contacted_at,l.created_at)<:followBefore) AS untouched,
                count(*) FILTER(WHERE coalesce(l.last_contacted_at,l.created_at)<:reassignBefore) AS reassign,
                count(*) FILTER(WHERE EXISTS(SELECT 1 FROM crm.trial_registration tr WHERE tr.tenant_id=l.tenant_id AND tr.lead_id=l.lead_id AND tr.status='ATTENDED' AND tr.checked_in_at<:trialBefore AND (l.last_contacted_at IS NULL OR l.last_contacted_at<tr.checked_in_at))) AS trial_follow
                FROM crm.lead l WHERE l.status NOT IN ('LOST','CONVERTED') AND
                """ + leadWhere(params);
        var result = jdbc.queryForObject(sql, params, (rs, i) -> new ArrayList<>(List.of(new Alert("UNASSIGNED_LEAD", rs.getLong("unassigned"), "AVAILABLE"), new Alert("UNTOUCHED_FOLLOW_UP", rs.getLong("untouched"), "AVAILABLE"), new Alert("REASSIGNMENT_SUGGESTED", rs.getLong("reassign"), "AVAILABLE"), new Alert("TRIAL_FOLLOW_UP", rs.getLong("trial_follow"), "AVAILABLE"))));
        Long failures = jdbc.queryForObject("SELECT count(*) FROM marketing.marketing_content c WHERE c.sync_status='FAILED' AND " + contentWhere(params), params, Long.class);
        result.add(new Alert("CONTENT_SYNC_FAILED", failures, "AVAILABLE"));
        result.add(new Alert("BUSINESS_HOURS_CONTACT_SLA", null, "BUSINESS_CALENDAR_UNAVAILABLE"));
        return result;
    }
}
