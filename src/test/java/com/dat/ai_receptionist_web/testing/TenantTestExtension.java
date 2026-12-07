package com.dat.ai_receptionist_web.testing;

import com.dat.ai_receptionist_web.context.TenantContext;
import org.junit.jupiter.api.extension.*;

/** Explicit tenant fixture for unit tests of tenant-scoped services. */
public class TenantTestExtension implements BeforeEachCallback, AfterEachCallback {
    @Override public void beforeEach(ExtensionContext context) {
        TenantContext.setTenantId(TenantContext.DEFAULT_TENANT_ID);
    }
    @Override public void afterEach(ExtensionContext context) { TenantContext.clear(); }
}
