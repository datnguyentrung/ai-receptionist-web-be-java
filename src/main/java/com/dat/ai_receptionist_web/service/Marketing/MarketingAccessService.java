package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTeamStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import java.util.*;
@Service
@RequiredArgsConstructor
public class MarketingAccessService {
    private final TenantMembershipRepository memberships;
    private final com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver contexts;
    private final MarketingTeamMemberRepository members;
    private final MarketingContentContributorRepository contributors;
    private final MarketingTeamRepository teams;
    private final MarketingContentRepository contents;
    private final com.dat.ai_receptionist_web.repository.Core.UserPersonRepository userPersons;
    public com.dat.ai_receptionist_web.domain.Core.Person person(UUID userId, UUID personId) {
        user(userId);
        if(personId==null) throw invalid("Person is required");
        return userPersons.findByTenantIdAndUser_UserIdAndPerson_PersonIdAndActiveTrue(tenant(),userId,personId)
            .map(com.dat.ai_receptionist_web.domain.Core.UserPerson::getPerson)
            .filter(p->tenant().equals(p.getTenantId()))
            .orElseThrow(()->invalid("Person does not belong to the active user in this tenant"));
    }
    public UUID tenant() {
        return TenantContext.requireTenantId();
    }
    public User user(UUID id) {
        if(id==null) throw invalid("User is required");
        return memberships.findByTenantIdAndUser_UserId(tenant(),id) .filter(m->m.getStatus()==TenantMembershipStatus.ACTIVE&&m.getUser().getStatus()==com.dat.ai_receptionist_web.enums.Security.UserStatus.ACTIVE).map(m->m.getUser()) .orElseThrow(()->invalid("Active tenant membership is required"));
    }
    public User historicalUser(UUID id) {
        return memberships.findByTenantIdAndUser_UserId(tenant(),id).map(m->m.getUser()).orElseThrow(MarketingAccessService::missing);
    }
    public MarketingTeam team(UUID id, boolean active) {
        if(id==null)return null;
        var t=teams.findByTenantIdAndMarketingTeamId(tenant(),id).orElseThrow(MarketingAccessService::missing);
        if(active && t.getStatus()!=MarketingTeamStatus.ACTIVE)throw invalid("Team is inactive");
        requireTeam(id);
        return t;
    }
    public MarketingContent content(UUID id) {
        var c=contents.findByTenantIdAndMarketingContentId(tenant(),id).orElseThrow(MarketingAccessService::missing);
        if(!administrator()&&!c.getPrimaryUser().getUserId().equals(actor())&&!contributors.existsByTenantIdAndMarketingContent_MarketingContentIdAndUser_UserId(tenant(),
        id,actor())) {
            if(c.getMarketingTeam()==null)throw new AccessDeniedException("Content outside permitted scope");
            requireTeam(c.getMarketingTeam().getMarketingTeamId());
        }
        return c;
    }
    public UUID actor() {
        return contexts.current().userId();
    }
    public boolean administrator() {
        return contexts.current().hasUnrestrictedRole();
    }
    public void requireAdministrator() {
        if(!administrator())throw new AccessDeniedException("Tenant administrator is required for this operation");
    }
    public void requireTeam(UUID teamId) {
        if(!administrator()&&!members.existsByTenantIdAndMarketingTeam_MarketingTeamIdAndUser_UserIdAndLeftAtIsNull(tenant(),
        teamId,actor()))throw new AccessDeniedException("Team outside permitted scope");
    }
    public void requireAnalyticsScope(UUID teamId,UUID userId) {
        if(administrator())return;
        if(teamId!=null) {
            requireTeam(teamId);
            return;
        }
        if(userId==null||!userId.equals(actor()))throw new AccessDeniedException("Choose your own user or an authorized team");
    }

    public com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO.Capabilities contentCapabilities(MarketingContent content) {
        var ctx = contexts.current();
        boolean inScope = administrator()
                || (content.getPrimaryUser() != null && content.getPrimaryUser().getUserId().equals(ctx.userId()))
                || contributors.existsByTenantIdAndMarketingContent_MarketingContentIdAndUser_UserId(
                        tenant(), content.getMarketingContentId(), ctx.userId())
                || (content.getMarketingTeam() != null
                        && members.existsByTenantIdAndMarketingTeam_MarketingTeamIdAndUser_UserIdAndLeftAtIsNull(
                                tenant(), content.getMarketingTeam().getMarketingTeamId(), ctx.userId()));
        boolean canUpdate = inScope && ctx.hasPermission(
                com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.MARKETING_CONTENT_UPDATE.getCode());
        boolean canDelete = canUpdate;
        boolean canSync = inScope && ctx.hasPermission(
                com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.MARKETING_CONTENT_SYNC_UPDATE.getCode());
        return new com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO.Capabilities(
                canUpdate, canDelete, canSync);
    }

