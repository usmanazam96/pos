package com.pos.catalog.api;
import com.pos.catalog.application.*;
import com.pos.catalog.application.CatalogReadinessModels.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/catalog")
public class CatalogReadinessController {
 private final CatalogReadinessScopeService scopes;private final CatalogReadinessIssuer issuer;
 public CatalogReadinessController(CatalogReadinessScopeService scopes,CatalogReadinessIssuer issuer){this.scopes=scopes;this.issuer=issuer;}
 @PostMapping("/products/{id}/readiness/coverage") public ResponseEntity<Result> create(@PathVariable("id")UUID id,@RequestBody CoverageInput input,HttpServletRequest r){CatalogController.queryParameters(r,Set.of());var v=scopes.create(CatalogController.commandKey(r),id,CatalogController.expectedVersion(r),input);return response(201).header("Location","/api/v1/catalog/readiness/coverage/"+v.id()).eTag(tag(v.version())).body(v);}
 @GetMapping("/products/{id}/readiness/coverage") public ResponseEntity<CoveragePage> list(@PathVariable("id")UUID id,@RequestParam(name="after",required=false)UUID after,HttpServletRequest r){CatalogController.queryParameters(r,Set.of("after"));if(r.getParameterMap().containsKey("after")&&after==null)throw new CatalogException("INVALID_QUERY",400);return response(200).body(scopes.list(id,after));}
 @GetMapping("/products/{id}/readiness/coverage/current") public ResponseEntity<Scope> current(@PathVariable("id")UUID id,HttpServletRequest r){CatalogController.queryParameters(r,Set.of());return response(200).body(scopes.current(id));}
 @GetMapping("/readiness/coverage/{id}") public ResponseEntity<Coverage> get(@PathVariable("id")UUID id,HttpServletRequest r){CatalogController.queryParameters(r,Set.of());var v=scopes.get(id);return response(200).eTag(tag(v.version())).body(v);}
 @GetMapping("/readiness/coverage/{id}/history") public ResponseEntity<List<Event>> history(@PathVariable("id")UUID id,HttpServletRequest r){CatalogController.queryParameters(r,Set.of());return response(200).body(scopes.history(id));}
 @PostMapping("/readiness/coverage/{id}/approve") public ResponseEntity<Result> approve(@PathVariable("id")UUID id,@RequestBody Reason input,HttpServletRequest r){return transition(id,input,r,true);}
 @PostMapping("/readiness/coverage/{id}/withdraw") public ResponseEntity<Result> withdraw(@PathVariable("id")UUID id,@RequestBody Reason input,HttpServletRequest r){return transition(id,input,r,false);}
 @PostMapping("/products/{id}/readiness/decisions") public ResponseEntity<Result> issue(@PathVariable("id")UUID id,@RequestBody IssueInput input,HttpServletRequest r){CatalogController.queryParameters(r,Set.of());var v=issuer.issue(CatalogController.commandKey(r),id,CatalogController.expectedVersion(r),input);return response(201).header("Location","/api/v1/catalog/readiness/decisions/"+v.id()).body(v);}
 @GetMapping("/readiness/decisions/{id}") public ResponseEntity<Bundle> decision(@PathVariable("id")UUID id,HttpServletRequest r){CatalogController.queryParameters(r,Set.of());return response(200).body(issuer.get(id));}
 private ResponseEntity<Result> transition(UUID id,Reason i,HttpServletRequest r,boolean approve){CatalogController.queryParameters(r,Set.of());var v=scopes.transition(CatalogController.commandKey(r),id,CatalogController.expectedVersion(r),i,approve);return response(200).eTag(tag(v.version())).body(v);}
 private static String tag(long v){return "\""+v+"\"";}
 private static ResponseEntity.BodyBuilder response(int status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);}
}
