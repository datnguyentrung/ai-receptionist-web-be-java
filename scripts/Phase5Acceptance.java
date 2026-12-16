import com.dat.ai_receptionist_web.AIReceptionistWebApplication;
import com.dat.ai_receptionist_web.context.TenantContext;

public class Phase5Acceptance {
    public static void main(String[] args) {
        if (!"jdbc:postgresql://127.0.0.1:55436/taeklink_v7_test_phase5".equals(System.getenv("SPRING_DATASOURCE_URL")))
            throw new IllegalStateException("Acceptance database required");
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        var app = new org.springframework.boot.SpringApplication(AIReceptionistWebApplication.class);
        app.addInitializers(ctx -> ctx.addBeanFactoryPostProcessor(factory -> {
            var registry = (org.springframework.beans.factory.support.BeanDefinitionRegistry) factory;
            // Fixtures supply user and position records. These unrelated startup synchronizers
            // assume ownership of global roles and legacy position IDs.
            for (String bean : java.util.List.of("systemPositionSynchronizer", "systemUserSynchronizer")) {
                if (registry.containsBeanDefinition(bean)) registry.removeBeanDefinition(bean);
            }
        }));
        TenantContext.runWithTenant(TenantContext.DEFAULT_TENANT_ID, () -> { app.run(args); });
    }
}
