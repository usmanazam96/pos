package com.pos.settings.api;

import com.pos.platform.api.SetupRequests;
import com.pos.settings.application.BranchRegionModels.Input;
import com.pos.settings.application.BranchRegionModels.Region;
import com.pos.settings.application.BranchRegionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/settings/branch-region")
public class BranchRegionController {
  private final BranchRegionService regions;
  public BranchRegionController(BranchRegionService regions) { this.regions = regions; }
  @GetMapping
  public ResponseEntity<Region> read(HttpServletRequest request) {
    SetupRequests.noQuery(request);
    return response(200).eTag("\"0\"").body(regions.read());
  }
  @PostMapping
  public ResponseEntity<Region> configure(@RequestBody Input input, HttpServletRequest request) {
    SetupRequests.noQuery(request);
    return response(201).eTag("\"0\"").body(regions.configure(SetupRequests.key(request), input));
  }
  private ResponseEntity.BodyBuilder response(int status) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);
  }
}
