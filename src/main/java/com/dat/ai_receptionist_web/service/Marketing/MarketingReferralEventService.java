package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.*;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.repository.Core.TenantRepository;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingReferralEventMapper;
import com.dat.ai_receptionist_web.service.Core.TenantPathService;
import com.dat.ai_receptionist_web.service.Security.AuthorizationService;
import com.dat.ai_receptionist_web.service.Security.RateLimitingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.security.access.AccessDeniedException;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.*;
@Service
@RequiredArgsConstructor
public class MarketingReferralEventService {
    private final MarketingReferralEventRepository repository;
    private final MarketingTeamMemberRepository teamMembers;
    private final MarketingTeamRepository teamRepository;
    private final MarketingReferralEventMapper mapper;
    private final MarketingAccessService access;
    private final MarketingReferralTokenService tokens;
    private final TenantPathService paths;
    private final TenantRepository tenants;
    private final AuthorizationService authorization;
    private final RateLimitingService limiter;
    private final TransactionTemplate transactions;
    private final NamedParameterJdbcTemplate jdbc;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine notificationEngine;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    @Value("${python-backend.internal-token:${PYTHON_INTERNAL_AUTH_TOKEN:}}")
    private String internalToken;
    /** Bootstrap does not count a visit. Persist the returned capability before POST /visits. */
    public MarketingReferralDTO.JourneyResponse bootstrap(String path,MarketingReferralDTO.VisitRequest request,String remoteAddress) {
        UUID tenant=paths.lookupActiveByPath(path).tenantId();
        quota(tenant,remoteAddress);
        return TenantContext.runWithTenant(tenant,()->transactions.execute(tx-> {
            if(request.journeyToken()!=null&&!request.journeyToken().isBlank()) {
                var existing=tokens.verify(request.journeyToken());
                requireTenant(existing);
                return new MarketingReferralDTO.JourneyResponse(request.journeyToken(),existing.visitor(),existing.visit(),visitorToken(existing.visitor()));
            }
            UUID visitor=UUID.randomUUID();
            if(request.visitorToken()!=null) {
                var known=tokens.verifyVisitor(request.visitorToken());
                if(!tenant.equals(known.tenant()))throw invalid("Visitor belongs to another tenant");
                visitor=known.visitor();
            }
            UUID referrer=request.referrerUserId(),team=null;
            if(referrer!=null) {
                access.user(referrer);
                if(!authorization.loadSnapshot(referrer,tenant).permissionCodes().contains("MARKETING_REFERRAL_READ"))throw invalid("User is not eligible for referral");
                var matches=teamMembers.referralTeams(tenant,referrer,org.springframework.data.domain.PageRequest.of(0,2));
                if(matches.size()==1)team=matches.get(0).getMarketingTeam().getMarketingTeamId();
            }
            var journey=new MarketingReferralTokenService.Journey(tenant,visitor,UUID.randomUUID(),Instant.now().plus(Duration.ofHours(24)).getEpochSecond(),
            referrer,team);
            return new MarketingReferralDTO.JourneyResponse(tokens.issue(journey),visitor,journey.visit(),visitorToken(visitor));
        }));
    }
    public MarketingReferralDTO.JourneyResponse visit(String path,MarketingReferralDTO.VisitRequest request,String remoteAddress) {
        UUID tenant=paths.lookupActiveByPath(path).tenantId();
        quota(tenant,remoteAddress);
        return TenantContext.runWithTenant(tenant,()->transactions.execute(tx-> {
            var journey=tokens.verify(request.journeyToken());
            requireTenant(journey);
            if(request.referrerUserId()!=null&&!request.referrerUserId().equals(journey.referrer()))throw invalid("Journey referrer is immutable");
            if(repository.findByTenantIdAndEventKey(tenant,"VISIT:"+journey.visit()).isPresent()) {
                visit(journey);
                return new MarketingReferralDTO.JourneyResponse(request.journeyToken(),journey.visitor(),journey.visit(),visitorToken(journey.visitor()));
            }
            var event=new MarketingReferralEvent();
            event.setVisitorId(journey.visitor());
            event.setVisitId(journey.visit());
            if(journey.referrer()!=null)event.setReferrerUser(access.user(journey.referrer()));
            if(journey.team()!=null)event.setMarketingTeam(teamsForJourney(journey.team()));
            insert(event,null,MarketingReferralEventType.VISIT,"VISIT:"+journey.visit());
            bumpMarketingEpoch(tenant);
            return new MarketingReferralDTO.JourneyResponse(request.journeyToken(),journey.visitor(),journey.visit(),visitorToken(journey.visitor()));
        }));
    }
    private MarketingTeam teamsForJourney(UUID id) {
        return teamRepository.findByTenantIdAndMarketingTeamId(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
    }
    private void quota(UUID tenant,String address) {
        if(!limiter.allow("marketing-referral-visits",tenant+":"+address,60,Duration.ofMinutes(1)))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
    }
    public void chatStarted(String path,String token,String provided) {
        if(internalToken==null||internalToken.isBlank()||provided==null||!MessageDigest.isEqual(internalToken.getBytes(StandardCharsets.UTF_8),
        provided.getBytes(StandardCharsets.UTF_8)))throw new AccessDeniedException("Trusted chatbot authentication is required");
        var tenant=paths.lookupActiveByPath(path).tenantId();
        TenantContext.runWithTenant(tenant,()->transactions.executeWithoutResult(tx-> {
            var j=tokens.verify(token);
            requireTenant(j);
            var v=visit(j);
            insert(v,null,MarketingReferralEventType.CHAT_STARTED,"CHAT_STARTED:"+j.visit());
            bumpMarketingEpoch(tenant);
        }));
    }
    @Transactional
    public void prepareLead(Lead lead,String token,UUID manualReferrer,UUID contentId) {
        if(token!=null&&!token.isBlank()) {
            var j=tokens.verify(token);
            requireTenant(j);
            var v=visit(j);
            if(manualReferrer!=null&&(v.getReferrerUser()==null||!manualReferrer.equals(v.getReferrerUser().getUserId())))throw invalid("Referrer differs from journey");
            lead.setReferredByUser(v.getReferrerUser());
        }
        else if(manualReferrer!=null) {
            lead.setReferredByUser(access.user(manualReferrer));
        }
        if(contentId!=null)lead.setMarketingContent(access.content(contentId));
    }
    @Transactional
    public void recordLead(Lead lead,String token) {
        if(token==null||token.isBlank())return;
        var journey=tokens.verify(token);
        requireTenant(journey);
        var original=visit(journey);
        UUID expected=original.getReferrerUser()==null?null:original.getReferrerUser().getUserId();
        UUID actual=lead.getReferredByUser()==null?null:lead.getReferredByUser().getUserId();
        if(!Objects.equals(expected,actual))throw invalid("Lead referrer differs from journey");
        insert(original,lead,MarketingReferralEventType.LEAD_CREATED,"LEAD_CREATED:"+lead.getLeadId());
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING, CacheDomain.LEAD);
        }
        if (notificationEngine != null && original.getReferrerUser() != null) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("leadId", lead.getLeadId());
            if (original.getMarketingTeam() != null) {
                payload.put("marketingTeamId", original.getMarketingTeam().getMarketingTeamId());
            }
            notificationEngine.publish(new com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand(
                    com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode.MARKETING_REFERRAL_LEAD_CREATED,
                    null,
                    lead.getLeadId().toString(),
                    "MK07:" + lead.getLeadId(),
                    com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients.user(original.getReferrerUser().getUserId()),
                    Map.of(),
                    payload,
                    null));
        }
    }

    public void notifyPaidEnrollmentIfReferred(UUID referrerUserId, UUID leadId, UUID enrollmentId, UUID purchaseId, UUID txId) {
        if (notificationEngine == null || referrerUserId == null || leadId == null || enrollmentId == null) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("leadId", leadId);
        payload.put("studentEnrollmentId", enrollmentId);
        if (purchaseId != null) payload.put("coursePurchaseId", purchaseId);
        if (txId != null) payload.put("walletTransactionId", txId);
        notificationEngine.publish(new com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand(
                com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode.MARKETING_REFERRAL_PAID_ENROLLMENT,
                null,
                enrollmentId.toString(),
                "MK08:" + enrollmentId,
                com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients.user(referrerUserId),
                Map.of(),
                payload,
                null));
    }
    @Transactional(readOnly=true)
    public PageResponse<MarketingReferralEventDTO.Response> events(Pageable page) {
        return PageResponse.of(repository.findAll(access.scoped(),access.page(page,Set.of("occurredAt","eventType"))),mapper::toResponse);
    }
    @Transactional(readOnly=true)
    public MarketingReferralDTO.LinkResponse link(UUID userId) {
        access.user(userId);
        if(!authorization.loadSnapshot(userId,access.tenant()).permissionCodes().contains("MARKETING_REFERRAL_READ"))throw invalid("User is not eligible for referral");
        var t=tenants.findById(access.tenant()).orElseThrow(MarketingAccessService::missing);
        return new MarketingReferralDTO.LinkResponse("/"+t.getPath()+"/r/"+userId);
    }
    private MarketingReferralEvent visit(MarketingReferralTokenService.Journey j) {
        var e=repository.findByTenantIdAndEventKey(access.tenant(),"VISIT:"+j.visit()).orElseThrow(MarketingAccessService::missing);
        if(!j.visitor().equals(e.getVisitorId()))throw invalid("Journey visitor differs");
        UUID referrer=e.getReferrerUser()==null?null:e.getReferrerUser().getUserId();
        UUID team=e.getMarketingTeam()==null?null:e.getMarketingTeam().getMarketingTeamId();
        if(!Objects.equals(j.referrer(),referrer)||!Objects.equals(j.team(),team))throw invalid("Journey attribution differs");
        return e;
    }
    private void requireTenant(MarketingReferralTokenService.Journey j) {
        if(!access.tenant().equals(j.tenant()))throw invalid("Journey belongs to another tenant");
    }
    private String visitorToken(UUID visitor) {
        return tokens.issueVisitor(new MarketingReferralTokenService.Visitor(access.tenant(),visitor,Instant.now().plus(Duration.ofDays(365)).getEpochSecond()));
    }
    private void insert(MarketingReferralEvent v,Lead lead,MarketingReferralEventType type,String key) {
        repository.insertIgnoreConflict(
            UUID.randomUUID(),
            access.tenant(),
            v.getVisitorId(),
            v.getVisitId(),
            v.getReferrerUser()==null?null:v.getReferrerUser().getUserId(),
            v.getMarketingTeam()==null?null:v.getMarketingTeam().getMarketingTeamId(),
            lead==null?null:lead.getLeadId(),
            type.name(),
            key
        );
    }

    private void bumpMarketingEpoch(UUID tenantId) {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING);
        }
    }
}
