package com.dat.ai_receptionist_web.service.Marketing;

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
    private final List<MarketingMetricProvider> providers;
    public PageResponse<MarketingSocialAccountDTO.Response> list(String keyword,MarketingPlatform platform,UUID teamId,
    Boolean active,Pageable page) {
        Specification<MarketingSocialAccount> s=access.scoped();
        if(keyword!=null)s=s.and((r,q,b)->b.like(b.lower(r.get("displayName")),"%"+keyword.toLowerCase(Locale.ROOT)+"%"));
        if(platform!=null)s=s.and((r,q,b)->b.equal(r.get("platform"),platform));
        if(teamId!=null)s=s.and((r,q,b)->b.equal(r.get("marketingTeam").get("marketingTeamId"),teamId));
        if(active!=null)s=s.and((r,q,b)->b.equal(r.get("active"),active));
        return PageResponse.of(repository.findAll(s,access.page(page,Set.of("displayName","platform","createdAt"))),mapper::toResponse);
    }
    public MarketingSocialAccountDTO.Response get(UUID id) {
        return mapper.toResponse(find(id));
    }
    @Transactional
    public MarketingSocialAccountDTO.Response create(MarketingSocialAccountDTO.CreateRequest r) {
        var e=new MarketingSocialAccount();
        apply(e,r);
        return mapper.toResponse(repository.save(e));
    }
    @Transactional
    public MarketingSocialAccountDTO.Response update(UUID id,MarketingSocialAccountDTO.CreateRequest r) {
        var e=find(id);
        if(e.getPlatform()!=r.platform()||!e.getExternalAccountId().equals(r.externalAccountId()))throw MarketingAccessService.invalid("Connected account identity is immutable");
        apply(e,r);
        return mapper.toResponse(e);
    }
    @Transactional
    public MarketingSocialAccountDTO.Response status(UUID id,boolean active) {
        var e=find(id);
        e.setActive(active);
        return mapper.toResponse(e);
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public MarketingSocialAccountDTO.Verification verify(UUID id) {
        var e=find(id);
        if(!e.isActive())return new MarketingSocialAccountDTO.Verification("DISABLED",null);
        var provider=providers.stream().filter(p->p.platform()==e.getPlatform()).findFirst().orElse(null);
        if(provider==null||!provider.available(e.getCredentialRef()))return new MarketingSocialAccountDTO.Verification("CREDENTIAL_REQUIRED",
        null);
        try {
            provider.verify(e.getExternalAccountId(),e.getCredentialRef());
            return new MarketingSocialAccountDTO.Verification("VERIFIED",null);
        }
        catch(MarketingMetricProvider.Failure failure) {
            return new MarketingSocialAccountDTO.Verification("FAILED",failure.safeCode());
        }
    }
    public MarketingSocialAccount find(UUID id) {
        var e=repository.findByTenantIdAndMarketingSocialAccountId(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        if(e.getMarketingTeam()!=null)access.requireTeam(e.getMarketingTeam().getMarketingTeamId());
        return e;
    }
    private void apply(MarketingSocialAccount e,MarketingSocialAccountDTO.CreateRequest r) {
        e.setPlatform(r.platform());
        e.setExternalAccountId(r.externalAccountId());
        e.setDisplayName(r.displayName());
        e.setMarketingTeam(access.team(r.marketingTeamId(),true));
        if(r.credentialAlias()!=null)e.setCredentialRef(r.credentialAlias());
    }
}
