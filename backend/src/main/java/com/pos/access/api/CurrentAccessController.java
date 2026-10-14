package com.pos.access.api;

import com.pos.access.application.CurrentAccessService;
import com.pos.access.application.CurrentAccessService.CurrentAccess;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/access")
public class CurrentAccessController {

  private final CurrentAccessService currentAccessService;

  public CurrentAccessController(CurrentAccessService currentAccessService) {
    this.currentAccessService = currentAccessService;
  }

  @GetMapping("/me")
  public ResponseEntity<CurrentAccess> currentAccess() {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(currentAccessService.currentAccess());
  }
}