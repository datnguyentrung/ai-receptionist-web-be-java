package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.*;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO.Contributor;
import com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus;
import com.dat.ai_receptionist_web.enums.Security.UserStatus;
import com.dat.ai_receptionist_web.repository.Core.*;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingContentContributorMapper;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class MarketingContentPeopleTest {
    UUID tenant=UUID.randomUUID(),userId=UUID.randomUUID(),personId=UUID.randomUUID();
    TenantMembershipRepository memberships=mock(TenantMembershipRepository.class);
    UserPersonRepository links=mock(UserPersonRepository.class);
    MarketingAccessService access=new MarketingAccessService(memberships,null,null,null,null,null,links);
    User user=User.builder().userId(userId).status(UserStatus.ACTIVE).build();
    Person person=Person.builder().personId(personId).fullName("Selected profile").build();
    @BeforeEach void setup() {
        TenantContext.setTenantId(tenant);person.setTenantId(tenant);
        var membership=new TenantMembership();membership.setUser(user);membership.setStatus(TenantMembershipStatus.ACTIVE);
        when(memberships.findByTenantIdAndUser_UserId(tenant,userId)).thenReturn(Optional.of(membership));
    }
    @AfterEach void clear(){TenantContext.clear();}
    @Test void validatesTheExactUserPersonAndTenantTuple() {
        when(links.findByTenantIdAndUser_UserIdAndPerson_PersonIdAndActiveTrue(tenant,userId,personId))
            .thenReturn(Optional.of(UserPerson.builder().user(user).person(person).active(true).build()));
        assertThat(access.person(userId,personId)).isSameAs(person);
        assertThatThrownBy(()->access.person(userId,UUID.randomUUID())).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        person.setTenantId(UUID.randomUUID());
        assertThatThrownBy(()->access.person(userId,personId)).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
    @Test void rejectsMissingInactiveOrUnlinkedProfiles() {
        assertThatThrownBy(()->access.person(userId,null)).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        assertThatThrownBy(()->access.person(userId,personId)).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        when(memberships.findByTenantIdAndUser_UserId(tenant,userId)).thenReturn(Optional.empty());
        assertThatThrownBy(()->access.person(userId,personId)).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
    @Test void savesBothContributorAccountAndChosenProfileAndRejectsDuplicates() {
        var mockAccess=mock(MarketingAccessService.class);
        when(mockAccess.<MarketingContentContributor>scoped()).thenReturn(org.springframework.data.jpa.domain.Specification.unrestricted());
        var repository=mock(MarketingContentContributorRepository.class);
        var service=new MarketingContentContributorService(repository,mock(MarketingContentRepository.class),mock(MarketingContentContributorMapper.class),mockAccess);
        when(mockAccess.user(userId)).thenReturn(user);when(mockAccess.person(userId,personId)).thenReturn(person);
        var content=MarketingContent.builder().primaryUser(user).primaryPerson(Person.builder().personId(UUID.randomUUID()).build()).build();
        service.replace(content,List.of(new Contributor(userId,personId)));
        @SuppressWarnings("unchecked") var saved=org.mockito.ArgumentCaptor.forClass((Class<Iterable<MarketingContentContributor>>)(Class<?>)Iterable.class);
        verify(repository).saveAll(saved.capture());
        assertThat(saved.getValue()).singleElement().satisfies(row->{assertThat(row.getUser()).isSameAs(user);assertThat(row.getPerson()).isSameAs(person);});
        clearInvocations(repository);
        assertThatThrownBy(()->service.replace(content,List.of(new Contributor(userId,personId),new Contributor(userId,personId))))
            .isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        verify(repository,never()).saveAll(any());
        content.setPrimaryPerson(person);
        assertThatThrownBy(()->service.replace(content,List.of(new Contributor(userId,personId))))
            .isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
    @Test void entitiesMapBothDatabaseColumns() throws Exception {
        assertThat(MarketingContent.class.getDeclaredField("primaryUser").getAnnotation(jakarta.persistence.JoinColumn.class).name()).isEqualTo("primary_user_id");
        assertThat(MarketingContent.class.getDeclaredField("primaryPerson").getAnnotation(jakarta.persistence.JoinColumn.class).name()).isEqualTo("primary_person_id");
        assertThat(MarketingContentContributor.class.getDeclaredField("user").getAnnotation(jakarta.persistence.JoinColumn.class).name()).isEqualTo("user_id");
        assertThat(MarketingContentContributor.class.getDeclaredField("person").getAnnotation(jakarta.persistence.JoinColumn.class).name()).isEqualTo("person_id");
    }
}
