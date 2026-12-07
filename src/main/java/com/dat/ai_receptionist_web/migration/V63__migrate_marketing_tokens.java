package com.dat.ai_receptionist_web.migration;
import com.dat.ai_receptionist_web.service.Marketing.MarketingTokenCipher;
import org.flywaydb.core.api.migration.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.slf4j.LoggerFactory;
import java.util.UUID;
/** One-shot Flyway migration, executed before scheduler/application startup. Never logs credentials. */
@Component
public class V63__migrate_marketing_tokens extends BaseJavaMigration {
    private final Environment env;
    public V63__migrate_marketing_tokens(Environment env){this.env=env;}
    public void migrate(Context context) throws Exception {
        var connection=context.getConnection();
        var cipher=new MarketingTokenCipher(env);
        try(var statement=connection.createStatement()) {
            statement.execute("ALTER TABLE marketing.marketing_social_account NO FORCE ROW LEVEL SECURITY");
            try(var rows=statement.executeQuery("SELECT tenant_id,marketing_social_account_id,credential_ref FROM marketing.marketing_social_account WHERE credential_ref IS NOT NULL AND access_token_encrypted IS NULL");
                var update=connection.prepareStatement("UPDATE marketing.marketing_social_account SET access_token_encrypted=? WHERE tenant_id=? AND marketing_social_account_id=?")) {
                while(rows.next()) {
                    UUID tenant=rows.getObject(1,UUID.class),account=rows.getObject(2,UUID.class);
                    String alias=rows.getString(3);
                    String token=alias.matches("[a-zA-Z0-9_-]{1,80}")?env.getProperty("marketing.credentials."+tenant+"."+alias+".token"):null;
                    if(token==null||token.isBlank()) {
                        LoggerFactory.getLogger(getClass()).warn("Marketing token requires manual entry for account {}",account);
                        continue;
                    }
                    update.setString(1,cipher.encrypt(tenant,account,token));update.setObject(2,tenant);update.setObject(3,account);update.executeUpdate();
                }
            }
            statement.execute("ALTER TABLE marketing.marketing_social_account FORCE ROW LEVEL SECURITY");
        }
    }
}
