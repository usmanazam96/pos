package com.pos.pos.application;
import com.pos.access.application.*;
import com.pos.pos.application.CashModels.*;
import com.pos.pos.infrastructure.CashRepository;
import com.pos.settings.application.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;
@Service
public class CashSessionService {
  private final CashRepository repository;private final AccessPolicy access;private final BranchContextPolicy contexts;private final LocalCommandExecutor commands;private final AuditRecorder audit;private final JsonMapper json;
  public CashSessionService(CashRepository repository,AccessPolicy access,BranchContextPolicy contexts,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json){this.repository=repository;this.access=access;this.contexts=contexts;this.commands=commands;this.audit=audit;this.json=json;}
  public BrowserActor require(String permission){var a=ActiveBranchAccess.actor();ActiveBranchAccess.require(access,a,"pos.cash."+permission,"pos","CASH_"+permission.replace('.','_').toUpperCase(Locale.ROOT));return a;}
  public void owner(Session s,boolean read){var a=ActiveBranchAccess.actor();if(!s.ownerId().equals(a.userId())){if(read)require("sessions.read_all");else throw new org.springframework.security.access.AccessDeniedException("Cash session belongs to another operator");}}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public List<Register> registers(){var a=require("registers.read");return repository.registers(a.businessId(),a.activeBranchId());}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Register register(UUID id){var a=require("registers.read");return repository.register(a.businessId(),a.activeBranchId(),id);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Session session(UUID id){var a=require("sessions.read");var s=repository.session(a.businessId(),a.activeBranchId(),id,false);owner(s,true);return s;}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Session current(UUID register){var a=require("sessions.read");repository.register(a.businessId(),a.activeBranchId(),register);var id=repository.unsettled(a.businessId(),a.activeBranchId(),register);if(id==null)throw new SetupException("CASH_SESSION_NOT_FOUND",404);return session(id);}
  @Transactional(timeout=20) public Result create(UUID key,RegisterInput input){
    var a=require("registers.manage");if(key==null||input==null)throw new SetupException("INVALID_CASH_INPUT",422);var code=text(input.code(),32).toUpperCase(Locale.ROOT);if(!code.matches("[A-Z0-9][A-Z0-9_-]{0,31}"))throw new SetupException("INVALID_REGISTER_CODE",422);var i=new RegisterInput(code,text(input.name(),200),text(input.reason(),500));Runnable auth=()->require("registers.manage");
    var result=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"CASH_REGISTER_CREATE",key,"BRANCH",a.activeBranchId(),0,hash(i)),auth,()->{var rows=repository.registers(a.businessId(),a.activeBranchId());if(rows.size()>=100)throw new SetupException("CASH_REGISTER_LIMIT",409);if(rows.stream().anyMatch(r->r.code().equals(code)))throw new SetupException("CASH_REGISTER_CODE_EXISTS",409);var id=UUID.randomUUID();var at=now();repository.register(a.businessId(),new Register(id,a.activeBranchId(),code,i.name(),i.reason(),a.userId(),at,0));event(new Event(UUID.randomUUID(),"CASH_REGISTER_CREATED",id,null,null,a.userId(),-1,0,i.reason(),at));return new LocalCommandExecutor.ResultReference("CASH_REGISTER",id,0);});auth.run();return new Result(result.resourceId(),0,"REGISTERED");
  }
  @Transactional(timeout=20) public Result open(UUID key,UUID register,long expected,OpenInput input){
    var a=require("sessions.open");valid(key,expected);if(input==null)throw new SetupException("INVALID_CASH_INPUT",422);var i=new OpenInput(money(input.openingFloat()),text(input.reason(),500));Runnable auth=()->{require("sessions.open");repository.register(a.businessId(),a.activeBranchId(),register);};
    var result=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"CASH_SESSION_OPEN",key,"CASH_REGISTER",register,expected,hash(i)),auth,()->{var at=now();var context=contexts.captureForWrite(at);var r=repository.register(a.businessId(),a.activeBranchId(),register);if(r.version()!=expected)throw new SetupException("VERSION_MISMATCH",412);if(repository.unsettled(a.businessId(),a.activeBranchId(),register)!=null)throw new SetupException("CASH_REGISTER_UNSETTLED",409);var id=UUID.randomUUID();repository.open(a.businessId(),new Session(id,a.activeBranchId(),register,a.userId(),i.openingFloat(),context.contextId(),context.contextVersion(),context.currencyCode(),context.currencyScale(),context.timezone(),at.atZone(ZoneId.of(context.timezone())).toLocalDate(),at,i.reason(),"OPEN",0));event(new Event(UUID.randomUUID(),"CASH_SESSION_OPENED",register,id,null,a.userId(),-1,0,i.reason(),at));return new LocalCommandExecutor.ResultReference("CASH_SESSION_OPEN",id,0);});auth.run();return new Result(result.resourceId(),0,"OPEN");
  }
  @Transactional(timeout=20) public Result stop(UUID key,UUID id,long expected,Reason input){
    var a=require("sessions.stop");valid(key,expected);if(input==null)throw new SetupException("INVALID_CASH_INPUT",422);var reason=text(input.reason(),500);Runnable auth=()->{require("sessions.stop");var s=repository.session(a.businessId(),a.activeBranchId(),id,false);if(!s.ownerId().equals(a.userId()))require("sessions.stop_any");};
    var result=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"CASH_SESSION_STOP",key,"CASH_SESSION",id,expected,hash(new Reason(reason))),auth,()->{var s=repository.session(a.businessId(),a.activeBranchId(),id,true);if(s.version()!=expected)throw new SetupException("VERSION_MISMATCH",412);if(!s.status().equals("OPEN"))throw new SetupException("CASH_SESSION_NOT_OPEN",409);repository.stop(a.businessId(),a.activeBranchId(),id,expected);event(new Event(UUID.randomUUID(),"CASH_SESSION_STOPPED",s.registerId(),id,null,a.userId(),0,1,reason,now()));return new LocalCommandExecutor.ResultReference("CASH_SESSION_STOPPED",id,1);});auth.run();return new Result(result.resourceId(),1,"STOPPED");
  }
  void event(Event e){var a=ActiveBranchAccess.actor();repository.event(a.businessId(),a.activeBranchId(),e);audit.appendCashChange(new AuditRecorder.CashChange(a.businessId(),a.activeBranchId(),a.userId(),a.authorizationEpoch(),e.id(),e.action()));}
  String hash(Object x){return LocalCommandExecutor.hashCanonicalPayload("pos-cash-v1:"+json.writeValueAsString(x));}
  static Instant now(){return Instant.now().truncatedTo(ChronoUnit.MICROS);}
  static void valid(UUID key,long v){if(key==null||v<0||v==Long.MAX_VALUE)throw new SetupException("INVALID_CASH_INPUT",422);}
  static String text(String s,int n){if(s==null||s.isBlank()||s.length()>n||s.codePoints().anyMatch(Character::isISOControl))throw new SetupException("INVALID_CASH_INPUT",422);return s.strip();}
  static String money(String s){if(s==null||!s.matches("(?:0|[1-9][0-9]{0,16})(?:\\.[0-9]{1,2})?"))throw new SetupException("INVALID_CASH_AMOUNT",422);return new BigDecimal(s).setScale(2).toPlainString();}
}
