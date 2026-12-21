package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingTeam;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingTeamMapper;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingTeamRepository;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTeamStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import java.util.*;
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class MarketingTeamService {
    private final MarketingTeamRepository repository;
    private final MarketingTeamMapper mapper;
    private final MarketingAccessService access;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    public PageResponse<MarketingTeamDTO.Response> list(String keyword, MarketingTeamStatus status, Pageable page) {
        Specification<MarketingTeam> s=access.scoped();
        if(keyword!=null&&!keyword.isBlank())s=s.and((r,q,b)->b.like(b.lower(r.get("name")),"%"+keyword.toLowerCase(Locale.ROOT)+"%"));
        if(status!=null)s=s.and((r,q,b)->b.equal(r.get("status"),status));
        return PageResponse.of(repository.findAll(s,access.page(page,Set.of("name","createdAt","status"))),mapper::toResponse);
    }
    public MarketingTeamDTO.Response get(UUID id) {
        MarketingTeam entity = access.team(id,false);
        MarketingTeamDTO.Response response = mapper.toResponse(entity);
        return response == null ? null : response.withCapabilities(access.teamCapabilities(entity));
    }
    @Transactional
    public MarketingTeamDTO.Response create(MarketingTeamDTO.CreateRequest r) {
        access.requireAdministrator();
        var e=new MarketingTeam();
        e.setName(r.name().trim());
        e.setDescription(r.description());
        MarketingTeam saved = repository.save(e);
        bumpMarketingEpoch();
        return mapper.toResponse(saved);
    }
    @Transactional
    public MarketingTeamDTO.Response update(UUID id,MarketingTeamDTO.CreateRequest r) {
        var e=access.team(id,false);
        e.setName(r.name().trim());
        e.setDescription(r.description());
        bumpMarketingEpoch();
        return mapper.toResponse(e);
    }
    @Transactional
    public MarketingTeamDTO.Response status(UUID id,MarketingTeamDTO.StatusRequest r) {
        var e=access.team(id,false);
        e.setStatus(r.status());
        bumpMarketingEpoch();
        return mapper.toResponse(e);
    }
    private void bumpMarketingEpoch() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING);
        }
    }
}
