package com.pos.pricing.infrastructure;

import com.pos.pricing.application.PricingException;
import com.pos.pricing.application.PricingModels.RuleRevision;
import com.pos.pricing.application.PricingModels.SavedEvaluation;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class PricingRepository {

  private final JdbcClient jdbc;
  private final JsonMapper json;

  public PricingRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  public void insertRule(UUID tenant, UUID actor, RuleRevision revision) {
    var count = jdbc.sql("select count(*) from pricing_rule where tenant_id = ?").param(tenant)
        .query(Long.class).single();
    if (count >= 100) { throw new PricingException("RULE_LIMIT_REACHED", 409); }
    var now = time(revision.createdAt());
    jdbc.sql("insert into pricing_rule (id,tenant_id,current_revision,created_at,updated_at) values (?,?,0,?,?)")
        .params(revision.id(), tenant, now, now).update();
    insertRevision(tenant, actor, revision);
  }

  public void reviseRule(UUID tenant, UUID actor, RuleRevision revision, long expectedRevision) {
    var updated = jdbc.sql("update pricing_rule set current_revision = ?, updated_at = ? "
        + "where tenant_id = ? and id = ? and current_revision = ?")
        .params(revision.revision(), time(revision.createdAt()), tenant, revision.id(), expectedRevision).update();
    if (updated != 1) { throw new PricingException("VERSION_CONFLICT", 412); }
    insertRevision(tenant, actor, revision);
  }

  private void insertRevision(UUID tenant, UUID actor, RuleRevision revision) {
    jdbc.sql("insert into pricing_rule_revision "
        + "(tenant_id,rule_id,revision,actor_id,rule_state,created_at) values (?,?,?,?,?,?)")
        .params(tenant, revision.id(), revision.revision(), actor,
            json.writeValueAsString(revision), time(revision.createdAt())).update();
  }

  public RuleRevision rule(UUID tenant, UUID id) {
    return jdbc.sql("select r.rule_state from pricing_rule_revision r "
        + "join pricing_rule p on p.tenant_id = r.tenant_id and p.id = r.rule_id "
        + "and p.current_revision = r.revision where r.tenant_id = ? and r.rule_id = ?")
        .params(tenant, id).query((rs, row) -> rule(rs)).optional()
        .orElseThrow(() -> new PricingException("NOT_FOUND", 404));
  }

  public RuleRevision revision(UUID tenant, UUID id, long revision) {
    return jdbc.sql("select rule_state from pricing_rule_revision where tenant_id = ? and rule_id = ? and revision = ?")
        .params(tenant, id, revision).query((rs, row) -> rule(rs)).optional()
        .orElseThrow(() -> new PricingException("NOT_FOUND", 404));
  }

  public List<RuleRevision> history(UUID tenant, UUID id) {
    return jdbc.sql("select rule_state from pricing_rule_revision where tenant_id = ? and rule_id = ? "
        + "order by revision limit 501")
        .params(tenant, id).query((rs, row) -> rule(rs)).list();
  }

  public void requireVariants(UUID tenant, List<UUID> ids) {
    if (ids.isEmpty()) { return; }
    var placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
    var args = new java.util.ArrayList<Object>();
    args.add(tenant);
    args.addAll(ids);
    var count = jdbc.sql("select count(*) from catalog_variant where tenant_id = ? and id in (" + placeholders + ")")
        .params(args).query(Long.class).single();
    if (count != ids.size()) { throw new PricingException("INVALID_VARIANT_REFERENCE", 422); }
  }

  public List<RuleRevision> rules(UUID tenant) {
    return jdbc.sql("select r.rule_state from pricing_rule_revision r "
        + "join pricing_rule p on p.tenant_id = r.tenant_id and p.id = r.rule_id "
        + "and p.current_revision = r.revision where r.tenant_id = ? order by r.created_at desc, r.rule_id limit 501")
        .param(tenant).query((rs, row) -> rule(rs)).list();
  }

  public List<RuleRevision> currentRules(UUID tenant) {
    return rules(tenant).stream().filter(RuleRevision::enabled).toList();
  }

  public void insertEvaluation(UUID tenant, UUID branch, SavedEvaluation evaluation) {
    jdbc.sql("insert into pricing_evaluation "
        + "(id,tenant_id,branch_id,source_type,source_id,source_version,digest,snapshot,created_at,expires_at) "
        + "values (?,?,?,?,?,?,?,?,?,?)")
        .params(evaluation.id(), tenant, branch, evaluation.sourceType(), evaluation.sourceId(),
            evaluation.sourceVersion(), evaluation.digest(), json.writeValueAsString(evaluation),
            time(evaluation.createdAt()), time(evaluation.expiresAt())).update();
  }

  public SavedEvaluation evaluation(UUID tenant, UUID branch, UUID id) {
    return jdbc.sql("select snapshot from pricing_evaluation where tenant_id = ? and branch_id = ? and id = ?")
        .params(tenant, branch, id).query((rs, row) -> json.readValue(rs.getString("snapshot"), SavedEvaluation.class))
        .optional().orElseThrow(() -> new PricingException("NOT_FOUND", 404));
  }

  private RuleRevision rule(ResultSet rs) throws SQLException {
    return json.readValue(rs.getString("rule_state"), RuleRevision.class);
  }

  private static OffsetDateTime time(Instant value) { return value.atOffset(ZoneOffset.UTC); }
}