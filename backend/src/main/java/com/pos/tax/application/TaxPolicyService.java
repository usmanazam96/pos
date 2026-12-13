package com.pos.tax.application;

import com.pos.access.application.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.tax.application.TaxPolicyModels.*;
import com.pos.tax.domain.TaxPolicy;
import com.pos.tax.domain.TaxPolicy.*;
import com.pos.tax.infrastructure.TaxPolicyRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

/** Configuration approval only; never a tax exemption, applicability decision or catalog activation proof. */
@Service
public class TaxPolicyService {
  private final TaxPolicyRepository repository; private final AccessPolicy access;
  private final LocalCommandExecutor commands; private final AuditRecorder audit; private final JsonMapper json;
  public TaxPolicyService(TaxPolicyRepository repository,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json) {
    this.repository=repository;this.access=access;this.commands=commands;this.audit=audit;this.json=json;
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public Policy get(UUID id) { require("read","READ");return repository.get(actor().businessId(),id); }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public Page list(UUID after) {
    require("read","READ"); var rows=repository.list(actor().businessId(),after);
    return new Page(rows.stream().limit(50).toList(),rows.size()>50?rows.get(49).id():null);
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public List<Event> history(UUID id) {
    require("read","READ");repository.get(actor().businessId(),id);return repository.history(actor().businessId(),id);
  }
  @Transactional(timeout=20)
  public Result create(UUID key,Input input) {
    require("manage","MANAGE"); var value=normalize(input);var actor=actor();
    if(key==null)throw new SetupException("INVALID_COMMAND",422);
    Runnable authorize=()->require("manage","MANAGE");
    var ref=commands.execute(new LocalCommandExecutor.Command(actor.businessId(),null,actor.userId(),"TAX_POLICY_DRAFT",key,
        "BUSINESS",actor.businessId(),0,hash(value)),authorize,()->{
      authorize.run();
      if(!value.validUntil().isAfter(Instant.now()))throw new SetupException("TAX_POLICY_EXPIRED",409);
      var at=Instant.now().truncatedTo(ChronoUnit.MICROS); var id=UUID.randomUUID();
      repository.insert(actor.businessId(),new Policy(id,value,actor.userId(),at,"DRAFT",0));
      evidence(new Event(UUID.randomUUID(),id,"DRAFTED",-1,0,actor.userId(),value.reason(),at));
      return new LocalCommandExecutor.ResultReference("TAX_POLICY_DRAFT",id,0);
    });
    authorize.run();return new Result(ref.resourceId(),ref.resourceVersion(),"DRAFT");
  }
  @Transactional(timeout=20)
  public Result approve(UUID key,UUID id,long expected,Reason input) { return transition(key,id,expected,input,true); }
  @Transactional(timeout=20)
  public Result suspend(UUID key,UUID id,long expected,Reason input) { return transition(key,id,expected,input,false); }
  private Result transition(UUID key,UUID id,long expected,Reason input,boolean approval) {
    var permission=approval?"approve":"suspend";var action=approval?"APPROVE":"SUSPEND";require(permission,action);
    if(key==null||id==null||expected<0||expected==Long.MAX_VALUE||input==null)throw new SetupException("INVALID_COMMAND",422);
    var reason=text(input.reason(),500);var actor=actor();String target=approval?"APPROVED":"SUSPENDED";
    Runnable authorize=()->require(permission,action);
    var ref=commands.execute(new LocalCommandExecutor.Command(actor.businessId(),null,actor.userId(),"TAX_POLICY_"+action,key,
        "TAX_POLICY",id,expected,hash(new Reason(reason))),authorize,()->{
      authorize.run();var before=repository.get(actor.businessId(),id);
      if(before.version()!=expected)throw new SetupException("VERSION_MISMATCH",412);
      if(!before.status().equals(approval?"DRAFT":"APPROVED"))throw new SetupException("INVALID_TAX_POLICY_STATE",409);
      if(approval) {
        if(before.createdBy().equals(actor.userId()))throw new SetupException("INDEPENDENT_TAX_REVIEWER_REQUIRED",409);
        if(!before.configuration().validUntil().isAfter(Instant.now()))throw new SetupException("TAX_POLICY_EXPIRED",409);
        if(repository.overlaps(actor.businessId(),before.configuration()))throw new SetupException("TAX_POLICY_PERIOD_OVERLAP",409);
      }
      var at=Instant.now().truncatedTo(ChronoUnit.MICROS);
      repository.state(actor.businessId(),id,expected,target);
      evidence(new Event(UUID.randomUUID(),id,target,expected,expected+1,actor.userId(),reason,at));
      return new LocalCommandExecutor.ResultReference("TAX_POLICY_"+target,id,expected+1);
    });
    authorize.run();return new Result(ref.resourceId(),ref.resourceVersion(),target);
  }
  private void evidence(Event event) {
    var actor=actor();repository.event(actor.businessId(),event);
    audit.appendTaxChange(new AuditRecorder.TaxChange(actor.businessId(),actor.userId(),actor.authorizationEpoch(),event.id()));
  }
  private String hash(Object input) { return LocalCommandExecutor.hashCanonicalPayload("tax-policy-v1:"+json.writeValueAsString(input)); }
  private void require(String permission,String action) {
    var actor=actor();access.require(actor,"tax.policies."+permission,new ResourceContext(actor.businessId(),ResourceContext.ScopeKind.ORGANIZATION,null,
        "tax",null,null,action,ResourceContext.OwnershipPolicy.NONE,null,ResourceContext.Sensitivity.INTERNAL));
  }
  private static BrowserActor actor() {
    var auth=SecurityContextHolder.getContext().getAuthentication();
    if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof BrowserActor a)||a.businessId()==null)throw new AccessDeniedException("Verified business required");
    return a;
  }
  private static Input normalize(Input i) {
    if(i==null||i.mode()==null||i.basis()==null||i.currencyScale()==null||i.rounding()==null||i.validFrom()==null||i.validUntil()==null
        ||!i.validUntil().isAfter(i.validFrom())||i.validFrom().getNano()%1000!=0||i.validUntil().getNano()%1000!=0)throw new SetupException("INVALID_TAX_POLICY",422);
    var jurisdiction=text(i.jurisdiction(),120).toUpperCase(Locale.ROOT).replaceAll(" +"," ");
    var scope=text(i.scopeKey(),64).toUpperCase(Locale.ROOT); var currency=text(i.currencyCode(),3).toUpperCase(Locale.ROOT);
    if(!jurisdiction.matches("[A-Z0-9][A-Z0-9_.:/ -]{0,119}")||!scope.matches("[A-Z0-9][A-Z0-9_.:-]{0,63}")||!currency.matches("[A-Z]{3}"))throw new SetupException("INVALID_TAX_POLICY",422);
    try { Currency.getInstance(currency); }catch(IllegalArgumentException e){throw new SetupException("INVALID_TAX_CURRENCY",422);}
    String cash=rate(i.cashRate()),card=rate(i.cardRate()),online=rate(i.onlineRate());
    var rates=new EnumMap<Tender,BigDecimal>(Tender.class);
    if(i.mode()==Mode.CONFIGURED) {
      if(cash==null||card==null||online==null)throw new SetupException("ALL_TENDER_TAX_RATES_REQUIRED",422);
      rates.put(Tender.CASH,new BigDecimal(cash));rates.put(Tender.CARD,new BigDecimal(card));rates.put(Tender.ONLINE,new BigDecimal(online));
    } else if(cash!=null||card!=null||online!=null)throw new SetupException("DISABLED_TAX_HAS_RATES",422);
    try {new TaxPolicy(i.mode(),i.basis(),i.currencyScale(),i.rounding(),rates);}catch(IllegalArgumentException e){throw new SetupException("INVALID_TAX_POLICY",422);}
    return new Input(jurisdiction,scope,currency,i.mode(),i.basis(),i.currencyScale(),i.rounding(),cash,card,online,i.validFrom(),i.validUntil(),text(i.evidenceRef(),200),text(i.reason(),500));
  }
  private static String rate(String s) {
    if(s==null)return null;
    if(!s.matches("[0-9]{1,3}(\\.[0-9]{1,6})?"))throw new SetupException("INVALID_TAX_RATE",422);
    return new BigDecimal(s).stripTrailingZeros().toPlainString();
  }
  private static String text(String s,int max) {
    if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw new SetupException("INVALID_TAX_POLICY",422);
    return s.strip();
  }
}
