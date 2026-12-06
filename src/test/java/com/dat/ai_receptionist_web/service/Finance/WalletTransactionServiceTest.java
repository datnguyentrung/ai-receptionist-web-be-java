package com.dat.ai_receptionist_web.service.Finance;

import com.dat.ai_receptionist_web.enums.Finance.WalletTransactionDirection;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Security.SystemRoleDefinition;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.mapper.Finance.WalletTransactionMapper;
import com.dat.ai_receptionist_web.repository.Finance.WalletRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletTransactionRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import java.util.Set;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class WalletTransactionServiceTest {
    private final WalletTransactionRepository repository = mock(WalletTransactionRepository.class);
    private final CurrentAccessContextResolver contexts = mock(CurrentAccessContextResolver.class);
    private final WalletTransactionService service = new WalletTransactionService(
            repository, mock(WalletTransactionMapper.class), mock(WalletRepository.class),
            mock(UserRepository.class), contexts, new WalletAccessPolicy());
    private final PageRequest page = PageRequest.of(0, 20);

    @Test
    void financeStaffCanFilterBySelectedPersonAndDirection() {
        UUID personId = UUID.randomUUID();
        context(null, Set.of(SystemRoleDefinition.FINANCE_STAFF.getCode()));
        when(repository.findFiltered(personId, WalletTransactionDirection.CREDIT, page)).thenReturn(Page.empty());
        service.list(personId, WalletTransactionDirection.CREDIT, page);
        verify(repository).findFiltered(personId, WalletTransactionDirection.CREDIT, page);
    }

    @Test
    void guardianWithoutFilterIsRestrictedToActivePerson() {
        UUID personId = UUID.randomUUID();
        context(personId, Set.of());
        when(repository.findFiltered(personId, null, page)).thenReturn(Page.empty());
        service.list(null, null, page);
        verify(repository).findFiltered(personId, null, page);
    }

    @Test
    void guardianCannotReadAnotherPersonsTransactions() {
        context(UUID.randomUUID(), Set.of());
        assertThatThrownBy(() -> service.list(UUID.randomUUID(), null, page)).isInstanceOf(ApiException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void missingActivePersonCannotFallBackToAllWallets() {
        context(null, Set.of());
        assertThatThrownBy(() -> service.list(null, null, page)).isInstanceOf(ApiException.class);
        verifyNoInteractions(repository);
    }

    private void context(UUID personId, Set<String> roles) {
        when(contexts.current()).thenReturn(new AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), personId, RelationshipType.GUARDIAN, roles, Set.of()));
    }
}
