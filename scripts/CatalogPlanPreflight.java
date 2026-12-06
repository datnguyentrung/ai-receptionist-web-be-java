import java.nio.file.*;
import java.sql.*;
import java.util.Properties;

/** Read-only preflight. Run with the PostgreSQL JDBC jar on the classpath, from the repository root. */
class CatalogPlanPreflight {
 public static void main(String[] args) throws Exception {
  var config = new Properties();
  try (var reader = Files.newBufferedReader(Path.of(".env"))) { config.load(reader); }
  for (String key : new String[]{"SPRING_DATASOURCE_URL", "SPRING_DATASOURCE_USERNAME", "SPRING_DATASOURCE_PASSWORD"}) {
   String value = System.getenv(key); if (value != null) config.setProperty(key, value);
  }
  try (var connection = DriverManager.getConnection(config.getProperty("SPRING_DATASOURCE_URL"), config.getProperty("SPRING_DATASOURCE_USERNAME"), config.getProperty("SPRING_DATASOURCE_PASSWORD"))) {
   connection.setReadOnly(true); connection.setAutoCommit(false);
   try (var statement = connection.createStatement()) {
    statement.setQueryTimeout(30);
    boolean legacy;
    try (var check = statement.executeQuery("SELECT to_regclass('catalog.training_plan_requirement') IS NOT NULL")) {
     check.next(); legacy = check.getBoolean(1);
    }
    var sql = Files.readString(Path.of(legacy ? "scripts/catalog-plan-preflight.sql" : "scripts/catalog-plan-verify.sql")).replace("\uFEFF", "");
    try (var result = statement.executeQuery(sql)) {
     while (result.next()) System.out.println(result.getString(1));
    }
   } finally { connection.rollback(); }
  }
 }
}
