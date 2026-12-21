package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingSocialAccountDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingSocialAccountMapper;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingSocialAccountRepository;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import java.util.*;
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class MarketingSocialAccountService {
    private final MarketingSocialAccountRepository repository;
    private final MarketingSocialAccountMapper mapper;
    private final MarketingAccessService access;
    private final com.dat.ai_receptionist_web.service.SocialPlatform.SocialPlatformRegistry providers;
    private final MarketingTokenCipher cipher;
    private final FacebookShareUrlResolver shareUrls;
    private final org.springframework.transaction.support.TransactionTemplate transactions;
    private final org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate jdbc;
    private final com.dat.ai_receptionist_web.service.Security.RateLimitingService limiter;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    @org.springframework.beans.factory.annotation.Value("${marketing.sync.provider-requests-per-minute:20}")
    private int providerQuota=20;
    public PageResponse<MarketingSocialAccountDTO.Response> list(String keyword,MarketingPlatform platform,UUID teamId,
    Boolean active,Pageable page) {
        Specification<MarketingSocialAccount> s=access.scoped();
        if(keyword!=null)s=s.and((r,q,b)->b.like(b.lower(r.get("displayName")),"%"+keyword.toLowerCase(Locale.ROOT)+"%"));
        if(platform!=null)s=s.and((r,q,b)->b.equal(r.get("platform"),platform));
        if(teamId!=null) {
            access.requireTeam(teamId);
            s=s.and((r,q,b)->b.isMember(teamId,r.get("marketingTeamIds")));
        }
        if(active!=null)s=s.and((r,q,b)->b.equal(r.get("active"),active));
        return PageResponse.of(repository.findAll(s,access.page(page,Set.of("displayName","platform","createdAt"))),mapper::toResponse);
    }
    public MarketingSocialAccountDTO.Response get(UUID id) {
        return mapper.toResponse(find(id));
    }
    @Transactional
    public MarketingSocialAccountDTO.Response create(MarketingSocialAccountDTO.CreateRequest r) {
        access.requireAdministrator();
        var e=new MarketingSocialAccount();
        apply(e,r);
        repository.saveAndFlush(e);
        if(r.accessToken()!=null&&!r.accessToken().isBlank())e.setAccessTokenEncrypted(cipher.encrypt(access.tenant(),e.getMarketingSocialAccountId(),r.accessToken()));
        bumpMarketingEpoch();
        return mapper.toResponse(e);
    }
    @Transactional
    public MarketingSocialAccountDTO.Response update(UUID id,MarketingSocialAccountDTO.CreateRequest r) {
        access.requireAdministrator();
        if(r.accessToken()!=null)throw MarketingAccessService.invalid("Use the token endpoint to replace credentials");
        var e=find(id);
        if(e.getPlatform()!=r.platform()||!e.getExternalAccountId().equals(r.externalAccountId()))throw MarketingAccessService.invalid("Connected account identity is immutable");
        apply(e,r);
        bumpMarketingEpoch();
        return mapper.toResponse(e);
    }
    @Transactional
    public MarketingSocialAccountDTO.Response status(UUID id,boolean active) {
        access.requireAdministrator();
        var e=find(id);
        e.setActive(active);
        reschedule(e);
        bumpMarketingEpoch();
        return mapper.toResponse(e);
    }
    private void bumpMarketingEpoch() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING);
        }
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public MarketingSocialAccountDTO.Verification verify(UUID id) {
        access.requireAdministrator();
        var e=transactions.execute(tx->find(id));
        if(!e.isActive())return new MarketingSocialAccountDTO.Verification("DISABLED",null);
        var provider=providers.find(e.getPlatform()).orElse(null);
        if(provider==null||!provider.available(e.getAccessTokenEncrypted()))return new MarketingSocialAccountDTO.Verification("CREDENTIAL_REQUIRED",
        null);
        try {
            provider.verify(e.getExternalAccountId(),token(e));
            return new MarketingSocialAccountDTO.Verification("VERIFIED",null);
        }
        catch(MarketingMetricProvider.Failure failure) {
            return new MarketingSocialAccountDTO.Verification("FAILED",failure.safeCode());
        }
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public MarketingSocialAccountDTO.InspectTokenResponse verifyToken(MarketingSocialAccountDTO.InspectTokenRequest r) {
        access.requireAdministrator();
        var provider=providers.find(r.platform()).orElse(null);
        if(provider==null||!provider.available(r.accessToken())) {
            return new MarketingSocialAccountDTO.InspectTokenResponse(
                false, "PROVIDER_UNAVAILABLE", "PROVIDER_UNAVAILABLE", null, null, null, List.of());
        }
        if(!limiter.allowDistributed("marketing-provider-verify", access.tenant()+":"+r.platform(),
                Math.max(1, providerQuota), java.time.Duration.ofMinutes(1))) {
            return new MarketingSocialAccountDTO.InspectTokenResponse(
                false, "RATE_LIMITED", "RATE_LIMITED", null, null, null, List.of());
        }
        try {
            var profile = provider.inspectToken(r.externalAccountId(), r.accessToken());
            return new MarketingSocialAccountDTO.InspectTokenResponse(
                true, "VERIFIED", null, profile.externalAccountId(), profile.displayName(),
                profile.avatarUrl(), profile.permissions());
        } catch(MarketingMetricProvider.Failure failure) {
            return new MarketingSocialAccountDTO.InspectTokenResponse(
                false, "FAILED", failure.safeCode(), null, null, null, List.of());
        }
    }
    public MarketingSocialAccount find(UUID id) {
        var e=repository.findByTenantIdAndMarketingSocialAccountId(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        if(!access.administrator()) {
            boolean permitted=e.getMarketingTeamIds().stream().anyMatch(team->{
                try {access.requireTeam(team);return true;}catch(org.springframework.security.access.AccessDeniedException denied){return false;}
            });
            if(!permitted)throw new org.springframework.security.access.AccessDeniedException("Account outside permitted scope");
        }
        return e;
    }
    private void apply(MarketingSocialAccount e,MarketingSocialAccountDTO.CreateRequest r) {
        e.setPlatform(r.platform());
        e.setExternalAccountId(r.externalAccountId());
        e.setDisplayName(r.displayName());
        for(UUID team:r.marketingTeamIds())access.team(team,true);
        e.setMarketingTeamIds(new HashSet<>(r.marketingTeamIds()));
        // Ensure collection-only updates also advance the account's optimistic version.
        e.setUpdatedAt(java.time.LocalDateTime.now());
    }
    private String token(MarketingSocialAccount account) {
        return cipher.decrypt(access.tenant(),account.getMarketingSocialAccountId(),account.getAccessTokenEncrypted());
    }
    @Transactional
    public MarketingSocialAccountDTO.Response token(UUID id,String token) {
        access.requireAdministrator();
        var e=find(id);
        e.setAccessTokenEncrypted(token==null?null:cipher.encrypt(access.tenant(),id,token));
        e.setUpdatedAt(java.time.LocalDateTime.now());
        reschedule(e);
        return mapper.toResponse(e);
    }
    private void reschedule(MarketingSocialAccount e) {
        // Bump content versions so requests already in flight cannot overwrite this schedule.
        var params=new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("tenant",access.tenant())
            .addValue("account",e.getMarketingSocialAccountId()).addValue("enabled",e.isActive()&&e.getAccessTokenEncrypted()!=null);
        jdbc.update("""
            UPDATE marketing.marketing_content SET
              next_sync_at=CASE WHEN :enabled AND published_at > CURRENT_TIMESTAMP - INTERVAL '90 days'
                               THEN CURRENT_TIMESTAMP ELSE NULL END,
              sync_status=CASE WHEN :enabled THEN 'PENDING' ELSE 'UNSUPPORTED' END,
              sync_failure_count=0, last_sync_error=NULL, version=version+1
            WHERE tenant_id=:tenant AND marketing_social_account_id=:account AND status='PUBLISHED'
            """,params);
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public MarketingMetricProvider.ResolvedPost resolve(UUID id,MarketingSocialAccountDTO.ResolveRequest request) {
        var e=transactions.execute(tx->find(id));
        if(!e.isActive())throw MarketingAccessService.invalid("Account is disabled");
        var provider=providers.find(e.getPlatform()).filter(p->p.available(e.getAccessTokenEncrypted())).orElseThrow(()->MarketingAccessService.invalid("Provider or token unavailable"));
        if(!limiter.allowDistributed("marketing-provider",access.tenant()+":"+e.getPlatform(),Math.max(1,providerQuota),java.time.Duration.ofMinutes(1)))
            throw MarketingAccessService.conflict("Provider quota unavailable");
        String url=request.canonicalUrl();
        if(e.getPlatform()==MarketingPlatform.FACEBOOK && FacebookShareUrlResolver.isShare(url)) url=shareUrls.resolve(url);
        var parsed=MarketingContentUrlPolicy.parse(url);
        if(parsed.platform()!=e.getPlatform())throw MarketingAccessService.invalid("Account platform differs");
        String post=request.externalPostId()==null||request.externalPostId().isBlank()?parsed.externalPostId():request.externalPostId();
        if(e.getPlatform()!=MarketingPlatform.INSTAGRAM&&!post.equals(parsed.externalPostId())&&
           !(e.getPlatform()==MarketingPlatform.FACEBOOK&&post.equals(e.getExternalAccountId()+"_"+parsed.externalPostId())))
            throw MarketingAccessService.invalid("Post ID does not match URL");
        try {return provider.resolve(parsed.canonicalUrl(),post,e.getExternalAccountId(),token(e));}
        catch(MarketingMetricProvider.Failure failure){throw MarketingAccessService.invalid("Cannot resolve post: "+failure.safeCode());}
    }
}
