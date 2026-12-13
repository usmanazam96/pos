package com.pos.hardware.api;
import com.pos.hardware.application.*;
import com.pos.hardware.application.DeviceProfileModels.*;
import com.pos.hardware.application.HardwareModels.Reason;
import com.pos.hardware.application.HardwareModels.Result;
import com.pos.platform.api.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/hardware")
public class DeviceProfileController {
  private final DeviceProfileService service;
  public DeviceProfileController(DeviceProfileService service) { this.service=service; }
  @PostMapping("/device-profiles") public ResponseEntity<Result> create(@RequestBody Input input,HttpServletRequest r) { SetupRequests.noQuery(r);var v=service.create(SetupRequests.key(r),input);return response(201).eTag(tag(v.version())).header("Location","/api/v1/hardware/device-profiles/"+v.id()).body(v); }
  @GetMapping("/devices/{id}/profiles") public ResponseEntity<List<Profile>> list(@PathVariable UUID id,HttpServletRequest r) { SetupRequests.noQuery(r);return response(200).body(service.list(id)); }
  @GetMapping("/device-profiles/{id}") public ResponseEntity<Profile> get(@PathVariable UUID id,HttpServletRequest r) { SetupRequests.noQuery(r);var v=service.get(id);return response(200).eTag(tag(v.version())).body(v); }
  @GetMapping("/device-profiles/{id}/history") public ResponseEntity<List<Event>> history(@PathVariable UUID id,HttpServletRequest r) { SetupRequests.noQuery(r);return response(200).body(service.history(id)); }
  @GetMapping("/device-profiles/{id}/review") public ResponseEntity<Review> review(@PathVariable UUID id,HttpServletRequest r) { SetupRequests.noQuery(r);return response(200).body(service.review(id)); }
  @PostMapping("/device-profiles/{id}/approve") public ResponseEntity<Result> approve(@PathVariable UUID id,@RequestBody Reason input,HttpServletRequest r) { SetupRequests.noQuery(r);var v=service.approve(SetupRequests.key(r),id,version(r),input);return response(200).eTag(tag(v.version())).body(v); }
  @PostMapping("/device-profiles/{id}/withdraw") public ResponseEntity<Result> withdraw(@PathVariable UUID id,@RequestBody Reason input,HttpServletRequest r) { SetupRequests.noQuery(r);var v=service.withdraw(SetupRequests.key(r),id,version(r),input);return response(200).eTag(tag(v.version())).body(v); }
  private static long version(HttpServletRequest r){var headers=Collections.list(r.getHeaders(HttpHeaders.IF_MATCH));if(headers.isEmpty())throw new SetupException("IF_MATCH_REQUIRED",428);if(headers.size()!=1||!headers.getFirst().matches("\"[0-9]{1,18}\""))throw new SetupException("INVALID_IF_MATCH",400);return Long.parseLong(headers.getFirst().substring(1,headers.getFirst().length()-1));}
  private static String tag(long v){return "\""+v+"\"";}
  private static ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);}
}
