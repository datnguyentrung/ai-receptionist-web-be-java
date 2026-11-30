package com.dat.ai_receptionist_web.service.Finance;

import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import org.junit.jupiter.api.Test;
import java.util.Set;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

class WalletAccessPolicyTest {
    private final WalletAccessPolicy policy = new WalletAccessPolicy();

    @Test
    void systemAdminCanReadOtherPersonsWalletsAndPerformFinanceActions() {
        var context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null,
                Set.of("SYSTEM_ADMIN"), Set.of());
        assertThat(policy.isFinanceStaff(context)).isTrue();
        assertThatCode(() -> policy.requireFinanceStaff(context)).doesNotThrowAnyException();
        assertThatCode(() -> policy.requireCanReadPersonWallet(context, UUID.randomUUID())).doesNotThrowAnyException();
    }

    @Test
    void ordinaryUsersStillCannotReadAnotherPersonsWalletOrPerformFinanceActions() {
        UUID personId = UUID.randomUUID();
        var context = new AccessContext(UUID.randomUUID(), null, personId, null, Set.of(), Set.of());
        assertThatCode(() -> policy.requireCanReadPersonWallet(context, personId)).doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.requireCanReadPersonWallet(context, UUID.randomUUID())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> policy.requireFinanceStaff(context)).isInstanceOf(ApiException.class);
    }
}
