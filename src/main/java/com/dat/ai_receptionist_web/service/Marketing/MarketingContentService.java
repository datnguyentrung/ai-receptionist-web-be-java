package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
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
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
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
        else s=s.and((r,q,b)->b.notEqual(r.get("status"),MarketingContentStatus.DELETED));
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
        MarketingContent entity = access.content(id);
        MarketingContentDTO.Response response = mapper.toResponse(entity);
        return response == null ? null : response.withCapabilities(access.contentCapabilities(entity));
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public MarketingContentDTO.Response create(MarketingContentDTO.CreateRequest request) {
        validatePeople(request);
        var prepared=completeMetadata(request);
        return transactions.execute(tx-> {
            var entity=new MarketingContent();
            apply(entity,prepared.request());
            entity.setThumbnailUrl(prepared.thumbnailUrl());
            repository.saveAndFlush(entity);
            contributors.replace(entity,prepared.request().contributors());
            bumpMarketingEpoch();
            return mapper.toResponse(entity);
        });
    }
    private record Prepared(MarketingContentDTO.CreateRequest request,String thumbnailUrl) {}
    private Prepared completeMetadata(MarketingContentDTO.CreateRequest r) {
        if(r.marketingSocialAccountId()==null) {
            if(r.externalPostId()!=null)throw invalid("A connected account is required for an explicit post ID");
            if(r.title()==null||r.title().isBlank()||r.publishedAt()==null)throw invalid("Provide title and publication date for unconnected posts");
            return new Prepared(r,null);
        }
        var resolved=accounts.resolve(r.marketingSocialAccountId(),new MarketingSocialAccountDTO.ResolveRequest(r.canonicalUrl(),r.externalPostId()));
        String title=r.title()==null||r.title().isBlank()?com.dat.ai_receptionist_web.service.SocialPlatform.PlatformSupport.title(resolved.title()):r.title();
        // Image-only posts may have no caption; provide a stable readable fallback.
        if(title==null||title.isBlank())title="Post "+resolved.externalPostId();
        var published=resolved.publishedAt();
        if(published==null||published.isAfter(java.time.LocalDateTime.now()))throw invalid("Provider publication date is unavailable");
        return new Prepared(new MarketingContentDTO.CreateRequest(resolved.canonicalUrl(),r.contentType(),title,published,r.marketingTeamId(),
            r.marketingSocialAccountId(),r.primaryUserId(),r.contributorUserIds(),r.note(),resolved.externalPostId(),r.primaryPersonId(),r.contributors()),resolved.thumbnailUrl());
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public MarketingContentDTO.Response update(UUID id,MarketingContentDTO.CreateRequest request) {
        validatePeople(request);
        var existing=transactions.execute(tx->access.content(id));
        if(request.externalPostId()!=null&&!request.externalPostId().equals(existing.getExternalPostId()))throw invalid("Post identity is immutable");
        boolean sameAccount=existing.getMarketingSocialAccount()!=null&&Objects.equals(existing.getMarketingSocialAccount().getMarketingSocialAccountId(),request.marketingSocialAccountId());
        var prepared=sameAccount?new Prepared(new MarketingContentDTO.CreateRequest(request.canonicalUrl(),request.contentType(),request.title(),existing.getPublishedAt(),request.marketingTeamId(),request.marketingSocialAccountId(),request.primaryUserId(),request.contributorUserIds(),request.note(),existing.getExternalPostId(),request.primaryPersonId(),request.contributors()),existing.getThumbnailUrl()):completeMetadata(request);
        var r=prepared.request();
        return transactions.execute(tx->{
            var e=repository.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
            access.content(id);
            apply(e,r);
            e.setThumbnailUrl(prepared.thumbnailUrl());
            contributors.replace(e,r.contributors());
            bumpMarketingEpoch();
            return mapper.toResponse(e);
        });
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public MarketingContentDTO.Response patch(UUID id, MarketingContentDTO.PatchRequest r) {
        if (r.title() != null && r.title().length() > MarketingContentDTO.TITLE_MAX_LENGTH) {
            throw invalid("Tiêu đề tối đa 200 ký tự");
        }
        var existing = transactions.execute(tx -> access.content(id));
        String nextRawUrl = r.canonicalUrl() != null && !r.canonicalUrl().isBlank()
                ? r.canonicalUrl().trim()
                : existing.getCanonicalUrl();
        var parsedUrl = MarketingContentUrlPolicy.parse(nextRawUrl);
        boolean urlChanged = !Objects.equals(existing.getCanonicalUrl(), parsedUrl.canonicalUrl())
                || (r.externalPostId() != null && !r.externalPostId().isBlank()
                        && !Objects.equals(existing.getExternalPostId(), r.externalPostId().trim()));

        UUID targetAccountId = r.marketingSocialAccountId() != null
                ? r.marketingSocialAccountId()
                : (existing.getMarketingSocialAccount() != null
                        ? existing.getMarketingSocialAccount().getMarketingSocialAccountId()
                        : null);

        String requestedPostId = r.externalPostId() != null && !r.externalPostId().isBlank()
                ? r.externalPostId().trim()
                : null;
        final var resolvedFinal = (urlChanged && targetAccountId != null)
                ? accounts.resolve(targetAccountId,
                        new MarketingSocialAccountDTO.ResolveRequest(parsedUrl.canonicalUrl(), requestedPostId))
                : null;
        return transactions.execute(tx -> {
            var e = repository.lock(access.tenant(), id).orElseThrow(MarketingAccessService::missing);
            access.content(id);
            if (urlChanged) {
                String finalUrl = resolvedFinal != null ? resolvedFinal.canonicalUrl() : parsedUrl.canonicalUrl();
                var finalParsed = MarketingContentUrlPolicy.parse(finalUrl);
                String finalExternalId = resolvedFinal != null
                        ? resolvedFinal.externalPostId()
                        : (r.externalPostId() != null && !r.externalPostId().isBlank()
                                ? r.externalPostId().trim()
                                : finalParsed.externalPostId());
                if (targetAccountId != null) {
                    var a = e.getMarketingSocialAccount() != null
                            && Objects.equals(e.getMarketingSocialAccount().getMarketingSocialAccountId(), targetAccountId)
                            ? e.getMarketingSocialAccount()
                            : accounts.find(targetAccountId);
                    if (!a.isActive() || a.getPlatform() != finalParsed.platform()) {
                        throw invalid("Account is disabled or platform differs");
                    }
                    if (repository.existsByTenantIdAndMarketingSocialAccount_MarketingSocialAccountIdAndExternalPostIdAndMarketingContentIdNot(
                            access.tenant(), targetAccountId, finalExternalId, id)) {
                        throw conflict("Post already declared for this account");
                    }
                    e.setMarketingSocialAccount(a);
                }
                e.setCanonicalUrl(finalParsed.canonicalUrl());
                e.setExternalPostId(finalExternalId);
                e.setPlatform(finalParsed.platform());
                if (resolvedFinal != null) {
                    if (resolvedFinal.thumbnailUrl() != null) {
                        e.setThumbnailUrl(resolvedFinal.thumbnailUrl());
                    }
                    if (resolvedFinal.publishedAt() != null
                            && !resolvedFinal.publishedAt().isAfter(java.time.LocalDateTime.now())) {
                        e.setPublishedAt(resolvedFinal.publishedAt());
                    }
                }
                e.setSyncStatus(MarketingSyncStatus.PENDING);
                e.setNextSyncAt(null);
            }
            if (r.contentType() != null) {
                e.setContentType(r.contentType());
            }
            if (r.title() != null && !r.title().isBlank()) {
                e.setTitle(r.title().trim());
            } else if (resolvedFinal != null && resolvedFinal.title() != null && !resolvedFinal.title().isBlank() && r.title() == null) {
                String resolvedTitle = com.dat.ai_receptionist_web.service.SocialPlatform.PlatformSupport.title(resolvedFinal.title());
                if (resolvedTitle != null && !resolvedTitle.isBlank()) {
                    e.setTitle(resolvedTitle);
                }
            }
            if (r.note() != null) {
                e.setNote(r.note());
            }
            if (r.marketingTeamId() != null) {
                UUID oldTeam = e.getMarketingTeam() == null ? null : e.getMarketingTeam().getMarketingTeamId();
                if (!Objects.equals(oldTeam, r.marketingTeamId())) {
                    access.requireAdministrator();
                }
                e.setMarketingTeam(access.team(r.marketingTeamId(), true));
            }
            if (r.primaryUserId() != null && r.primaryPersonId() != null) {
                e.setPrimaryUser(access.user(r.primaryUserId()));
                e.setPrimaryPerson(access.person(r.primaryUserId(), r.primaryPersonId()));
            }
            bumpMarketingEpoch();
            return mapper.toResponse(e);
        });
    }

    @Transactional
    public void delete(UUID id) {
        access.content(id);
        var e = repository.lock(access.tenant(), id).orElseThrow(MarketingAccessService::missing);
        e.setStatus(MarketingContentStatus.DELETED);
        e.setNextSyncAt(null);
        bumpMarketingEpoch();
    }

    @Transactional
    public MarketingContentDTO.Response status(UUID id,MarketingContentDTO.StatusRequest r) {
        access.content(id);
        var e=repository.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        e.setStatus(r.status());
        if(r.status()!=MarketingContentStatus.PUBLISHED)e.setNextSyncAt(null);
        bumpMarketingEpoch();
        return mapper.toResponse(e);
    }

    private void bumpMarketingEpoch() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING);
        }
    }
    private void validatePeople(MarketingContentDTO.CreateRequest r) {
        if(r.title()!=null&&r.title().length()>MarketingContentDTO.TITLE_MAX_LENGTH)
            throw invalid("Tiêu đề tối đa 200 ký tự");
        access.person(r.primaryUserId(),r.primaryPersonId());
        if(r.contributorUserIds()!=null && !r.contributorUserIds().isEmpty())
            throw invalid("Send contributors with userId and personId instead of contributorUserIds");
        Set<UUID> ids=new HashSet<>();
        for(var contributor:r.contributors()==null?List.<MarketingContentDTO.Contributor>of():r.contributors()) {
            if(contributor==null || contributor.userId()==null || contributor.personId()==null) throw invalid("Contributor user and person are required");
            if(contributor.personId().equals(r.primaryPersonId())) throw invalid("Primary person cannot be a contributor");
            if(!ids.add(contributor.personId())) throw invalid("Duplicate contributor person");
            access.person(contributor.userId(),contributor.personId());
        }
    }
    private void apply(MarketingContent e,MarketingContentDTO.CreateRequest r) {
        var post=MarketingContentUrlPolicy.parse(r.canonicalUrl());
        if(e.getMarketingContentId()!=null&&(!e.getCanonicalUrl().equals(post.canonicalUrl())||e.getPlatform()!=post.platform()))throw invalid("Post identity is immutable");
        e.setCanonicalUrl(post.canonicalUrl());
        String resolvedId=r.externalPostId()==null?post.externalPostId():r.externalPostId();
        if(e.getMarketingContentId()!=null&&!Objects.equals(e.getExternalPostId(),resolvedId))throw invalid("Post identity is immutable");
        e.setExternalPostId(resolvedId);
        e.setPlatform(post.platform());
        e.setContentType(r.contentType());
        if(r.title()!=null&&!r.title().isBlank())e.setTitle(r.title());
        e.setNote(r.note());
        if(r.publishedAt()!=null)e.setPublishedAt(r.publishedAt());
        e.setPrimaryUser(access.user(r.primaryUserId()));
        e.setPrimaryPerson(access.person(r.primaryUserId(),r.primaryPersonId()));
        UUID oldTeam=e.getMarketingTeam()==null?null:e.getMarketingTeam().getMarketingTeamId();
        if(e.getMarketingContentId()!=null&&!Objects.equals(oldTeam,r.marketingTeamId()))access.requireAdministrator();
        if(r.marketingTeamId()==null)access.requireAdministrator();
        e.setMarketingTeam(access.team(r.marketingTeamId(),true));
        if(r.marketingSocialAccountId()!=null) {
            var a=e.getMarketingSocialAccount()!=null&&Objects.equals(e.getMarketingSocialAccount().getMarketingSocialAccountId(),r.marketingSocialAccountId())?e.getMarketingSocialAccount():accounts.find(r.marketingSocialAccountId());
            if(!a.isActive()||a.getPlatform()!=post.platform())throw invalid("Account is disabled or platform differs");
            boolean sameAssignment=e.getMarketingContentId()!=null&&e.getMarketingSocialAccount()!=null&&
                e.getMarketingSocialAccount().getMarketingSocialAccountId().equals(r.marketingSocialAccountId())&&Objects.equals(oldTeam,r.marketingTeamId());
            if(!sameAssignment&&r.marketingTeamId()!=null&&!a.getMarketingTeamIds().contains(r.marketingTeamId()))throw invalid("Team is not linked to account");
            if(repository.existsByTenantIdAndMarketingSocialAccount_MarketingSocialAccountIdAndExternalPostIdAndMarketingContentIdNot(
                access.tenant(),r.marketingSocialAccountId(),resolvedId,e.getMarketingContentId()==null?new UUID(0,0):e.getMarketingContentId()))throw conflict("Post already declared for this account");
            e.setMarketingSocialAccount(a);
        }
        else e.setMarketingSocialAccount(null);
        if(e.getLastSyncedAt()==null) {
            var account=e.getMarketingSocialAccount();
            boolean supported=account!=null&&providers.stream().anyMatch(p->p.platform()==e.getPlatform()&&p.available(account.getAccessTokenEncrypted()));
            e.setSyncStatus(supported?MarketingSyncStatus.PENDING:MarketingSyncStatus.UNSUPPORTED);
            e.setLastSyncError(supported?null:"PROVIDER_NOT_CONFIGURED");
            e.setNextSyncAt(supported&&MarketingContentSyncService.nextSync(e.getPublishedAt(),java.time.LocalDateTime.now())!=null?java.time.LocalDateTime.now():null);
        }
    }
}
