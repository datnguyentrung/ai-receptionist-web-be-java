package com.dat.ai_receptionist_web.service.Marketing;
import com.dat.ai_receptionist_web.migration.V63__migrate_marketing_tokens;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.sql.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;
class MarketingLegacyTokenMigrationTest {
 @Test void encryptsLegacyAliasBeforeOldColumnRemoval() throws Exception {
  UUID tenant=UUID.randomUUID(),account=UUID.randomUUID();
  var env=new MockEnvironment().withProperty("marketing.credentials.encryption-key",Base64.getEncoder().encodeToString(new byte[32]))
      .withProperty("marketing.credentials."+tenant+".legacy.token","legacy-secret");
  var context=mock(Context.class);var connection=mock(Connection.class);var statement=mock(Statement.class);
  var rows=mock(ResultSet.class);var update=mock(PreparedStatement.class);
  when(context.getConnection()).thenReturn(connection);when(connection.createStatement()).thenReturn(statement);
  when(statement.executeQuery(anyString())).thenReturn(rows);when(connection.prepareStatement(anyString())).thenReturn(update);
  when(rows.next()).thenReturn(true,false);when(rows.getObject(1,UUID.class)).thenReturn(tenant);when(rows.getObject(2,UUID.class)).thenReturn(account);when(rows.getString(3)).thenReturn("legacy");
  new V63__migrate_marketing_tokens(env).migrate(context);
  var encrypted=org.mockito.ArgumentCaptor.forClass(String.class);verify(update).setString(eq(1),encrypted.capture());
  assertThat(encrypted.getValue()).doesNotContain("legacy-secret");assertThat(new MarketingTokenCipher(env).decrypt(tenant,account,encrypted.getValue())).isEqualTo("legacy-secret");
  verify(update).executeUpdate();verify(statement).execute("ALTER TABLE marketing.marketing_social_account FORCE ROW LEVEL SECURITY");
 }
}
