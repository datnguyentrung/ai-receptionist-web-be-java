package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.*;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingContentMapper;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import java.util.*;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.*;
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class MarketingContentService {
    private final MarketingContentRepository repository;
    private final MarketingContentMapper mapper;
    private final MarketingAccessService access;
    private final List<MarketingMetricProvider> providers;
    private final org.springframework.transaction.support.TransactionTemplate transactions;
    private final com.dat.ai_receptionist_web.service.Security.RateLimitingService limiter;
    @org.springframework.beans.factory.annotation.Value("${marketing.sync.provider-requests-per-minute:20}")
    private int providerQuota=20;
    private final MarketingSocialAccountService accounts;
    private final MarketingContentContributorService contributors;
    public PageResponse<MarketingContentDTO.Response> list(MarketingContentFilter f,Pageable page) {
        return query(f,page,false);
    }
    public PageResponse<MarketingContentDTO.Response> ranking(MarketingContentFilter f,Pageable page) {
        return query(f,page.getSort().isSorted()?page:org.springframework.data.domain.PageRequest.of(page.getPageNumber(),
        page.getPageSize(),org.springframework.data.domain.Sort.by("viewCount").descending()),true);
    }
    private PageResponse<MarketingContentDTO.Response> query(MarketingContentFilter f,Pageable page,boolean ranking) {
        Specification<MarketingContent> s=access.scoped();
        if(ranking)s=s.and((r,q,b)->b.isNotNull(r.get("viewCount")));
        if(f.keyword()!=null)s=s.and((r,q,b)->b.like(b.lower(r.get("title")),"%"+f.keyword().toLowerCase(Locale.ROOT)+"%"));
        if(f.platform()!=null)s=s.and((r,q,b)->b.equal(r.get("platform"),f.platform()));
        if(f.contentType()!=null)s=s.and((r,q,b)->b.equal(r.get("contentType"),f.contentType()));
        if(f.status()!=null)s=s.and((r,q,b)->b.equal(r.get("status"),f.status()));
        if(f.syncStatus()!=null)s=s.and((r,q,b)->b.equal(r.get("syncStatus"),f.syncStatus()));
        if(f.teamId()!=null)s=s.and((r,q,b)->b.equal(r.get("marketingTeam").get("marketingTeamId"),f.teamId()));
        if(f.primaryUserId()!=null)s=s.and((r,q,b)->b.equal(r.get("primaryUser").get("userId"),f.primaryUserId()));
        if(f.socialAccountId()!=null)s=s.and((r,q,b)->b.equal(r.get("marketingSocialAccount").get("marketingSocialAccountId"),
        f.socialAccountId()));
        if(f.fromDate()!=null)s=s.and((r,q,b)->b.greaterThanOrEqualTo(r.get("publishedAt"),f.fromDate()));
        if(f.toDate()!=null)s=s.and((r,q,b)->b.lessThan(r.get("publishedAt"),f.toDate()));
        if(f.contributorUserId()!=null)s=s.and((r,q,b)-> {
            var sq=q.subquery(UUID.class);
            var x=sq.from(MarketingContentContributor.class);
            sq.select(x.get("marketingContent").get("marketingContentId")).where(b.equal(x.get("tenantId"),access.tenant()),
            b.equal(x.get("user").get("userId"),f.contributorUserId()));
            return r.get("marketingContentId").in(sq);
        });
        return PageResponse.of(repository.findAll(s,access.page(page,Set.of("publishedAt","viewCount","likeCount","commentCount",
        "shareCount","reachCount","createdAt"))),mapper::toResponse);
    }
    public MarketingContentDTO.Response get(UUID id) {
        return mapper.toResponse(access.content(id));
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public MarketingContentDTO.Response create(MarketingContentDTO.CreateRequest request) {
        var prepared=completeMetadata(request);
        return transactions.execute(tx-> {
            var entity=new MarketingContent();
            apply(entity,prepared);
            repository.saveAndFlush(entity);
            contributors.replace(entity,prepared.contributorUserIds());
            return mapper.toResponse(entity);
        });
    }
    private MarketingContentDTO.CreateRequest completeMetadata(MarketingContentDTO.CreateRequest r) {
        if(r.title()!=null&&!r.title().isBlank()&&r.publishedAt()!=null)return r;
        if(r.marketingSocialAccountId()==null)throw invalid("Provide confirmed title and publishedAt when no provider account is connected");
        var post=MarketingContentUrlPolicy.parse(r.canonicalUrl());
        var account=accounts.find(r.marketingSocialAccountId());
        if(!account.isActive()||account.getPlatform()!=post.platform())throw invalid("Account is disabled or platform differs");
        var provider=providers.stream().filter(p->p.platform()==post.platform()&&p.available(account.getCredentialRef())).findFirst().orElseThrow(()->invalid("Provider credential is unavailable; provide confirmed title and publishedAt"));
        if(!limiter.allowDistributed("marketing-provider",access.tenant()+":"+post.platform(),Math.max(1,providerQuota),
        java.time.Duration.ofMinutes(1)))throw conflict("Provider quota unavailable; retry later or provide confirmed metadata");
        MarketingMetricProvider.Metadata metadata;
        try {
            metadata=provider.metadata(post.externalPostId(),account.getExternalAccountId(),account.getCredentialRef());
        }
        catch(MarketingMetricProvider.Failure failure) {
            throw invalid("Cannot resolve metadata: "+failure.safeCode()+"; provide confirmed title and publishedAt");
        }
        String title=r.title()==null||r.title().isBlank()?metadata==null?null:metadata.title():r.title();
        var published=r.publishedAt()==null?metadata==null?null:metadata.publishedAt():r.publishedAt();
        if(title==null||title.isBlank()||published==null||published.isAfter(java.time.LocalDateTime.now()))throw invalid("Provider metadata is incomplete; provide confirmed title and publishedAt");
        return new MarketingContentDTO.CreateRequest(r.canonicalUrl(),r.contentType(),title,published,r.marketingTeamId(),
        r.marketingSocialAccountId(),r.primaryUserId(),r.contributorUserIds(),r.note());
    }
    @Transactional
    public MarketingContentDTO.Response update(UUID id,MarketingContentDTO.CreateRequest r) {
        access.content(id);
        var e=repository.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        apply(e,r);
        contributors.replace(e,r.contributorUserIds());
        return mapper.toResponse(e);
    }
    @Transactional
    public MarketingContentDTO.Response status(UUID id,MarketingContentDTO.StatusRequest r) {
        access.content(id);
        var e=repository.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        e.setStatus(r.status());
        if(r.status()!=MarketingContentStatus.PUBLISHED)e.setNextSyncAt(null);
        return mapper.toResponse(e);
    }
    private void apply(MarketingContent e,MarketingContentDTO.CreateRequest r) {
        var post=MarketingContentUrlPolicy.parse(r.canonicalUrl());
        if(e.getMarketingContentId()!=null&&(!e.getCanonicalUrl().equals(post.canonicalUrl())||e.getPlatform()!=post.platform()))throw invalid("Post identity is immutable");
        e.setCanonicalUrl(post.canonicalUrl());
        e.setExternalPostId(post.externalPostId());
        e.setPlatform(post.platform());
        e.setContentType(r.contentType());
        if(r.title()!=null&&!r.title().isBlank())e.setTitle(r.title());
        e.setNote(r.note());
        if(r.publishedAt()!=null)e.setPublishedAt(r.publishedAt());
        e.setPrimaryUser(access.user(r.primaryUserId()));
        e.setMarketingTeam(access.team(r.marketingTeamId(),true));
        if(r.marketingSocialAccountId()!=null) {
            var a=accounts.find(r.marketingSocialAccountId());
            if(!a.isActive()||a.getPlatform()!=post.platform())throw invalid("Account is disabled or platform differs");
            if(a.getMarketingTeam()!=null&&(e.getMarketingTeam()==null||!a.getMarketingTeam().getMarketingTeamId().equals(r.marketingTeamId())))throw invalid("Account team differs");
            e.setMarketingSocialAccount(a);
        }
        else e.setMarketingSocialAccount(null);
        if(e.getLastSyncedAt()==null) {
            var account=e.getMarketingSocialAccount();
            boolean supported=(e.getPlatform()!=MarketingPlatform.FACEBOOK||e.getCanonicalUrl().contains("/posts/"))&&account!=null&&providers.stream().anyMatch(p->p.platform()==e.getPlatform()&&p.available(account.getCredentialRef()));
            e.setSyncStatus(supported?MarketingSyncStatus.PENDING:MarketingSyncStatus.UNSUPPORTED);
            e.setLastSyncError(supported?null:"PROVIDER_NOT_CONFIGURED");
            e.setNextSyncAt(supported?MarketingContentSyncService.nextSync(e.getPublishedAt(),java.time.LocalDateTime.now()):null);
        }
    }
}
