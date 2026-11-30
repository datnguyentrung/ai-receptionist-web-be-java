package com.dat.ai_receptionist_web.schema;

import org.junit.jupiter.api.Test;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.boot.spi.MetadataImplementor;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import jakarta.persistence.Entity;
import static org.assertj.core.api.Assertions.*;
class MarketingMappingContractTest {
    @Test void allEntitiesAndMarketingRelationsBuildHibernateMetadataWithoutDatabase()
    throws Exception {
        var registry=new StandardServiceRegistryBuilder().applySetting("hibernate.dialect","org.hibernate.dialect.PostgreSQLDialect").applySetting("hibernate.boot.allow_jdbc_metadata_access",
        false).applySetting("hibernate.hbm2ddl.auto","none").build();
        try {
            var sources=new MetadataSources(registry);
            var scanner=new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
            for(var definition:scanner.findCandidateComponents("com.dat.ai_receptionist_web.domain"))sources.addAnnotatedClass(Class.forName(definition.getBeanClassName()));
            var metadata=(MetadataImplementor)sources.buildMetadata();
            metadata.validate();
            assertThat(metadata.getEntityBindings().stream().filter(e->e.getClassName().contains(".domain.Marketing.")).count()).isEqualTo(8);
            var lead=metadata.getEntityBinding("com.dat.ai_receptionist_web.domain.Crm.Lead");
            assertThat(lead.getProperty("referredByUser")).isNotNull();
            assertThat(lead.getProperty("marketingContent")).isNotNull();
            assertThat(lead.getProperty("assignedUser")).isNotNull();
        }
        finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
