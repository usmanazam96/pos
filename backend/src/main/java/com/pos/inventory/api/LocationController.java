package com.pos.inventory.api;

import com.pos.inventory.application.LocationModels.Input;
import com.pos.inventory.application.LocationModels.Location;
import com.pos.inventory.application.LocationService;
import com.pos.platform.api.SetupRequests;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/inventory/locations")
public class LocationController {
  private final LocationService locations;
  public LocationController(LocationService locations) { this.locations = locations; }
  @GetMapping
  public ResponseEntity<List<Location>> list(HttpServletRequest request) {
    SetupRequests.noQuery(request); return response(200).body(locations.list());
  }
  @GetMapping("/{id}")
  public ResponseEntity<Location> read(@PathVariable("id") UUID id, HttpServletRequest request) {
    SetupRequests.noQuery(request); return response(200).eTag("\"0\"").body(locations.read(id));
  }
  @PostMapping
  public ResponseEntity<Location> create(@RequestBody Input input, HttpServletRequest request) {
    SetupRequests.noQuery(request); var result = locations.create(SetupRequests.key(request), input);
    return response(201).eTag("\"0\"").location(URI.create("/api/v1/inventory/locations/" + result.id())).body(result);
  }
  private ResponseEntity.BodyBuilder response(int status) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);
  }
}
