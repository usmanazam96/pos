package com.pos.inventory.api;
import com.pos.inventory.application.*;
import com.pos.inventory.application.OperationalEligibilityModels.*;
import com.pos.platform.api.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/inventory")
public class OperationalEligibilityController {
  private final OperationalEligibilityService service;
  public OperationalEligibilityController(OperationalEligibilityService service){this.service=service;}
  @PostMapping("/eligibility/{locationId}/{variantId}") public ResponseEntity<Result> create(@PathVariable("locationId")UUID location,@PathVariable("variantId")UUID variant,@RequestBody Input input,HttpServletRequest r){SetupRequests.noQuery(r);var v=service.create(SetupRequests.key(r),location,variant,version(r),input);return response(201).header("Location","/api/v1/inventory/eligibility/reviews/"+v.id()).eTag(tag(v.version())).body(v);}
  @GetMapping("/eligibility/reviews/{id}") public ResponseEntity<Review> get(@PathVariable("id")UUID id,HttpServletRequest r){SetupRequests.noQuery(r);var v=service.get(id);return response(200).eTag(tag(v.version())).body(v);}
  @GetMapping("/eligibility/reviews/{id}/history") public ResponseEntity<List<Event>> history(@PathVariable("id")UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(service.history(id));}
  @PostMapping("/eligibility/reviews/{id}/approve") public ResponseEntity<Result> approve(@PathVariable("id")UUID id,@RequestBody Reason input,HttpServletRequest r){return transition(id,input,r,true);}
  @PostMapping("/eligibility/reviews/{id}/withdraw") public ResponseEntity<Result> withdraw(@PathVariable("id")UUID id,@RequestBody Reason input,HttpServletRequest r){return transition(id,input,r,false);}
  @GetMapping("/availability/{locationId}/{variantId}") public ResponseEntity<Availability> read(@PathVariable("locationId")UUID location,@PathVariable("variantId")UUID variant,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(service.read(location,variant));}
  private ResponseEntity<Result> transition(UUID id,Reason input,HttpServletRequest r,boolean approve){SetupRequests.noQuery(r);var v=service.transition(SetupRequests.key(r),id,version(r),input,approve);return response(200).eTag(tag(v.version())).body(v);}
  private static long version(HttpServletRequest r){var h=Collections.list(r.getHeaders(HttpHeaders.IF_MATCH));if(h.isEmpty())throw new SetupException("IF_MATCH_REQUIRED",428);if(h.size()!=1||!h.getFirst().matches("\"[0-9]{1,18}\""))throw new SetupException("INVALID_IF_MATCH",400);return Long.parseLong(h.getFirst().substring(1,h.getFirst().length()-1));}
  private static String tag(long v){return "\""+v+"\"";}
  private static ResponseEntity.BodyBuilder response(int code){return ResponseEntity.status(code).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);}
}
