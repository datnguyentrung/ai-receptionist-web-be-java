package com.dat.ai_receptionist_web.service.Marketing;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.mapper.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.*;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.service.Security.RateLimitingService;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.access.AccessDeniedException;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class MarketingSharedAccountTest {
 private final UUID tenant=UUID.randomUUID(),id=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID();
 private final MarketingSocialAccountRepository repository=mock(MarketingSocialAccountRepository.class);
 private final MarketingAccessService access=mock(MarketingAccessService.class);
 private final MarketingSocialAccountMapper mapper=mock(MarketingSocialAccountMapper.class);
 private final MarketingTokenCipher cipher=mock(MarketingTokenCipher.class);
 private final MarketingSocialAccountService service=new MarketingSocialAccountService(repository,mapper,access,new com.dat.ai_receptionist_web.service.SocialPlatform.SocialPlatformRegistry(List.of()),cipher,mock(FacebookShareUrlResolver.class),mock(TransactionTemplate.class),mock(NamedParameterJdbcTemplate.class),mock(RateLimitingService.class));
 @BeforeEach void setup(){when(access.tenant()).thenReturn(tenant);}
 private MarketingSocialAccount account(Set<UUID> teams){var e=MarketingSocialAccount.builder().marketingSocialAccountId(id).marketingTeamIds(teams).build();when(repository.findByTenantIdAndMarketingSocialAccountId(tenant,id)).thenReturn(Optional.of(e));return e;}
 @Test void membershipInAnyLinkedTeamPermitsRead(){var e=account(Set.of(a,b));doThrow(new AccessDeniedException("Denied")).when(access).requireTeam(a);assertThat(service.find(id)).isSameAs(e);}
 @Test void unrelatedAndUnassignedAccountsAreDenied(){account(Set.of(a));doThrow(new AccessDeniedException("Denied")).when(access).requireTeam(a);assertThatThrownBy(()->service.find(id)).isInstanceOf(AccessDeniedException.class);account(Set.of());assertThatThrownBy(()->service.find(id)).isInstanceOf(AccessDeniedException.class);}
 @Test void adminCanReadAnUnassignedAccount(){var e=account(Set.of());when(access.administrator()).thenReturn(true);assertThat(service.find(id)).isSameAs(e);}
 @Test void memberCannotReplaceTokenOrChangeAssignments(){doThrow(new AccessDeniedException("Denied")).when(access).requireAdministrator();assertThatThrownBy(()->service.token(id,"secret")).isInstanceOf(AccessDeniedException.class);assertThatThrownBy(()->service.update(id,new MarketingSocialAccountDTO.CreateRequest(MarketingPlatform.FACEBOOK,"123","Page",Set.of(a),null))).isInstanceOf(AccessDeniedException.class);verifyNoInteractions(cipher,repository);}
}