    public com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamDTO.Capabilities teamCapabilities(MarketingTeam team) {
        var ctx = contexts.current();
        boolean isAdmin = administrator();
        boolean inScope = isAdmin
                || members.existsByTenantIdAndMarketingTeam_MarketingTeamIdAndUser_UserIdAndLeftAtIsNull(
                        tenant(), team.getMarketingTeamId(), ctx.userId());
        boolean canUpdate = inScope && ctx.hasPermission(
                com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.MARKETING_TEAM_UPDATE.getCode());
        boolean canManageMembers = inScope && (ctx.hasPermission(
                com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.MARKETING_TEAM_MEMBER_CREATE.getCode())
                || ctx.hasPermission(
                com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.MARKETING_TEAM_MEMBER_UPDATE.getCode()));
        return new com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamDTO.Capabilities(
                canUpdate, canManageMembers, isAdmin);
    }
    public <T> Specification<T> scoped() {
        UUID t=tenant();
        boolean admin=administrator();
        UUID actor=admin?null:actor();
        return (r,q,b)-> {
            var tenant=b.equal(r.get("tenantId"),t);
            if(admin)return tenant;
            String type=r.getJavaType().getSimpleName();
            if(type.equals("MarketingReferralEvent"))return b.and(tenant,b.equal(r.get("referrerUser").get("userId"),actor));
            if(type.equals("MarketingTarget")) {
                var groups=q.subquery(UUID.class);
                var membership=groups.from(MarketingTeamMember.class);
                groups.select(membership.get("marketingTeam").get("marketingTeamId")).where(b.equal(membership.get("tenantId"),t),
                b.equal(membership.get("user").get("userId"),actor),b.isNull(membership.get("leftAt")));
                return b.and(tenant,b.or(b.equal(r.get("scope"),com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetScope.USER_DEFAULT),
                b.equal(r.get("user").get("userId"),actor),r.get("marketingTeam").get("marketingTeamId").in(groups)));
            }
            if(type.equals("MarketingContentMetricSnapshot"))return tenant;
            // owning content is authorized before every history query
            var sq=q.subquery(UUID.class);
            var m=sq.from(MarketingTeamMember.class);
            sq.select(m.get("marketingTeam").get("marketingTeamId")).where(b.equal(m.get("tenantId"),t),b.equal(m.get("user").get("userId"),
            actor),b.isNull(m.get("leftAt")));
            if(type.equals("MarketingTeam"))return b.and(tenant,r.get("marketingTeamId").in(sq));
            if(type.equals("MarketingContent")) {
                var contribution=q.subquery(UUID.class);
                var cc=contribution.from(MarketingContentContributor.class);
                contribution.select(cc.get("marketingContent").get("marketingContentId")).where(b.equal(cc.get("tenantId"),t),b.equal(cc.get("user").get("userId"),actor));
                return b.and(tenant,b.or(b.equal(r.get("primaryUser").get("userId"),actor),r.get("marketingTeam").get("marketingTeamId").in(sq),
                r.get("marketingContentId").in(contribution)));
            }
            if(type.equals("MarketingContentContributor"))return tenant;
            // owning content is authorized first
            if(type.equals("MarketingSocialAccount")) {
                var allowed=q.subquery(UUID.class);
                var account=allowed.from(MarketingSocialAccount.class);
                var linked=account.join("marketingTeamIds");
                allowed.select(account.get("marketingSocialAccountId")).where(b.equal(account.get("tenantId"),t),linked.in(sq));
                return b.and(tenant,r.get("marketingSocialAccountId").in(allowed));
            }
            return b.and(tenant,r.get("marketingTeam").get("marketingTeamId").in(sq));
        };
    }
    public Pageable page(Pageable p, Set<String> allowed) {
        for(var o:p.getSort())if(!allowed.contains(o.getProperty()))throw invalid("Unsupported sort field");
        return PageRequest.of(p.getPageNumber(),Math.min(p.getPageSize(),100),p.getSort());
    }
    public static com.dat.ai_receptionist_web.error.ApiException missing() {
        return new com.dat.ai_receptionist_web.error.ApiException(com.dat.ai_receptionist_web.error.code.MarketingErrorCode.MARKETING_NOT_FOUND);
    }
    public static com.dat.ai_receptionist_web.error.ApiException invalid(String message) {
        return new com.dat.ai_receptionist_web.error.ApiException(com.dat.ai_receptionist_web.error.code.MarketingErrorCode.MARKETING_INVALID_REQUEST,
        message);
    }
    public static com.dat.ai_receptionist_web.error.ApiException conflict(String message) {
        return new com.dat.ai_receptionist_web.error.ApiException(com.dat.ai_receptionist_web.error.code.MarketingErrorCode.MARKETING_CONFLICT,
        message);
    }
}
