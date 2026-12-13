package com.pos.inventory.api;

import com.pos.inventory.application.OpeningPostingModels.*;
import com.pos.inventory.application.OpeningPostingService;
import com.pos.platform.api.SetupException;
import com.pos.platform.api.SetupRequests;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/inventory")
public class OpeningPostingController {
  private final OpeningPostingService service;
  public OpeningPostingController(OpeningPostingService service) { this.service = service; }
  @GetMapping("/opening-policy")
  public ResponseEntity<Policy> policy(HttpServletRequest request) {
    SetupRequests.noQuery(request); return response().eTag("\"0\"").body(service.policy());
  }
  @PostMapping("/opening-policy")
  public ResponseEntity<Policy> configure(@RequestBody PolicyInput input, HttpServletRequest request) {
    SetupRequests.noQuery(request); return response().eTag("\"0\"").body(service.configure(SetupRequests.key(request), input));
  }
  @PostMapping("/openings/{id}/post")
  public ResponseEntity<PostResult> post(@PathVariable("id") UUID id, @RequestBody PostInput input, HttpServletRequest request) {
    SetupRequests.noQuery(request);
    var matches = Collections.list(request.getHeaders(HttpHeaders.IF_MATCH));
    if (matches.isEmpty()) throw new SetupException("IF_MATCH_REQUIRED", 428);
    if (matches.size() != 1 || !matches.getFirst().matches("\"[0-9]{1,18}\"")) throw new SetupException("INVALID_IF_MATCH", 400);
    var version = Long.parseLong(matches.getFirst().substring(1, matches.getFirst().length() - 1));
    var result = service.post(SetupRequests.key(request), id, version, input);
    return response().eTag("\"2\"").body(result);
  }
  @GetMapping("/balances/{locationId}/{variantId}")
  public ResponseEntity<Balance> balance(@PathVariable("locationId") UUID location, @PathVariable("variantId") UUID variant, HttpServletRequest request) {
    SetupRequests.noQuery(request); var result = service.balance(location, variant); return response().eTag("\"" + result.version() + "\"").body(result);
  }
  @GetMapping("/valuation/{variantId}")
  public ResponseEntity<Valuation> valuation(@PathVariable("variantId") UUID variant, HttpServletRequest request) {
    SetupRequests.noQuery(request); var result = service.valuation(variant); return response().eTag("\"" + result.version() + "\"").body(result);
  }
  @GetMapping("/movements/{id}")
  public ResponseEntity<Movement> movement(@PathVariable("id") UUID id, HttpServletRequest request) {
    SetupRequests.noQuery(request); return response().eTag("\"0\"").body(service.movement(id));
  }
  private ResponseEntity.BodyBuilder response() { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE); }
}
