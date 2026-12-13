package com.pos.pos.api;
import com.pos.pos.application.*;
import com.pos.pos.application.CashModels.*;
import com.pos.platform.api.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/pos")
public class CashController {
  private final CashSessionService sessions;private final CashPreparationService preparations;
  public CashController(CashSessionService sessions,CashPreparationService preparations){this.sessions=sessions;this.preparations=preparations;}
  @GetMapping("/cash-registers") public ResponseEntity<List<Register>> registers(HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(sessions.registers());}
  @PostMapping("/cash-registers") public ResponseEntity<Result> create(@RequestBody RegisterInput input,HttpServletRequest r){SetupRequests.noQuery(r);var v=sessions.create(SetupRequests.key(r),input);return response(201).header("Location","/api/v1/pos/cash-registers/"+v.id()).eTag(tag(v.version())).body(v);}
  @GetMapping("/cash-registers/{id}") public ResponseEntity<Register> register(@PathVariable("id")UUID id,HttpServletRequest r){SetupRequests.noQuery(r);var v=sessions.register(id);return response(200).eTag(tag(v.version())).body(v);}
  @GetMapping("/cash-registers/{id}/session") public ResponseEntity<Session> current(@PathVariable("id")UUID id,HttpServletRequest r){SetupRequests.noQuery(r);var v=sessions.current(id);return response(200).eTag(tag(v.version())).body(v);}
  @PostMapping("/cash-registers/{id}/sessions") public ResponseEntity<Result> open(@PathVariable("id")UUID id,@RequestBody OpenInput input,HttpServletRequest r){SetupRequests.noQuery(r);var v=sessions.open(SetupRequests.key(r),id,version(r),input);return response(201).header("Location","/api/v1/pos/cash-sessions/"+v.id()).eTag(tag(v.version())).body(v);}
  @GetMapping("/cash-sessions/{id}") public ResponseEntity<Session> session(@PathVariable("id")UUID id,HttpServletRequest r){SetupRequests.noQuery(r);var v=sessions.session(id);return response(200).eTag(tag(v.version())).body(v);}
  @PostMapping("/cash-sessions/{id}/stop") public ResponseEntity<Result> stop(@PathVariable("id")UUID id,@RequestBody Reason input,HttpServletRequest r){SetupRequests.noQuery(r);var v=sessions.stop(SetupRequests.key(r),id,version(r),input);return response(200).eTag(tag(v.version())).body(v);}
  @PostMapping("/cash-sessions/{id}/preparations") public ResponseEntity<Result> prepare(@PathVariable("id")UUID id,@RequestBody PrepareInput input,HttpServletRequest r){SetupRequests.noQuery(r);var v=preparations.prepare(SetupRequests.key(r),id,version(r),input);return response(201).header("Location","/api/v1/pos/cash-preparations/"+v.id()).body(v);}
  @GetMapping("/cash-preparations/{id}") public ResponseEntity<Preparation> preparation(@PathVariable("id")UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(preparations.get(id));}
  @GetMapping("/cash-preparations/{id}/readiness") public ResponseEntity<Current> readiness(@PathVariable("id")UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(preparations.current(id));}
  private static long version(HttpServletRequest r){var h=Collections.list(r.getHeaders(HttpHeaders.IF_MATCH));if(h.isEmpty())throw new SetupException("IF_MATCH_REQUIRED",428);if(h.size()!=1||!h.getFirst().matches("\"[0-9]{1,18}\""))throw new SetupException("INVALID_IF_MATCH",400);return Long.parseLong(h.getFirst().substring(1,h.getFirst().length()-1));}
  private static String tag(long v){return "\""+v+"\"";}
  private static ResponseEntity.BodyBuilder response(int code){return ResponseEntity.status(code).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);}
}
