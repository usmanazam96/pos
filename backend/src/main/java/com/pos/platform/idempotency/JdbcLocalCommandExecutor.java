package com.pos.platform.idempotency;

import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.jdbc.support.MetaDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JdbcLocalCommandExecutor implements LocalCommandExecutor {

  private final JdbcClient jdbc;
  private final JdbcTemplate template;
  private final String lockClause;
  private final Clock clock = Clock.systemUTC();

  @Autowired
  public JdbcLocalCommandExecutor(JdbcClient jdbc, DataSource dataSource) throws MetaDataAccessException {
    this.jdbc = jdbc;
    this.template = new JdbcTemplate(dataSource);
    var databaseProduct = JdbcUtils.extractDatabaseMetaData(dataSource, DatabaseMetaData::getDatabaseProductName);
    this.lockClause = switch (databaseProduct) {
      case "PostgreSQL" -> "for no key update";
      case "H2" -> "for update";
      default -> throw new IllegalStateException("Unsupported command receipt database");
    };
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public ResultReference execute(Command command, Runnable authorize, Supplier<ResultReference> mutation) {
    Objects.requireNonNull(command, "command");
    Objects.requireNonNull(authorize, "authorize");
    Objects.requireNonNull(mutation, "mutation");
    authorize.run();
    try {
      lockTenant(command.tenantId());
      var existing = jdbc.sql("""
              select branch_id, actor_id, source_type, source_id, source_version, payload_hash,
                     result_type, result_id, result_version
              from command_receipt where tenant_id = ? and operation = ? and command_key = ?
              """)
          .params(command.tenantId(), command.operation(), command.key())
          .query((rs, row) -> {
            if (!Objects.equals(command.branchId(), rs.getObject("branch_id", UUID.class))
                || !command.actorId().equals(rs.getObject("actor_id", UUID.class))
                || !command.sourceType().equals(rs.getString("source_type"))
                || !command.sourceId().equals(rs.getObject("source_id", UUID.class))
                || command.sourceVersion() != rs.getLong("source_version")
                || !command.payloadHash().equals(rs.getString("payload_hash"))) {
              throw new IdempotencyConflictException();
            }
            return new ResultReference(rs.getString("result_type"),
                rs.getObject("result_id", UUID.class), rs.getLong("result_version"));
          }).optional();
      if (existing.isPresent()) {
        return existing.get();
      }
      var result = Objects.requireNonNull(mutation.get(), "Command result");
      jdbc.sql("""
              insert into command_receipt
                (id, tenant_id, branch_id, actor_id, operation, command_key, source_type, source_id,
                 source_version, payload_hash, state, result_type, result_id, result_version, completed_at)
              values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SUCCEEDED', ?, ?, ?, ?)
              """)
          .params(UUID.randomUUID(), command.tenantId(), command.branchId(), command.actorId(),
              command.operation(), command.key(), command.sourceType(), command.sourceId(),
              command.sourceVersion(), command.payloadHash(), result.resourceType(), result.resourceId(),
              result.resourceVersion(), clock.instant().atOffset(ZoneOffset.UTC)).update();
      return result;
    } catch (DataAccessException exception) {
      throw new CommandStorageUnavailableException(exception);
    }
  }

  private void lockTenant(UUID tenantId) {
    // A coarse first-slice mutex also covers missing receipt rows; timeout never implies command failure.
    template.execute((ConnectionCallback<Void>) connection -> {
      try (PreparedStatement statement = connection.prepareStatement(
          "select id from business where id = ? " + lockClause)) {
        statement.setQueryTimeout(5);
        statement.setObject(1, tenantId);
        try (var rows = statement.executeQuery()) {
          if (!rows.next()) {
            throw new IllegalArgumentException("Unknown command tenant");
          }
        }
      }
      return null;
    });
  }
}