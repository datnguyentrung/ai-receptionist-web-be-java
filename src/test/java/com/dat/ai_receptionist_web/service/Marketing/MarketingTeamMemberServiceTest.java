package com.dat.ai_receptionist_web.service.Marketing;

import org.junit.jupiter.api.Test;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamMemberDTO;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingTeamMemberMapper;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import java.util.*;
import java.time.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class MarketingTeamMemberServiceTest {
    private final MarketingTeamMemberRepository members=mock(MarketingTeamMemberRepository.class);
    private final MarketingTeamRepository teams=mock(MarketingTeamRepository.class);
    private final MarketingAccessService access=mock(MarketingAccessService.class);
    private final UserPersonRepository userPersons=mock(UserPersonRepository.class);
    private final MarketingTeamMemberService service=new MarketingTeamMemberService(members,teams,mock(MarketingTeamMemberMapper.class),
    access,userPersons);
    private final UUID tenant=UUID.randomUUID(),team=UUID.randomUUID(),user=UUID.randomUUID(),person=UUID.randomUUID();
    private void setup() {
        when(access.tenant()).thenReturn(tenant);
        when(teams.lock(tenant,team)).thenReturn(Optional.of(new MarketingTeam()));
        when(access.team(team,true)).thenReturn(new MarketingTeam());
        when(access.user(user)).thenReturn(User.builder().userId(user).build());
        when(userPersons.findByTenantIdAndUser_UserIdAndPerson_PersonIdAndActiveTrue(tenant,user,person))
                .thenReturn(Optional.of(UserPerson.builder().person(Person.builder().personId(person).build()).build()));
    }
    @Test void duplicateActiveMembershipIsRejected()
    {
        setup();
        when(members.existsByTenantIdAndMarketingTeam_MarketingTeamIdAndUser_UserIdAndLeftAtIsNull(tenant,team,user)).thenReturn(true);
        assertThatThrownBy(()->service.add(team,new MarketingTeamMemberDTO.CreateRequest(user,person,MarketingTeamMemberRole.MEMBER))).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        verify(members,never()).save(any());
    }
    @Test void personNotBelongingToUserIsRejected()
    {
        setup();
        UUID otherPerson=UUID.randomUUID();
        when(userPersons.findByTenantIdAndUser_UserIdAndPerson_PersonIdAndActiveTrue(tenant,user,otherPerson)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.add(team,new MarketingTeamMemberDTO.CreateRequest(user,otherPerson,MarketingTeamMemberRole.MEMBER))).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        verify(members,never()).save(any());
    }
    @Test void transferDemotesOldLeaderBeforePromotion()
    {
        setup();
        var old=MarketingTeamMember.builder().user(User.builder().userId(UUID.randomUUID()).build()).role(MarketingTeamMemberRole.LEADER).build();
        var next=MarketingTeamMember.builder().user(User.builder().userId(user).build()).role(MarketingTeamMemberRole.MEMBER).build();
        when(members.findByTenantIdAndMarketingTeam_MarketingTeamIdAndLeftAtIsNull(tenant,team)).thenReturn(List.of(old,
        next));
        doAnswer(i-> {
            assertThat(old.getRole()).isEqualTo(MarketingTeamMemberRole.MEMBER);
            assertThat(next.getRole()).isEqualTo(MarketingTeamMemberRole.MEMBER);
            return null;
        }).when(members).flush();
        service.leader(team,user);
        assertThat(next.getRole()).isEqualTo(MarketingTeamMemberRole.LEADER);
    }
    @Test void leaveRetainsMembershipHistory()
    {
        setup();
        var id=UUID.randomUUID();
        var t=MarketingTeam.builder().marketingTeamId(team).build();
        var joined=LocalDateTime.now().minusDays(10);
        var row=MarketingTeamMember.builder().marketingTeam(t).joinedAt(joined).build();
        when(members.findByTenantIdAndMarketingTeamMemberId(tenant,id)).thenReturn(Optional.of(row));
        service.leave(team,id);
        assertThat(row.getJoinedAt()).isEqualTo(joined);
        assertThat(row.getLeftAt()).isAfter(joined);
        verify(members,never()).delete(any(MarketingTeamMember.class));
    }
}
