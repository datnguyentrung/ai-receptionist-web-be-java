package com.dat.ai_receptionist_web.service.Marketing;
import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentContributorDTO;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO.Contributor;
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
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    public List<MarketingContentContributorDTO.Response> list(UUID contentId) {
        access.content(contentId);
        return repository.findAll(spec(contentId)).stream().map(mapper::toResponse).toList();
    }
    @Transactional
    public List<MarketingContentContributorDTO.Response> replace(UUID id,List<Contributor> people) {
        access.content(id);
        var c=contents.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        replace(c,people);
        return list(id);
    }
    @Transactional
    public List<MarketingContentContributorDTO.Response> add(UUID id,List<Contributor> people) {
        access.content(id);
        var c=contents.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        var persons=new ArrayList<>(repository.findAll(spec(id)).stream().map(e->new Selected(e.getUser(),e.getPerson())).toList());
        persons.addAll(validate(people));
        save(c,persons);
        return list(id);
    }
    @Transactional
    public void remove(UUID id,UUID userId) {
        access.content(id);
        var c=contents.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        save(c,repository.findAll(spec(id)).stream().filter(e->!e.getUser().getUserId().equals(userId)).map(e->new Selected(e.getUser(),e.getPerson())).toList());
    }
    public void replace(MarketingContent c,List<Contributor> people) { save(c,validate(people)); }
    private record Selected(User user, Person person) {}
    private List<Selected> validate(List<Contributor> people) {
        if(people==null) return List.of();
        if(people.size()>100)throw invalid("Too many contributors");
        return people.stream().map(p->{
            if(p==null || p.userId()==null || p.personId()==null) throw invalid("Contributor user and person are required");
            return new Selected(access.user(p.userId()),access.person(p.userId(),p.personId()));
        }).toList();
    }
    private void save(MarketingContent c,List<Selected> persons) {
        if(persons.size()>100)throw invalid("Too many contributors");
        Set<UUID> ids=new HashSet<>();
        for(var person:persons) {
            if(person.person().getPersonId().equals(c.getPrimaryPerson().getPersonId()))throw invalid("Primary person cannot be a contributor");
            if(!ids.add(person.person().getPersonId()))throw invalid("Duplicate contributor person");
        }
        repository.deleteAll(repository.findAll(spec(c.getMarketingContentId())));
        repository.flush();
        repository.saveAll(persons.stream().map(person-> {
            var e=new MarketingContentContributor();
            e.setMarketingContent(c);
            e.setPerson(person.person());
            e.setUser(person.user());
            return e;
        }).toList());
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING);
        }
    }
    private Specification<MarketingContentContributor> spec(UUID id) {
        return access.<MarketingContentContributor>scoped().and((r,q,b)->b.equal(r.get("marketingContent").get("marketingContentId"),id));
    }
}
