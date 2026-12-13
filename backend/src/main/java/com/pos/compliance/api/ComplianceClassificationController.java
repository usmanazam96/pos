package com.pos.compliance.api;

import com.pos.compliance.application.ComplianceClassificationService;
import com.pos.compliance.application.ComplianceClassificationModels.*;
import com.pos.platform.api.SetupRequests;
import com.pos.platform.api.SetupException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/compliance/classifications")
public class ComplianceClassificationController {
  private final ComplianceClassificationService service;
  public ComplianceClassificationController(ComplianceClassificationService service){this.service=service;}
  @PostMapping public ResponseEntity<Result> create(@RequestBody Input input,HttpServletRequest request) {
    SetupRequests.noQuery(request);var r=service.create(SetupRequests.key(request),input);return response(201).header(HttpHeaders.LOCATION,"/api/v1/compliance/classifications/"+r.id()).eTag(tag(r.version())).body(r);
  }
  @GetMapping public ResponseEntity<Page> list(@RequestParam(name="after",required=false) UUID after,HttpServletRequest request) {
    if(request.getParameterMap().containsKey("after")&&after==null)throw new SetupException("INVALID_QUERY",400);
    if(request.getParameterMap().keySet().stream().anyMatch(k->!k.equals("after"))||request.getParameterValues("after")!=null&&request.getParameterValues("after").length!=1)
      throw new SetupException("INVALID_QUERY",400);
    return response(200).body(service.list(after));
  }
  @GetMapping("/{id}") public ResponseEntity<Classification> get(@PathVariable("id") UUID id,HttpServletRequest request) {
    SetupRequests.noQuery(request);var r=service.get(id);return response(200).eTag(tag(r.version())).body(r);
  }
  @GetMapping("/{id}/history") public ResponseEntity<List<Event>> history(@PathVariable("id") UUID id,HttpServletRequest request) {
    SetupRequests.noQuery(request);return response(200).body(service.history(id));
  }
  @PostMapping("/{id}/approve") public ResponseEntity<Result> approve(@PathVariable("id") UUID id,@RequestBody Reason input,HttpServletRequest request) {
    SetupRequests.noQuery(request);var r=service.approve(SetupRequests.key(request),id,expected(request),input);return response(200).eTag(tag(r.version())).body(r);
  }
  @PostMapping("/{id}/withdraw") public ResponseEntity<Result> withdraw(@PathVariable("id") UUID id,@RequestBody Reason input,HttpServletRequest request) {
    SetupRequests.noQuery(request);var r=service.withdraw(SetupRequests.key(request),id,expected(request),input);return response(200).eTag(tag(r.version())).body(r);
  }
  @GetMapping("/products/{productId}/applicability")
  public ResponseEntity<Inspection> inspect(@PathVariable("productId") UUID productId,HttpServletRequest request){
    SetupRequests.noQuery(request);return response(200).body(service.inspect(productId));
  }
  private static long expected(HttpServletRequest request) {
    var values=Collections.list(request.getHeaders(HttpHeaders.IF_MATCH));
    if(values.isEmpty())throw new SetupException("PRECONDITION_REQUIRED",428);
    if(values.size()!=1||!values.getFirst().matches("\"[0-9]+\""))throw new SetupException("INVALID_PRECONDITION",400);
    try{return Long.parseLong(values.getFirst().substring(1,values.getFirst().length()-1));}catch(NumberFormatException e){throw new SetupException("INVALID_PRECONDITION",400);}
  }
  private static String tag(long version){return "\""+version+"\"";}
  private static ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);}
}
