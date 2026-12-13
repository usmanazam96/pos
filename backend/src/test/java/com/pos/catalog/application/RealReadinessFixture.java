package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogReadinessModels.*;
import com.pos.tax.application.*;
import com.pos.tax.domain.TaxPolicy.*;
import com.pos.compliance.application.*;
import com.pos.compliance.application.ComplianceClassificationModels.Applicability;
import com.pos.settings.application.*;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;

abstract class RealReadinessFixture extends CatalogLifecycleFixture {
  @Autowired protected CatalogReadinessScopeService scopes;
  @Autowired protected CatalogReadinessIssuer issuer;
  @Autowired protected TaxPolicyService policies;
  @Autowired protected TaxAssignmentService assignments;
  @Autowired protected ComplianceClassificationService classifications;
  @Autowired protected BranchContextService contexts;
  @Autowired protected BranchRegionService regions;
  protected UUID reviewer,branch,otherBranch,policy,coverage;
  protected final Map<UUID,UUID> contextIds=new HashMap<>(),classificationIds=new HashMap<>(),assignmentIds=new HashMap<>();
  protected static final Instant FROM=Instant.parse("2020-01-01T00:00:00Z"),UNTIL=Instant.parse("2100-01-01T00:00:00Z"),REVIEW=Instant.parse("2090-01-01T00:00:00Z");
  @BeforeEach void ownedSources(){
    reviewer=UUID.randomUUID();branch=UUID.randomUUID();otherBranch=UUID.randomUUID();
    for(var b:List.of(branch,otherBranch))jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Covered branch')").params(b,tenant).update();
    jdbc.sql("insert into app_user(id,username,display_name,password_hash,enabled) values (?,?,'Independent reviewer','unused',true)").params(reviewer,reviewer.toString()).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(reviewer,tenant).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Readiness fixture',0)").params(UUID.randomUUID(),reviewer,role,FROM.atOffset(ZoneOffset.UTC)).update();
    var grants=new ArrayList<>(List.of("settings.read","settings.regional.manage"));
    for(var v:List.of("read","manage","approve","withdraw","issue"))grants.add("catalog.readiness."+v);
    for(var v:List.of("read","manage","approve","withdraw")){grants.add("settings.context."+v);grants.add("tax.assignments."+v);grants.add("compliance.classifications."+v);}
    for(var v:List.of("read","manage","approve","suspend"))grants.add("tax.policies."+v);
    for(var g:grants)jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,g).update();
    for(var u:List.of(user,reviewer))for(var b:List.of(branch,otherBranch))jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(u,b).update();
    for(var b:List.of(branch,otherBranch)){
      as(user,b);regions.configure(UUID.randomUUID(),new BranchRegionModels.Input("Asia/Karachi","Explicit timezone"));
      var d=contexts.create(UUID.randomUUID(),new BranchContextModels.Input("XX-REGION","PKR",2,FROM,UNTIL,REVIEW,"authority","context evidence","Declared financial context"));
      as(reviewer,b);contexts.approve(UUID.randomUUID(),d.id(),0,new BranchContextModels.Reason("Independent review"));contextIds.put(b,d.id());
    }
    as(user,branch);var p=policies.create(UUID.randomUUID(),new TaxPolicyModels.Input("XX-REGION","GENERAL","PKR",Mode.CONFIGURED,Basis.EXCLUSIVE,2,RoundingMode.HALF_UP,"18","5","0",FROM,UNTIL,"tax authority","Configured tender rates"));
    as(reviewer,branch);policies.approve(UUID.randomUUID(),p.id(),0,new TaxPolicyModels.Reason("Independent review"));policy=p.id();
    for(var b:List.of(branch,otherBranch)){
      as(user,b);var a=assignments.create(UUID.randomUUID(),new TaxAssignmentModels.Input(product,policy,version(),1L,FROM,UNTIL,"assignment evidence","Explicit product applicability"));
      as(reviewer,b);assignments.approve(UUID.randomUUID(),a.id(),0,new TaxPolicyModels.Reason("Independent review"));assignmentIds.put(b,a.id());
      classificationIds.put(b,classification(b,Applicability.NOT_APPLICABLE));
    }
    as(user,null);
  }
  protected void as(UUID u,UUID b){authenticate(new BrowserActor(u,tenant,b,"Readiness administrator",1,List.of(),List.of()));}
  protected UUID classification(UUID b,Applicability applicability){
    as(user,b);var c=classifications.create(UUID.randomUUID(),new ComplianceClassificationModels.Input(product,version(),"XX-REGION",applicability,applicability==Applicability.APPLICABLE?"GENERAL":null,FROM,UNTIL,REVIEW,"classification authority","classification evidence","Explicit classification"));
    as(reviewer,b);classifications.approve(UUID.randomUUID(),c.id(),0,new ComplianceClassificationModels.Reason("Independent review"));return c.id();
  }
  protected UUID draftCoverage(){as(user,null);return scopes.create(UUID.randomUUID(),product,version(),new CoverageInput(List.of(otherBranch,branch),FROM,UNTIL,REVIEW,"coverage authority","coverage evidence","Explicit two-branch declaration")).id();}
  protected UUID approveCoverage(){var id=draftCoverage();as(reviewer,null);scopes.transition(UUID.randomUUID(),id,0,new Reason("Independent coverage review"),true);as(user,null);coverage=id;return id;}
  protected Result issue(Intent intent){return issuer.issue(UUID.randomUUID(),product,version(),new IssueInput(coverage,1L,intent));}
  protected void activate(){approveCoverage();issue(Intent.ACTIVATE);transition("ACTIVATE");}
  protected void denied(String code,org.junit.jupiter.api.function.Executable action){assertEquals(code,assertThrows(CatalogException.class,action).code());}

}
