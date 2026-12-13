package com.pos.hardware.api;
import com.pos.hardware.application.*;
import com.pos.hardware.application.HardwareModels.*;
import com.pos.platform.api.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/hardware")
public class HardwareController {
  private final HardwareService service;
  public HardwareController(HardwareService service){this.service=service;}
  @PostMapping("/devices") public ResponseEntity<Result> register(@RequestBody RegisterInput input,HttpServletRequest r){SetupRequests.noQuery(r);var result=service.register(SetupRequests.key(r),input);return response(201).eTag(tag(result.version())).header("Location","/api/v1/hardware/devices/"+result.id()).body(result);}
  @GetMapping("/devices/{id}") public ResponseEntity<Device> device(@PathVariable UUID id,HttpServletRequest r){SetupRequests.noQuery(r);var d=service.device(id);return response(200).eTag(tag(d.version())).body(d);}
  @GetMapping("/devices/{id}/history") public ResponseEntity<List<Event>> deviceHistory(@PathVariable UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(service.deviceHistory(id));}
  @GetMapping("/registers/{id}/devices") public ResponseEntity<List<Device>> devices(@PathVariable UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(service.devices(id));}
  @PostMapping("/devices/{id}/withdraw") public ResponseEntity<Result> withdraw(@PathVariable UUID id,@RequestBody Reason input,HttpServletRequest r){SetupRequests.noQuery(r);var v=service.withdraw(SetupRequests.key(r),id,version(r),input);return response(200).eTag(tag(v.version())).body(v);}
  @PostMapping("/devices/{id}/scan-resolution") public ResponseEntity<ScannerIdentity.Identity> scan(@PathVariable UUID id,@RequestBody ScanInput input,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(service.resolve(id,input));}
  @PostMapping("/receipts/{id}/print-jobs") public ResponseEntity<Result> request(@PathVariable UUID id,@RequestBody PrintInput input,HttpServletRequest r){SetupRequests.noQuery(r);var result=service.request(SetupRequests.key(r),id,version(r),input);return response(201).eTag(tag(result.version())).header("Location","/api/v1/hardware/print-jobs/"+result.id()).body(result);}
  @GetMapping("/receipts/{id}/print-jobs") public ResponseEntity<Discovery> discover(@PathVariable UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(service.discover(id));}
  @GetMapping("/print-jobs/{id}") public ResponseEntity<Job> job(@PathVariable UUID id,HttpServletRequest r){SetupRequests.noQuery(r);var j=service.job(id);return response(200).eTag(tag(j.version())).body(j);}
  @GetMapping("/print-jobs/{id}/history") public ResponseEntity<List<Event>> history(@PathVariable UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(service.jobHistory(id));}
  @PostMapping("/print-jobs/{id}/handoff") public ResponseEntity<Result> handoff(@PathVariable UUID id,@RequestBody Reason input,HttpServletRequest r){SetupRequests.noQuery(r);var v=service.handoff(SetupRequests.key(r),id,version(r),input);return response(200).eTag(tag(v.version())).body(v);}
  @PostMapping("/print-jobs/{id}/copies") public ResponseEntity<Result> copy(@PathVariable UUID id,@RequestBody CopyInput input,HttpServletRequest r){SetupRequests.noQuery(r);var v=service.copy(SetupRequests.key(r),id,version(r),input);return response(201).eTag(tag(v.version())).header("Location","/api/v1/hardware/print-jobs/"+v.id()).body(v);}
  @GetMapping("/print-jobs/{id}/artifact") public ResponseEntity<Artifact> artifact(@PathVariable UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(service.artifact(id));}
  private static long version(HttpServletRequest r){var headers=Collections.list(r.getHeaders(HttpHeaders.IF_MATCH));if(headers.isEmpty())throw new SetupException("IF_MATCH_REQUIRED",428);if(headers.size()!=1||!headers.getFirst().matches("\"[0-9]{1,18}\""))throw new SetupException("INVALID_IF_MATCH",400);return Long.parseLong(headers.getFirst().substring(1,headers.getFirst().length()-1));}
  private static String tag(long v){return "\""+v+"\"";}
  private static ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);}
}
