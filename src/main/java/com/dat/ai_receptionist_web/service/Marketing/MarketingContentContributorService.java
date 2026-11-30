package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentContributorDTO;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingContentContributorMapper;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.domain.Specification;
import java.util.*;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.*;
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class MarketingContentContributorService {
    private final MarketingContentContributorRepository repository;
    private final MarketingContentRepository contents;
    private final MarketingContentContributorMapper mapper;
    private final MarketingAccessService access;
    public List<MarketingContentContributorDTO.Response> list(UUID contentId) {
        access.content(contentId);
        return repository.findAll(spec(contentId)).stream().map(mapper::toResponse).toList();
    }
    @Transactional
    public List<MarketingContentContributorDTO.Response> replace(UUID id,Set<UUID> users) {
        access.content(id);
        var c=contents.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        replace(c,users);
        return list(id);
    }
    @Transactional
    public List<MarketingContentContributorDTO.Response> add(UUID id,Set<UUID> users) {
        access.content(id);
        var c=contents.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        var ids=new HashSet<UUID>();
        repository.findAll(spec(id)).forEach(e->ids.add(e.getUser().getUserId()));
        if(users.stream().anyMatch(ids::contains))throw conflict("Contributor already exists");
        ids.addAll(users);
        replace(c,ids);
        return list(id);
    }
    @Transactional
    public void remove(UUID id,UUID userId) {
        access.content(id);
        var c=contents.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        var ids=new HashSet<UUID>();
        repository.findAll(spec(id)).forEach(e->ids.add(e.getUser().getUserId()));
        ids.remove(userId);
        replace(c,ids);
    }
    public void replace(MarketingContent c,Set<UUID> users) {
        var ids=users==null?Set.<UUID>of():users;
        if(ids.size()>100)throw invalid("Too many contributors");
        if(ids.contains(c.getPrimaryUser().getUserId()))throw invalid("Primary user cannot be a contributor");
        var members=ids.stream().map(access::user).toList();
        repository.deleteAll(repository.findAll(spec(c.getMarketingContentId())));
        repository.flush();
        repository.saveAll(members.stream().map(u-> {
            var e=new MarketingContentContributor();
            e.setMarketingContent(c);
            e.setUser(u);
            return e;
        }).toList());
    }
    private Specification<MarketingContentContributor> spec(UUID id) {
        return access.<MarketingContentContributor>scoped().and((r,q,b)->b.equal(r.get("marketingContent").get("marketingContentId"),
        id));
    }
}
