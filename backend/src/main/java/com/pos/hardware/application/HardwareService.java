package com.pos.hardware.application;
import com.pos.hardware.application.HardwareModels.*;
import com.pos.hardware.infrastructure.HardwareRepository;
import com.pos.access.application.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;
@Service
public class HardwareService {
  private final HardwareRepository repository; private final AccessPolicy access; private final HardwarePosSource sources;
  private final ScannerIdentity identities; private final LocalCommandExecutor commands; private final AuditRecorder audit; private final JsonMapper json;
  public HardwareService(HardwareRepository repository,AccessPolicy access,HardwarePosSource sources,ScannerIdentity identities,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json){this.repository=repository;this.access=access;this.sources=sources;this.identities=identities;this.commands=commands;this.audit=audit;this.json=json;}
  private BrowserActor require(String permission){var a=ActiveBranchAccess.actor();ActiveBranchAccess.require(access,a,"hardware."+permission,"hardware",permission.replace('.','_').toUpperCase(Locale.ROOT));return a;}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public List<Device> devices(UUID register){var a=require("devices.read");sources.requireRegister(register);return repository.devices(a.businessId(),a.activeBranchId(),register);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Device device(UUID id){var a=require("devices.read");return repository.device(a.businessId(),a.activeBranchId(),id);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public List<Event> deviceHistory(UUID id){var d=device(id);var a=ActiveBranchAccess.actor();return repository.history(a.businessId(),a.activeBranchId(),d.id(),false);}
  @Transactional(timeout=20) public Result register(UUID key,RegisterInput input){
    var a=require("devices.manage");valid(key,0);if(input==null||input.registerId()==null||input.kind()==null)throw error("INVALID_HARDWARE_INPUT",422);
    var i=new RegisterInput(input.registerId(),input.kind(),text(input.code(),32).toUpperCase(Locale.ROOT),text(input.name(),200),text(input.model(),200),text(input.reason(),500));
    if(!i.code().matches("[A-Z0-9][A-Z0-9_-]{0,31}"))throw error("INVALID_DEVICE_CODE",422);
    Runnable auth=()->{require("devices.manage");sources.requireRegister(i.registerId());};
    var result=commands.execute(command(a,key,"HARDWARE_DEVICE_REGISTER","CASH_REGISTER",i.registerId(),0,i),auth,()->{
      if(repository.codeExists(a.businessId(),a.activeBranchId(),i.code()))throw error("DEVICE_CODE_RESERVED",409);
      var rows=repository.devices(a.businessId(),a.activeBranchId(),i.registerId());if(rows.size()>=100)throw error("DEVICE_HISTORY_LIMIT",409);
      if(rows.stream().anyMatch(d->d.kind()==i.kind()&&d.status().equals("REGISTERED")))throw error("REGISTER_DEVICE_ALREADY_BOUND",409);
      var id=UUID.randomUUID();var d=new Device(id,a.activeBranchId(),i.registerId(),i.kind(),i.kind()==Kind.SCANNER?"HID_KEYBOARD":"BROWSER_DIALOG",i.code(),i.name(),i.model(),"REGISTERED",0,a.userId(),now(),i.reason(),"DECLARED_MANUAL_CHANNEL_ONLY");
      repository.insert(a.businessId(),d);event(d.id(),null,"DEVICE_REGISTERED",-1,0,i.reason(),null);return ref("HARDWARE_DEVICE",id,0);
    });auth.run();return new Result(result.resourceId(),result.resourceVersion(),"REGISTERED",null);
  }
  @Transactional(timeout=20) public Result withdraw(UUID key,UUID id,long expected,Reason input){
    var a=require("devices.manage");valid(key,expected);var reason=reason(input);Runnable auth=()->{require("devices.manage");repository.device(a.businessId(),a.activeBranchId(),id);};
    var result=commands.execute(command(a,key,"HARDWARE_DEVICE_WITHDRAW","HARDWARE_DEVICE",id,expected,new Reason(reason)),auth,()->{var d=repository.device(a.businessId(),a.activeBranchId(),id);version(expected,d.version());if(!d.status().equals("REGISTERED"))throw error("DEVICE_WITHDRAWN",409);repository.withdraw(a.businessId(),a.activeBranchId(),id);event(id,null,"DEVICE_WITHDRAWN",0,1,reason,null);return ref("HARDWARE_DEVICE",id,1);});auth.run();return new Result(result.resourceId(),result.resourceVersion(),"WITHDRAWN",null);
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public ScannerIdentity.Identity resolve(UUID id,ScanInput input){
    var a=require("scanner.use");var d=repository.device(a.businessId(),a.activeBranchId(),id);active(d,Kind.SCANNER,d.registerId());sources.requireOwnedOpenRegister(d.registerId());
    if(input==null)throw error("INVALID_SCAN_INPUT",422);return identities.resolve(input.rawValue(),input.symbology());
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Discovery discover(UUID invoice){var a=require("print.read");var source=sources.receipt(invoice);var rows=repository.jobs(a.businessId(),a.activeBranchId(),source.invoiceId());return new Discovery(invoice,source.version(),rows.isEmpty()?"notRequested":"jobs",rows);}
  private HardwarePosSource.Document bound(Job j){var d=sources.receipt(j.invoiceId());if(d.version()!=j.receiptVersion()||!d.digest().equals(j.receiptDigest())||!d.registerId().equals(j.registerId()))throw error("RECEIPT_SOURCE_MISMATCH",409);return d;}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Job job(UUID id){var a=require("print.read");var j=repository.job(a.businessId(),a.activeBranchId(),id);bound(j);return j;}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public List<Event> jobHistory(UUID id){var j=job(id);var a=ActiveBranchAccess.actor();return repository.history(a.businessId(),a.activeBranchId(),j.id(),true);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Artifact artifact(UUID id){var j=job(id);if(!j.state().equals("DELIVERY_UNCERTAIN"))throw error("PRINT_HANDOFF_REQUIRED",409);var source=bound(j);return new Artifact(j.id(),j.copyNumber(),j.originalJobId(),j.copyNumber()==0?"ORIGINAL":"COPY "+j.copyNumber(),j.receiptDigest(),j.channel(),j.templateVersion(),json.readTree(source.receiptJson()),"BROWSER_HANDOFF_ONLY_NOT_PHYSICAL_OUTPUT");}
  @Transactional(timeout=20) public Result request(UUID key,UUID invoice,long expected,PrintInput input){
    var a=require("print.request");valid(key,expected);if(input==null||input.deviceId()==null)throw error("INVALID_PRINT_INPUT",422);var i=new PrintInput(input.deviceId(),text(input.reason(),500));Runnable auth=()->{require("print.request");sources.receipt(invoice);};
    var result=commands.execute(command(a,key,"RECEIPT_PRINT_REQUEST","CASH_INVOICE",invoice,expected,i),auth,()->{
      var source=sources.receipt(invoice);version(expected,source.version());var existing=repository.jobs(a.businessId(),a.activeBranchId(),invoice);if(!existing.isEmpty())throw error("ORIGINAL_PRINT_JOB_EXISTS",409);
      var d=repository.device(a.businessId(),a.activeBranchId(),i.deviceId());active(d,Kind.RECEIPT_PRINTER,source.registerId());var j=queued(source,d,0,null,false,null,i.reason());repository.insert(a.businessId(),j);event(d.id(),j.id(),"PRINT_REQUESTED",-1,0,i.reason(),null);return ref("RECEIPT_PRINT_JOB",j.id(),0);
    });auth.run();return printResult(a,result,"QUEUED");
  }
  @Transactional(timeout=20) public Result handoff(UUID key,UUID id,long expected,Reason input){
    var a=require("print.handoff");valid(key,expected);var reason=reason(input);Runnable auth=()->{require("print.handoff");bound(repository.job(a.businessId(),a.activeBranchId(),id));};
    var result=commands.execute(command(a,key,"RECEIPT_PRINT_HANDOFF","RECEIPT_PRINT_JOB",id,expected,new Reason(reason)),auth,()->{
      var j=repository.job(a.businessId(),a.activeBranchId(),id);version(expected,j.version());if(!j.state().equals("QUEUED"))throw error("PRINT_DELIVERY_UNCERTAIN",409);
      active(repository.device(a.businessId(),a.activeBranchId(),j.deviceId()),Kind.RECEIPT_PRINTER,j.registerId());
      var attempt=UUID.randomUUID();repository.handoff(a.businessId(),a.activeBranchId(),id,attempt);event(j.deviceId(),id,"PRINT_HANDOFF",0,1,reason,attempt);return ref("RECEIPT_PRINT_JOB",id,1);
    });auth.run();return printResult(a,result,"DELIVERY_UNCERTAIN");
  }
  @Transactional(timeout=20) public Result copy(UUID key,UUID original,long expected,CopyInput input){
    var a=require("print.copy");valid(key,expected);if(input==null||input.deviceId()==null||input.acknowledgeUncertainDelivery()==null)throw error("INVALID_PRINT_COPY_INPUT",422);var i=new CopyInput(input.deviceId(),input.acknowledgeUncertainDelivery(),text(input.reason(),500));Runnable auth=()->{require("print.copy");bound(repository.job(a.businessId(),a.activeBranchId(),original));};
    var result=commands.execute(command(a,key,"RECEIPT_PRINT_COPY","RECEIPT_PRINT_JOB",original,expected,i),auth,()->{
      var root=repository.job(a.businessId(),a.activeBranchId(),original);version(expected,root.version());if(root.copyNumber()!=0)throw error("ORIGINAL_PRINT_JOB_REQUIRED",409);
      if(root.state().equals("DELIVERY_UNCERTAIN")&&!i.acknowledgeUncertainDelivery())throw error("UNCERTAIN_DELIVERY_ACKNOWLEDGEMENT_REQUIRED",409);
      var source=bound(root);var rows=repository.jobs(a.businessId(),a.activeBranchId(),root.invoiceId());if(rows.size()>=100)throw error("PRINT_COPY_LIMIT",409);
      var d=repository.device(a.businessId(),a.activeBranchId(),i.deviceId());active(d,Kind.RECEIPT_PRINTER,source.registerId());var j=queued(source,d,rows.getLast().copyNumber()+1,root.id(),i.acknowledgeUncertainDelivery(),expected,i.reason());repository.insert(a.businessId(),j);event(d.id(),j.id(),"PRINT_COPY_REQUESTED",-1,0,i.reason(),null);return ref("RECEIPT_PRINT_JOB",j.id(),0);
    });auth.run();return printResult(a,result,"QUEUED");
  }
  private Result printResult(BrowserActor a,LocalCommandExecutor.ResultReference r,String status){var j=repository.job(a.businessId(),a.activeBranchId(),r.resourceId());return new Result(r.resourceId(),r.resourceVersion(),status,j.copyNumber());}
  private Job queued(HardwarePosSource.Document s,Device d,int copy,UUID original,boolean acknowledged,Long observed,String reason){var a=ActiveBranchAccess.actor();return new Job(UUID.randomUUID(),a.activeBranchId(),s.invoiceId(),s.registerId(),d.id(),s.version(),s.digest(),copy,original,acknowledged,observed,"QUEUED",0,null,0,a.userId(),now(),reason,"BROWSER_DIALOG",1);}
  private void event(UUID device,UUID job,String action,long from,long to,String reason,UUID eventId){var a=ActiveBranchAccess.actor();var e=new Event(eventId==null?UUID.randomUUID():eventId,device,job,action,from,to,a.userId(),now(),reason);repository.event(a.businessId(),a.activeBranchId(),e);audit.appendHardwareChange(new AuditRecorder.HardwareChange(a.businessId(),a.activeBranchId(),a.userId(),a.authorizationEpoch(),e.id()));}
  private LocalCommandExecutor.Command command(BrowserActor a,UUID key,String op,String type,UUID id,long version,Object input){return new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),op,key,type,id,version,LocalCommandExecutor.hashCanonicalPayload("hardware-manual-v1:"+json.writeValueAsString(input)));}
  private static LocalCommandExecutor.ResultReference ref(String type,UUID id,long v){return new LocalCommandExecutor.ResultReference(type,id,v);}
  private static void active(Device d,Kind kind,UUID register){if(!d.status().equals("REGISTERED"))throw error("DEVICE_WITHDRAWN",409);if(d.kind()!=kind||!d.registerId().equals(register))throw error("DEVICE_REGISTER_MISMATCH",409);}
  private static void valid(UUID key,long v){if(key==null||v<0||v==Long.MAX_VALUE)throw error("INVALID_HARDWARE_COMMAND",422);}
  private static void version(long expected,long actual){if(expected!=actual)throw error("VERSION_MISMATCH",412);}
  private static String reason(Reason i){if(i==null)throw error("INVALID_HARDWARE_INPUT",422);return text(i.reason(),500);}
  private static String text(String value,int limit){if(value==null||value.isBlank()||value.length()>limit||value.codePoints().anyMatch(Character::isISOControl))throw error("INVALID_HARDWARE_INPUT",422);return value.strip();}
  private static Instant now(){return Instant.now().truncatedTo(ChronoUnit.MICROS);}
  private static SetupException error(String code,int status){return new SetupException(code,status);}
}
