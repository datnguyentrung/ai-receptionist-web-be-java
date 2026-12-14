package com.dat.ai_receptionist_web.controller.Crm;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Crm.LeadDTO;
import com.dat.ai_receptionist_web.service.Crm.LeadService;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TbotLeadControllerTest {
    private final UUID tenant=UUID.randomUUID();
    private final LeadService service=mock(LeadService.class);
    private final TbotLeadController controller=new TbotLeadController(service);
    @BeforeEach void setup(){TenantContext.setTenantId(tenant);ReflectionTestUtils.setField(controller,"internalToken","service-secret");}
    @AfterEach void clear(){TenantContext.clear();}
    @Test void rejectsUntrustedTokenOrWrongTenantWithoutCallingService(){
        assertThatThrownBy(()->controller.create(null,"wrong",tenant)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->controller.create(null,"service-secret",UUID.randomUUID())).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service);
    }
    @Test void trustedRequestReturnsOnlyMinimalReceipt() throws Exception {
        var lead=mock(LeadDTO.Response.class);var id=UUID.randomUUID();
        when(lead.leadId()).thenReturn(id);
        when(service.createFromTbot(null)).thenReturn(lead);
        assertThat(controller.create(null,"service-secret",tenant).leadId()).isEqualTo(id);
        var method=TbotLeadController.class.getMethod("create",LeadDTO.TbotCreateRequest.class,String.class,UUID.class);
        assertThat(method.getAnnotation(PreAuthorize.class).value()).isEqualTo("isAuthenticated()");
    }
}
