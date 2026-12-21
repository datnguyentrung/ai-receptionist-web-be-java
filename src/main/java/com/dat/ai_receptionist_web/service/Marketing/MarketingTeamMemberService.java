package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamMemberDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingTeamMemberMapper;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import java.time.*;
import java.util.*;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.*;
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class MarketingTeamMemberService {
    private final MarketingTeamMemberRepository repository;
    private final MarketingTeamRepository teams;
    private final MarketingTeamMemberMapper mapper;
    private final MarketingAccessService access;
    private final UserPersonRepository userPersons;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    public PageResponse<MarketingTeamMemberDTO.Response> list(UUID teamId,UUID userId,boolean history,Pageable page) {
        Specification<MarketingTeamMember> s=access.scoped();
        if(teamId!=null) {
            access.team(teamId,false);
            s=s.and((r,q,b)->b.equal(r.get("marketingTeam").get("marketingTeamId"),teamId));
        }
        if(userId!=null) {
            access.historicalUser(userId);
            s=s.and((r,q,b)->b.equal(r.get("user").get("userId"),userId));
        }
        if(!history)s=s.and((r,q,b)->b.isNull(r.get("leftAt")));
        return PageResponse.of(repository.findAll(s,access.page(page,Set.of("joinedAt","leftAt","role"))),mapper::toResponse);
    }
    @Transactional
    public MarketingTeamMemberDTO.Response add(UUID teamId,MarketingTeamMemberDTO.CreateRequest r) {
        teams.lock(access.tenant(),teamId).orElseThrow(MarketingAccessService::missing);
        var team=access.team(teamId,true);
        var user=access.user(r.userId());
        var person=userPersons.findByTenantIdAndUser_UserIdAndPerson_PersonIdAndActiveTrue(access.tenant(),r.userId(),r.personId())
                .map(UserPerson::getPerson)
                .orElseThrow(()->invalid("Person does not belong to user"));
        if(repository.existsByTenantIdAndMarketingTeam_MarketingTeamIdAndUser_UserIdAndLeftAtIsNull(access.tenant(),teamId,
        r.userId()))throw conflict("Membership already active");
        if(r.role()==MarketingTeamMemberRole.LEADER && active(teamId).stream().anyMatch(m->m.getRole()==MarketingTeamMemberRole.LEADER))throw conflict("Use leader transfer");
        var e=new MarketingTeamMember();
        e.setMarketingTeam(team);
        e.setUser(user);
        e.setPerson(person);
        e.setRole(r.role());
        e.setJoinedAt(LocalDateTime.now());
        MarketingTeamMember saved = repository.save(e);
        bumpMarketingEpoch();
        return mapper.toResponse(saved);
    }
    @Transactional
    public MarketingTeamMemberDTO.Response role(UUID teamId,UUID memberId,MarketingTeamMemberRole role) {
        teams.lock(access.tenant(),teamId).orElseThrow(MarketingAccessService::missing);
        var e=member(teamId,memberId);
        if(role==MarketingTeamMemberRole.LEADER&&active(teamId).stream().anyMatch(m->m.getRole()==role&&!m.getMarketingTeamMemberId().equals(memberId)))throw conflict("Use leader transfer");
        e.setRole(role);
        bumpMarketingEpoch();
        return mapper.toResponse(e);
    }
    @Transactional
    public void leader(UUID teamId,UUID userId) {
        access.team(teamId,true);
        teams.lock(access.tenant(),teamId).orElseThrow(MarketingAccessService::missing);
        access.team(teamId,true);
        access.user(userId);
        var rows=active(teamId);
        var next=rows.stream().filter(m->m.getUser().getUserId().equals(userId)).findFirst().orElseThrow(()->invalid("Leader must be an active team member"));
        rows.stream().filter(m->m.getRole()==MarketingTeamMemberRole.LEADER).forEach(m->m.setRole(MarketingTeamMemberRole.MEMBER));
        repository.flush();
        next.setRole(MarketingTeamMemberRole.LEADER);
        bumpMarketingEpoch();
    }
    @Transactional
    public void leave(UUID teamId,UUID memberId) {
        teams.lock(access.tenant(),teamId).orElseThrow(MarketingAccessService::missing);
        var e=member(teamId,memberId);
        e.setLeftAt(LocalDateTime.now().isAfter(e.getJoinedAt())?LocalDateTime.now():e.getJoinedAt().plusNanos(1000));
        bumpMarketingEpoch();
    }
    private void bumpMarketingEpoch() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING);
        }
    }
    private MarketingTeamMember member(UUID teamId,UUID id) {
        access.team(teamId,false);
        var e=repository.findByTenantIdAndMarketingTeamMemberId(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
        if(!e.getMarketingTeam().getMarketingTeamId().equals(teamId)||e.getLeftAt()!=null)throw missing();
        return e;
    }
    private List<MarketingTeamMember> active(UUID teamId) {
        return repository.findByTenantIdAndMarketingTeam_MarketingTeamIdAndLeftAtIsNull(access.tenant(),teamId);
    }
}
