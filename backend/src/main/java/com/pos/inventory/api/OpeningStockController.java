package com.pos.inventory.api;

import com.pos.inventory.application.OpeningStockModels.*;
import com.pos.inventory.application.OpeningStockService;
import com.pos.platform.api.SetupException;
import com.pos.platform.api.SetupRequests;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/inventory/openings")
public class OpeningStockController {
  private final OpeningStockService service;
  public OpeningStockController(OpeningStockService service) { this.service = service; }

  @PostMapping
  public ResponseEntity<Result> propose(@RequestBody Input input, HttpServletRequest request) {
    SetupRequests.noQuery(request);
    var result = service.propose(SetupRequests.key(request), input);
    return response(201).eTag("\"0\"").location(URI.create("/api/v1/inventory/openings/" + result.id())).body(result);
  }
  @GetMapping("/{id}")
  public ResponseEntity<Detail> read(@PathVariable("id") UUID id, HttpServletRequest request) {
    SetupRequests.noQuery(request); var detail = service.read(id);
    return response(200).eTag("\"" + detail.version() + "\"").body(detail);
  }
  @PostMapping("/{id}/approve")
  public ResponseEntity<Result> approve(@PathVariable("id") UUID id, @RequestBody ApprovalInput input, HttpServletRequest request) {
    SetupRequests.noQuery(request);
    var matches = Collections.list(request.getHeaders(HttpHeaders.IF_MATCH));
    if (matches.isEmpty()) throw new SetupException("IF_MATCH_REQUIRED", 428);
    if (matches.size() != 1 || !matches.getFirst().matches("\"[0-9]{1,18}\""))
      throw new SetupException("INVALID_IF_MATCH", 400);
    var version = Long.parseLong(matches.getFirst().substring(1, matches.getFirst().length() - 1));
    var result = service.approve(SetupRequests.key(request), id, version, input);
    return response(200).eTag("\"" + result.version() + "\"").body(result);
  }
  private ResponseEntity.BodyBuilder response(int status) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);
  }
}
