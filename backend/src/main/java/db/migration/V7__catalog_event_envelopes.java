package db.migration;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V7__catalog_event_envelopes extends BaseJavaMigration {

  @Override
  public void migrate(Context context) throws SQLException {
    var connection = context.getConnection();
    var auditChecks = legacyChecks(connection, "audit_event", Set.of(
        "ACTION='BROWSER_CONTEXT_SELECTED'", "TARGET_TYPE='BUSINESS'", "TARGET_ID=TENANT_ID"));
    var outboxChecks = legacyChecks(connection, "outbox_event", Set.of("EVENT_TYPE='BROWSER_CONTEXT_SELECTED'"));
    if (auditChecks.size() != 3 || outboxChecks.size() != 1) {
      throw new SQLException("Expected legacy audit and outbox envelope checks");
    }
    try (var statement = connection.createStatement()) {
      for (var check : auditChecks) {
        statement.execute("alter table " + check.table() + " drop constraint " + quote(check.name()));
      }
      for (var check : outboxChecks) {
        statement.execute("alter table " + check.table() + " drop constraint " + quote(check.name()));
      }
      statement.execute("""
          alter table audit_event add constraint ck_audit_event_action_target check (
            (action = 'BROWSER_CONTEXT_SELECTED' and target_type = 'BUSINESS' and target_id = tenant_id)
            or (action = 'CATALOG_CHANGED' and target_type = 'CATALOG_CHANGE'))
          """);
      statement.execute("""
          alter table outbox_event add constraint ck_outbox_event_type
            check (event_type in ('BROWSER_CONTEXT_SELECTED', 'CATALOG_CHANGED'))
          """);
    }
  }

  private static List<LegacyCheck> legacyChecks(Connection connection, String table, Set<String> clauses)
      throws SQLException {
    var checks = new ArrayList<LegacyCheck>();
    var storedTable = connection.getMetaData().storesUpperCaseIdentifiers() ? table.toUpperCase(Locale.ROOT) : table;
    try (var statement = connection.prepareStatement("""
        select tc.constraint_name, cc.check_clause
        from information_schema.table_constraints tc
        join information_schema.check_constraints cc
          on cc.constraint_catalog = tc.constraint_catalog
          and cc.constraint_schema = tc.constraint_schema and cc.constraint_name = tc.constraint_name
        where tc.table_schema = ? and tc.table_name = ? and tc.constraint_type = 'CHECK'
        """)) {
      statement.setString(1, connection.getSchema());
      statement.setString(2, storedTable);
      try (var result = statement.executeQuery()) {
        while (result.next()) {
          // PostgreSQL adds text casts; H2 quotes identifiers. Match only the complete old predicate.
          var clause = normalizeClause(result.getString("check_clause"));
          if (clauses.contains(clause)) {
            checks.add(new LegacyCheck(table, result.getString("constraint_name")));
          }
        }
      }
    }
    return List.copyOf(checks);
  }

  private static String normalizeClause(String clause) {
    var normalized = new StringBuilder();
    var parts = Pattern.compile("'(?:[^']|'')*'|[^']+").matcher(clause);
    while (parts.find()) {
      var part = parts.group();
      normalized.append(part.startsWith("'") ? part : part.toUpperCase(Locale.ROOT)
          .replaceAll("::(?:CHARACTER VARYING|TEXT)", "").replaceAll("[\\s()\"]", ""));
    }
    return normalized.toString();
  }

  private static String quote(String identifier) {
    return "\"" + identifier.replace("\"", "\"\"") + "\"";
  }

  private record LegacyCheck(String table, String name) {}
}