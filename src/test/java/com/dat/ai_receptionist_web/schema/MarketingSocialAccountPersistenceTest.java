package com.dat.ai_receptionist_web.schema;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingSocialAccount;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** Real Hibernate persist/flush/commit regression; no application database or credentials. */
class MarketingSocialAccountPersistenceTest {
    @ParameterizedTest
    @ValueSource(booleans = {false,true})
    void generatedIdAndTenantRemainStableAcrossCollectionAndTokenWrites(boolean initiallyLinked) {
        var registry=new StandardServiceRegistryBuilder()
            .applySetting("hibernate.connection.driver_class","org.h2.Driver")
            .applySetting("hibernate.connection.url","jdbc:h2:mem:marketing_"+UUID.randomUUID()+";INIT=CREATE SCHEMA IF NOT EXISTS marketing")
            .applySetting("hibernate.hbm2ddl.auto","create-drop")
            .applySetting("hibernate.hbm2ddl.create_namespaces",true).build();
        UUID tenant=UUID.randomUUID(),teamA=UUID.randomUUID(),teamB=UUID.randomUUID();
        TenantContext.setTenantId(tenant);
        try(var factory=new MetadataSources(registry).addAnnotatedClass(MarketingSocialAccount.class).buildMetadata().buildSessionFactory()) {
            UUID id;
            try(var session=factory.openSession()) {
                var tx=session.beginTransaction();
                // Equivalent to the PostgreSQL tenant default and composite FK added by Flyway.
                session.doWork(connection->{try(var sql=connection.createStatement()) {
                    sql.execute("CREATE SCHEMA security");
                    sql.execute("CREATE ALIAS security.current_tenant_id FOR \"com.dat.ai_receptionist_web.context.TenantContext.requireTenantId\"");
                    sql.execute("ALTER TABLE marketing.marketing_social_account_team ADD tenant_id UUID DEFAULT security.current_tenant_id() NOT NULL");
                    sql.execute("ALTER TABLE marketing.marketing_social_account ADD UNIQUE(tenant_id,marketing_social_account_id)");
                    sql.execute("ALTER TABLE marketing.marketing_social_account_team ADD FOREIGN KEY(tenant_id,marketing_social_account_id) REFERENCES marketing.marketing_social_account(tenant_id,marketing_social_account_id)");
                }});
                var account=MarketingSocialAccount.builder().platform(MarketingPlatform.FACEBOOK)
                    .externalAccountId("123").displayName("Page").marketingTeamIds(new HashSet<>(initiallyLinked?Set.of(teamA,teamB):Set.of()))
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
                if(initiallyLinked)assertThat(loaded.getMarketingTeamIds()).containsExactlyInAnyOrder(teamA,teamB);
                else assertThat(loaded.getMarketingTeamIds()).isEmpty();
                loaded.getMarketingTeamIds().add(teamB);
                loaded.getMarketingTeamIds().remove(teamA);
                session.flush();
                assertThat(loaded.getMarketingSocialAccountId()).isEqualTo(id);
                tx.commit();
            }
            try(var session=factory.openSession()) {
                var loaded=session.find(MarketingSocialAccount.class,id);
                assertThat(loaded.getMarketingTeamIds()).containsExactly(teamB);
                assertThat(loaded.getTenantId()).isEqualTo(tenant);
                assertThat(loaded.getAccessTokenEncrypted()).isEqualTo("test-envelope");
            }
        } finally {
            TenantContext.clear();StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
