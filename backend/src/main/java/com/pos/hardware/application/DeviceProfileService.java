package com.pos.hardware.application;

import com.pos.access.application.*;
import com.pos.hardware.application.DeviceProfileModels.*;
import com.pos.hardware.application.HardwareModels.Reason;
import com.pos.hardware.infrastructure.*;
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
public class DeviceProfileService {
  private final DeviceProfileRepository rows;
  private final HardwareRepository devices;
  private final AccessPolicy access;
  private final LocalCommandExecutor commands;
  private final AuditRecorder audit;
  private final JsonMapper json;
  private final Clock clock;
  @org.springframework.beans.factory.annotation.Autowired
  public DeviceProfileService(DeviceProfileRepository rows,HardwareRepository devices,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json) {
    this(rows,devices,access,commands,audit,json,Clock.systemUTC());
  }
  DeviceProfileService(DeviceProfileRepository rows,HardwareRepository devices,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json,Clock clock) {
    this.rows=rows;this.devices=devices;this.access=access;this.commands=commands;this.audit=audit;this.json=json;this.clock=clock;
  }
  private BrowserActor require(String action) {
    var a=ActiveBranchAccess.actor();ActiveBranchAccess.require(access,a,"hardware.profiles."+action,"hardware","PROFILES_"+action.toUpperCase(Locale.ROOT));return a;
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public Profile get(UUID id) { var a=require("read");return rows.get(a.businessId(),a.activeBranchId(),id); }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public List<Profile> list(UUID device) { var a=require("read");devices.device(a.businessId(),a.activeBranchId(),device);return rows.list(a.businessId(),a.activeBranchId(),device); }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public List<Event> history(UUID id) { var a=require("read");rows.get(a.businessId(),a.activeBranchId(),id);return rows.history(a.businessId(),a.activeBranchId(),id); }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public Review review(UUID id) {
    var a=require("read");var p=rows.get(a.businessId(),a.activeBranchId(),id);var d=devices.device(a.businessId(),a.activeBranchId(),p.deviceId());var at=now();
    var code=!d.status().equals("REGISTERED")?"DEVICE_WITHDRAWN":!p.status().equals("APPROVED")?"PROFILE_"+p.status():!at.isBefore(p.validUntil())?"PROFILE_EXPIRED":"REVIEWED_OPERATOR_EVIDENCE";
    return new Review(id,d.id(),p.status(),p.version(),code,at,"DECLARED_CHANNEL_REVIEW_ONLY_NOT_DEVICE_ACK");
  }
  @Transactional(timeout=20)
  public HardwareModels.Result create(UUID key,Input raw) {
    var a=require("manage");valid(key,0);var i=normalize(raw);
    Runnable auth=()->{require("manage");devices.device(a.businessId(),a.activeBranchId(),i.deviceId());};
    var result=commands.execute(command(a,key,"DEVICE_PROFILE_DRAFT","HARDWARE_DEVICE",i.deviceId(),0,i),auth,()->{
      var d=devices.device(a.businessId(),a.activeBranchId(),i.deviceId());active(d);
      if((d.kind()==HardwareModels.Kind.SCANNER)!=(i.preset()==Preset.HID_BASE_UNIT_V1))throw error("DEVICE_PROFILE_MISMATCH",409);
      var at=now();if(i.testedAt().isAfter(at)||!i.validUntil().isAfter(at))throw error("INVALID_PROFILE_TEST_WINDOW",422);
      if(rows.list(a.businessId(),a.activeBranchId(),d.id()).size()>=100)throw error("DEVICE_PROFILE_HISTORY_LIMIT",409);
      var p=new Profile(UUID.randomUUID(),a.activeBranchId(),d.id(),i.preset(),i.environment(),i.evidenceReference(),i.evidenceDigest(),i.testedAt(),i.validUntil(),i.passedChecks(),"DRAFT",0,a.userId(),at,i.reason());
      rows.insert(a.businessId(),p);event(a,p.id(),"PROFILE_DRAFTED",-1,0,i.reason(),at);return ref(p.id(),0);
    });auth.run();return result(result,"DRAFT");
  }
  @Transactional(timeout=20)
  public HardwareModels.Result approve(UUID key,UUID id,long expected,Reason input) { return transition(key,id,expected,input,true); }
  @Transactional(timeout=20)
  public HardwareModels.Result withdraw(UUID key,UUID id,long expected,Reason input) { return transition(key,id,expected,input,false); }
  private HardwareModels.Result transition(UUID key,UUID id,long expected,Reason input,boolean approve) {
    var a=require(approve?"approve":"withdraw");valid(key,expected);var reason=text(input==null?null:input.reason(),500);var op=approve?"DEVICE_PROFILE_APPROVE":"DEVICE_PROFILE_WITHDRAW";
    Runnable auth=()->{require(approve?"approve":"withdraw");rows.get(a.businessId(),a.activeBranchId(),id);};
    var result=commands.execute(command(a,key,op,"DEVICE_PROFILE",id,expected,new Reason(reason)),auth,()->{
      var p=rows.get(a.businessId(),a.activeBranchId(),id);if(p.version()!=expected)throw error("VERSION_MISMATCH",412);
      if(p.status().equals("WITHDRAWN")||(approve&&!p.status().equals("DRAFT")))throw error("INVALID_PROFILE_STATE",409);
      if(approve) {
        if(a.userId().equals(p.createdBy()))throw error("INDEPENDENT_PROFILE_REVIEW_REQUIRED",409);
        active(devices.device(a.businessId(),a.activeBranchId(),p.deviceId()));if(!now().isBefore(p.validUntil()))throw error("PROFILE_EXPIRED",409);
      }
      rows.transition(a.businessId(),a.activeBranchId(),id,expected,approve?"APPROVED":"WITHDRAWN");
      event(a,id,approve?"PROFILE_APPROVED":"PROFILE_WITHDRAWN",expected,expected+1,reason,now());return ref(id,expected+1);
    });auth.run();return result(result,approve?"APPROVED":"WITHDRAWN");
  }
  private Input normalize(Input i) {
    if(i==null||i.deviceId()==null||i.preset()==null||i.testedAt()==null||i.validUntil()==null||i.passedChecks()==null)throw error("INVALID_DEVICE_PROFILE",422);
    var required=i.preset()==Preset.BROWSER_A4_RECEIPT_V1?Set.of(Check.FULL_RECEIPT_READABLE,Check.TOTALS_AND_COPY_LABEL,Check.PAPER_ALIGNMENT):Set.of(Check.BASE_BARCODE_EXACT,Check.UNKNOWN_CODE_REFUSED,Check.ALTERNATE_UNIT_REFUSED);
    if(!i.passedChecks().equals(required))throw error("PROFILE_TEST_CHECKS_REQUIRED",422);
    var digest=text(i.evidenceDigest(),64);if(!digest.matches("[0-9a-f]{64}"))throw error("INVALID_PROFILE_EVIDENCE_DIGEST",422);
    if(!i.validUntil().isAfter(i.testedAt())||i.testedAt().getNano()%1000!=0||i.validUntil().getNano()%1000!=0)throw error("INVALID_PROFILE_TEST_WINDOW",422);
    return new Input(i.deviceId(),i.preset(),text(i.environment(),500),text(i.evidenceReference(),200),digest,i.testedAt(),i.validUntil(),Set.copyOf(required),text(i.reason(),500));
  }
  private void event(BrowserActor a,UUID id,String action,long from,long to,String reason,Instant at) {
    var e=new Event(UUID.randomUUID(),id,a.userId(),action,from,to,at,reason);rows.event(a.businessId(),a.activeBranchId(),e);
    audit.appendHardwareChange(new AuditRecorder.HardwareChange(a.businessId(),a.activeBranchId(),a.userId(),a.authorizationEpoch(),e.id()));
  }
  private LocalCommandExecutor.Command command(BrowserActor a,UUID key,String op,String type,UUID id,long version,Object input) {
    // Canonical checks order is independent of JSON set iteration order.
    var canonical=input instanceof Input i?List.of(i.deviceId(),i.preset(),i.environment(),i.evidenceReference(),i.evidenceDigest(),i.testedAt().toString(),i.validUntil().toString(),DeviceProfileRepository.checks(i.passedChecks()),i.reason()):input;
    return new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),op,key,type,id,version,LocalCommandExecutor.hashCanonicalPayload("device-profile-v1:"+json.writeValueAsString(canonical)));
  }
  private static HardwareModels.Result result(LocalCommandExecutor.ResultReference r,String status) { return new HardwareModels.Result(r.resourceId(),r.resourceVersion(),status,null); }
  private static LocalCommandExecutor.ResultReference ref(UUID id,long v) { return new LocalCommandExecutor.ResultReference("DEVICE_PROFILE",id,v); }
  private static void active(HardwareModels.Device d) { if(!d.status().equals("REGISTERED"))throw error("DEVICE_WITHDRAWN",409); }
  private static void valid(UUID key,long v) { if(key==null||v<0||v==Long.MAX_VALUE)throw error("INVALID_HARDWARE_COMMAND",422); }
  private static String text(String s,int max) { if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw error("INVALID_DEVICE_PROFILE",422);return s.strip(); }
  private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
  private static SetupException error(String code,int status) { return new SetupException(code,status); }
}
