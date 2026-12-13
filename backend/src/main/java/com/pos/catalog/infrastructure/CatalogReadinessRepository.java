package com.pos.catalog.infrastructure;
import com.pos.catalog.application.*;
import com.pos.catalog.application.CatalogReadinessModels.*;
import com.pos.catalog.application.CatalogTradingReadiness.Subject;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CatalogReadinessRepository {
  private final JdbcClient jdbc;
  public CatalogReadinessRepository(JdbcClient jdbc){this.jdbc=jdbc;}
  /** Called after command receipt serialization, never from the authorization callback. */
  public void lockCoverage(UUID tenant,UUID id){
    if(!org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly())jdbc.sql("select id from catalog_readiness_coverage where tenant_id=? and id=? for update").params(tenant,id).query(UUID.class).optional().orElseThrow(()->new CatalogException("NOT_FOUND",404));
  }
  public Coverage coverage(UUID tenant,UUID id){var c=jdbc.sql("select * from catalog_readiness_coverage where tenant_id=? and id=?").params(tenant,id).query(this::coverageRow).optional().orElseThrow(()->new CatalogException("NOT_FOUND",404));return withBranches(c,branches(tenant,id));}
  public List<UUID> branches(UUID tenant,UUID id){var rows=jdbc.sql("select branch_id from catalog_readiness_coverage_branch where tenant_id=? and coverage_id=? order by branch_id limit 21").params(tenant,id).query(UUID.class).list();if(rows.isEmpty()||rows.size()>20)throw new CatalogException("INVALID_READINESS_COVERAGE",409);return rows.stream().sorted(Comparator.comparing(UUID::toString)).toList();}
  public List<Coverage> list(UUID tenant,UUID product,UUID after){
    var rows=jdbc.sql("select * from catalog_readiness_coverage where tenant_id=? and product_id=? and(cast(? as uuid) is null or id>cast(? as uuid)) order by id limit 51").params(tenant,product,after,after).query(this::coverageRow).list();if(rows.isEmpty())return rows;
    var ids=rows.stream().map(Coverage::id).toList();var args=new ArrayList<Object>();args.add(tenant);args.addAll(ids);var groups=new HashMap<UUID,List<UUID>>();
    jdbc.sql("select coverage_id,branch_id from catalog_readiness_coverage_branch where tenant_id=? and coverage_id in ("+String.join(",",Collections.nCopies(ids.size(),"?"))+") order by branch_id limit 1021").params(args).query((r,n)->{groups.computeIfAbsent(r.getObject("coverage_id",UUID.class),k->new ArrayList<>()).add(r.getObject("branch_id",UUID.class));return 1;}).list();
    return rows.stream().map(c->{var b=groups.getOrDefault(c.id(),List.of());if(b.isEmpty()||b.size()>20)throw new CatalogException("INVALID_READINESS_COVERAGE",409);return withBranches(c,b.stream().sorted(Comparator.comparing(UUID::toString)).toList());}).toList();
  }
  public Coverage current(UUID tenant,UUID product,Instant at){var rows=jdbc.sql("select id from catalog_readiness_coverage where tenant_id=? and product_id=? and status='APPROVED' and valid_from<=? and valid_until>? order by id limit 2").params(tenant,product,utc(at),utc(at)).query(UUID.class).list();if(rows.isEmpty())throw new CatalogException("READINESS_COVERAGE_REQUIRED",409);if(rows.size()!=1)throw new CatalogException("AMBIGUOUS_READINESS_COVERAGE",409);return coverage(tenant,rows.getFirst());}
  public boolean overlaps(UUID tenant,Coverage c){return jdbc.sql("select count(*) from catalog_readiness_coverage where tenant_id=? and product_id=? and status='APPROVED' and valid_from<? and valid_until>?").params(tenant,c.productId(),utc(c.source().validUntil()),utc(c.source().validFrom())).query(Long.class).single()>0;}
  public void insert(UUID tenant,Coverage c){var i=c.source();jdbc.sql("insert into catalog_readiness_coverage(id,tenant_id,product_id,product_version,branch_count,valid_from,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,created_at,status,version) values(?,?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT',0)").params(c.id(),tenant,c.productId(),c.productVersion(),i.branchIds().size(),utc(i.validFrom()),utc(i.validUntil()),utc(i.nextReviewAt()),i.authorityRef(),i.evidenceRef(),i.reason(),c.createdBy(),utc(c.createdAt())).update();for(var b:i.branchIds())jdbc.sql("insert into catalog_readiness_coverage_branch(tenant_id,coverage_id,branch_id) values(?,?,?)").params(tenant,c.id(),b).update();}
  public void state(UUID tenant,UUID id,long expected,String status){if(jdbc.sql("update catalog_readiness_coverage set status=?,version=version+1 where tenant_id=? and id=? and version=?").params(status,tenant,id,expected).update()!=1)throw new CatalogException("VERSION_MISMATCH",412);}
  public void event(UUID tenant,Event e){jdbc.sql("insert into catalog_readiness_coverage_event(id,tenant_id,coverage_id,action,from_version,to_version,actor_id,reason,occurred_at) values(?,?,?,?,?,?,?,?,?)").params(e.id(),tenant,e.coverageId(),e.action(),e.fromVersion(),e.toVersion(),e.actorId(),e.reason(),utc(e.occurredAt())).update();}
  public List<Event> history(UUID tenant,UUID id){return jdbc.sql("select * from catalog_readiness_coverage_event where tenant_id=? and coverage_id=? order by to_version limit 3").params(tenant,id).query((r,n)->new Event(r.getObject("id",UUID.class),id,r.getString("action"),r.getLong("from_version"),r.getLong("to_version"),r.getObject("actor_id",UUID.class),r.getString("reason"),time(r,"occurred_at"))).list();}
  public void decision(UUID id,Bundle b,Scope scope,Evaluation eval){
    var from=CatalogReadinessModels.latest(b.issuedAt(),scope.validFrom());var until=CatalogReadinessModels.earliest(b.validUntil(),scope.validUntil());
    for(var e:eval.branches()){from=CatalogReadinessModels.latest(from,e.validFrom());until=CatalogReadinessModels.earliest(until,e.validUntil());}
    jdbc.sql("insert into catalog_readiness_decision(id,tenant_id,kind,bundle_id,coverage_id,coverage_version,product_id,target_version,configuration_digest,issued_by,issued_at,valid_from,valid_until,version) values(?,?,?,?,?,?,?,?,?,?,?,?,?,0)").params(id,scope.tenantId(),eval.kind(),b.id(),scope.coverageId(),scope.coverageVersion(),b.productId(),b.targetVersion(),b.configurationDigest(),b.issuedBy(),utc(b.issuedAt()),utc(from),utc(until)).update();
    for(var e:eval.branches())jdbc.sql("""
        insert into catalog_readiness_pin(tenant_id,decision_id,kind,coverage_id,branch_id,context_id,context_version,tax_assignment_id,tax_policy_id,tax_policy_version,classification_id,source_version,source_digest,jurisdiction,currency_code,currency_scale,valid_from,valid_until)
        values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """).params(scope.tenantId(),id,eval.kind(),scope.coverageId(),e.branchId(),e.contextId(),e.contextVersion(),eval.kind().equals("TAX")?e.sourceId():null,e.policyId(),e.policyVersion(),eval.kind().equals("COMPLIANCE")?e.sourceId():null,e.sourceVersion(),e.sourceDigest(),e.jurisdiction(),e.currencyCode(),e.currencyScale(),utc(e.validFrom()),utc(e.validUntil())).update();
  }
  public void bundle(UUID tenant,Bundle b){jdbc.sql("insert into catalog_readiness_bundle(id,tenant_id,coverage_id,coverage_version,product_id,target_version,configuration_digest,intent,tax_decision_id,compliance_decision_id,issued_by,issued_at,valid_until) values(?,?,?,?,?,?,?,?,?,?,?,?,?)").params(b.id(),tenant,b.coverageId(),b.coverageVersion(),b.productId(),b.targetVersion(),b.configurationDigest(),b.intent().name(),b.taxDecisionId(),b.complianceDecisionId(),b.issuedBy(),utc(b.issuedAt()),utc(b.validUntil())).update();}
  public Bundle bundle(UUID tenant,UUID id){return jdbc.sql("select * from catalog_readiness_bundle where tenant_id=? and id=?").params(tenant,id).query(this::bundleRow).optional().orElseThrow(()->new CatalogException("NOT_FOUND",404));}
  public Bundle latest(UUID tenant,Subject s,UUID coverage){return jdbc.sql("select * from catalog_readiness_bundle where tenant_id=? and product_id=? and coverage_id=? and target_version=? and configuration_digest=? order by issued_at desc,id desc limit 1").params(tenant,s.productId(),coverage,s.activationVersion(),s.configurationDigest()).query(this::bundleRow).optional().orElseThrow(()->new CatalogException("READINESS_DECISION_REQUIRED",409));}
  public Decision decision(UUID tenant,UUID id,Bundle bundle,Scope scope){
    return jdbc.sql("select * from catalog_readiness_decision where tenant_id=? and id=?").params(tenant,id).query((r,n)->{
      if(!r.getObject("bundle_id",UUID.class).equals(bundle.id())||!r.getObject("coverage_id",UUID.class).equals(scope.coverageId())||r.getLong("coverage_version")!=scope.coverageVersion()||!r.getObject("product_id",UUID.class).equals(bundle.productId())||r.getLong("target_version")!=bundle.targetVersion()||!r.getString("configuration_digest").equals(bundle.configurationDigest())||!r.getObject("issued_by",UUID.class).equals(bundle.issuedBy())||!time(r,"issued_at").equals(bundle.issuedAt()))throw new CatalogException("READINESS_EVIDENCE_INCOMPLETE",409);
      var kind=r.getString("kind");var pins=jdbc.sql("select * from catalog_readiness_pin where tenant_id=? and decision_id=? order by branch_id limit 21").params(tenant,id).query((p,k)->new Evidence(p.getObject("branch_id",UUID.class),p.getObject("context_id",UUID.class),p.getLong("context_version"),p.getObject(kind.equals("TAX")?"tax_assignment_id":"classification_id",UUID.class),p.getLong("source_version"),p.getObject("tax_policy_id",UUID.class),p.getObject("tax_policy_version",Long.class),p.getString("source_digest"),p.getString("jurisdiction"),p.getString("currency_code"),p.getInt("currency_scale"),time(p,"valid_from"),time(p,"valid_until"))).list();
      if(!pins.stream().map(Evidence::branchId).sorted(Comparator.comparing(UUID::toString)).toList().equals(scope.branchIds()))throw new CatalogException("READINESS_EVIDENCE_INCOMPLETE",409);
      return new Decision(id,kind,bundle,scope,time(r,"valid_from"),time(r,"valid_until"),new Evaluation(kind,pins.stream().sorted(Comparator.comparing(e->e.branchId().toString())).toList()));
    }).single();
  }
  private Coverage coverageRow(ResultSet r,int n)throws SQLException{return new Coverage(r.getObject("id",UUID.class),r.getObject("product_id",UUID.class),r.getLong("product_version"),new CoverageInput(List.of(),time(r,"valid_from"),time(r,"valid_until"),time(r,"next_review_at"),r.getString("authority_ref"),r.getString("evidence_ref"),r.getString("reason")),r.getObject("created_by",UUID.class),time(r,"created_at"),r.getString("status"),r.getLong("version"));}
  private static Coverage withBranches(Coverage c,List<UUID>b){var i=c.source();return new Coverage(c.id(),c.productId(),c.productVersion(),new CoverageInput(b,i.validFrom(),i.validUntil(),i.nextReviewAt(),i.authorityRef(),i.evidenceRef(),i.reason()),c.createdBy(),c.createdAt(),c.status(),c.version());}
  private Bundle bundleRow(ResultSet r,int n)throws SQLException{return new Bundle(r.getObject("id",UUID.class),r.getObject("product_id",UUID.class),r.getObject("coverage_id",UUID.class),r.getLong("coverage_version"),r.getLong("target_version"),r.getString("configuration_digest"),Intent.valueOf(r.getString("intent")),r.getObject("tax_decision_id",UUID.class),r.getObject("compliance_decision_id",UUID.class),r.getObject("issued_by",UUID.class),time(r,"issued_at"),time(r,"valid_until"),"CATALOG_READINESS_DECISIONS_ONLY");}
  private static Instant time(ResultSet r,String column)throws SQLException{return r.getObject(column,OffsetDateTime.class).toInstant();}
  private static OffsetDateTime utc(Instant i){return i.atOffset(ZoneOffset.UTC);}
}
