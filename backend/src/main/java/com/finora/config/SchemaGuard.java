package com.finora.config;

import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.*;

/** Refuse to adopt a populated schema without Finora's Flyway history. */
@Configuration
public class SchemaGuard {
  @Bean
  FlywayMigrationStrategy inspectFirst() {
    return flyway -> {
      try (var c = flyway.getConfiguration().getDataSource().getConnection();
          var s =
              c.prepareStatement(
                  """
                  select exists(select 1 from information_schema.tables where table_schema='finora'),
                  exists(select 1 from information_schema.tables where table_schema='finora' and table_name='flyway_schema_history')
                  """);
          var rs = s.executeQuery()) {
        rs.next();
        if (rs.getBoolean(1) && !rs.getBoolean(2))
          throw new IllegalStateException(
              "Existing finora tables lack migration history. Inspect the schema before"
                  + " migration.");
      } catch (java.sql.SQLException e) {
        throw new IllegalStateException("Unable to inspect the database before migration", e);
      }
      flyway.migrate();
    };
  }
}
