package com.dat.ai_receptionist_web.schema;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import static org.assertj.core.api.Assertions.*;
class MarketingMigrationContractTest {
    @Test void createsExactlyEightTablesWithTenantFksAndPreservesCrm()
    throws Exception {
        String sql=Files.readString(Path.of("src/main/resources/db/migration/V46__create_marketing_management.sql"));
        assertThat(sql.split(java.util.regex.Pattern.quote("CREATE TABLE marketing.")).length-1).isEqualTo(8);
        assertThat(sql.indexOf("CREATE TABLE marketing.marketing_team (")).isLessThan(sql.indexOf("CREATE TABLE marketing.marketing_content ("));
        assertThat(sql).contains("ADD COLUMN referred_by_user_id UUID","ADD COLUMN acquisition_source VARCHAR(30)","ADD COLUMN registration_channel VARCHAR(30)",
        "ADD COLUMN marketing_content_id UUID","fk_mkt_content_primary_membership","FOREIGN KEY (tenant_id,user_id)","WHERE left_at IS NULL AND role = 'LEADER'",
        "WHERE next_sync_at IS NOT NULL","FORCE ROW LEVEL SECURITY").doesNotContain("DROP TABLE","DROP COLUMN","CREATE UNIQUE INDEX uk_crm_lead_tenant_id_mkt");
    }
}
