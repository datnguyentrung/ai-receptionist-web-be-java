package com.dat.ai_receptionist_web.schema;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingSocialAccount;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** Real Hibernate persist/flush/commit regression; no application database or credentials. */
class MarketingSocialAccountPersistenceTest {
    @Test void generatedIdAndTenantRemainStableAcrossCollectionAndTokenWrites() {
        var registry=new StandardServiceRegistryBuilder()
            .applySetting("hibernate.connection.driver_class","org.h2.Driver")
            .applySetting("hibernate.connection.url","jdbc:h2:mem:marketing_"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1")
            .applySetting("hibernate.hbm2ddl.auto","create-drop")
            .applySetting("hibernate.hbm2ddl.create_namespaces",true).build();
        UUID tenant=UUID.randomUUID(),teamA=UUID.randomUUID(),teamB=UUID.randomUUID();
        TenantContext.setTenantId(tenant);
        try(var factory=new MetadataSources(registry).addAnnotatedClass(MarketingSocialAccount.class).buildMetadata().buildSessionFactory()) {
            UUID id;
            try(var session=factory.openSession()) {
                var tx=session.beginTransaction();
                var account=MarketingSocialAccount.builder().platform(MarketingPlatform.FACEBOOK)
                    .externalAccountId("123").displayName("Page").marketingTeamIds(new HashSet<>(Set.of(teamA,teamB)))
                    .createdAt(LocalDateTime.now()).updatedAt(LocalDateTime.now()).build();
                session.persist(account);
                session.flush();
                id=account.getMarketingSocialAccountId();
                assertThat(id).isNotNull().isNotEqualTo(tenant);
                assertThat(account.getTenantId()).isEqualTo(tenant);
                account.setAccessTokenEncrypted("test-envelope");
                session.flush();
                assertThat(account.getMarketingSocialAccountId()).isEqualTo(id);
                tx.commit();
            }
            try(var session=factory.openSession()) {
                var tx=session.beginTransaction();
                var loaded=session.find(MarketingSocialAccount.class,id);
                assertThat(loaded.getTenantId()).isEqualTo(tenant);
                assertThat(loaded.getMarketingTeamIds()).containsExactlyInAnyOrder(teamA,teamB);
                loaded.getMarketingTeamIds().remove(teamA);
                session.flush();
                assertThat(loaded.getMarketingSocialAccountId()).isEqualTo(id);
                tx.commit();
            }
        } finally {
            TenantContext.clear();StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
