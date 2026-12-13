package com.pos.inventory.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.pos.inventory.application.LocationModels;
import com.pos.inventory.application.LocationService;
import com.pos.platform.api.SetupException;
import com.pos.platform.api.SetupExceptionHandler;
import com.pos.settings.api.BranchRegionController;
import com.pos.settings.application.BranchRegionModels;
import com.pos.settings.application.BranchRegionService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class OperationalSetupControllerTest {
  private final UUID key = UUID.randomUUID();
  private final UUID id = UUID.randomUUID();
  private BranchRegionService regions;
  private LocationService locations;
  private MockMvc mvc;
  @BeforeEach void setup() {
    regions = mock(BranchRegionService.class); locations = mock(LocationService.class);
    mvc = MockMvcBuilders.standaloneSetup(new BranchRegionController(regions), new LocationController(locations))
        .setControllerAdvice(new SetupExceptionHandler())
        .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();
  }
  @Test void createsRegionWithExplicitCommandIdentityAndNoStore() throws Exception {
    when(regions.configure(eq(key),any())).thenReturn(new BranchRegionModels.Region(id,id,"Asia/Karachi","Reviewed",id,0,Instant.parse("2026-12-09T00:00:00Z")));
    mvc.perform(post("/api/v1/settings/branch-region").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
        .content("{\"timezone\":\"Asia/Karachi\",\"reason\":\"Reviewed\"}"))
        .andExpect(status().isCreated()).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("ETag","\"0\""))
        .andExpect(jsonPath("$.timezone").value("Asia/Karachi"));
  }
  @Test void createsLocationAndPublishesScopedReadBackReference() throws Exception {
    when(locations.create(eq(key),any())).thenReturn(new LocationModels.Location(id,id,"MAIN","Main",LocationModels.Type.SELLABLE,"Reviewed",id,0,Instant.now()));
    mvc.perform(post("/api/v1/inventory/locations").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(locationBody()))
        .andExpect(status().isCreated()).andExpect(header().string("Location","/api/v1/inventory/locations/"+id))
        .andExpect(header().string("Cache-Control","no-store"));
  }
  @Test void rejectsClientTenantBranchSelectorsAndUnexpectedQueriesBeforeOwnerInvocation() throws Exception {
    mvc.perform(post("/api/v1/inventory/locations").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
        .content(locationBody().replace("\"MAIN\"", "\"MAIN\",\"branchId\":\""+id+"\"")))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    mvc.perform(get("/api/v1/settings/branch-region").param("tenantId",id.toString()))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_QUERY"));
    mvc.perform(get("/api/v1/inventory/locations").param("branchId",id.toString())).andExpect(status().isBadRequest());
    verifyNoInteractions(regions,locations);
  }
  @Test void rejectsMissingDuplicateAndMalformedCommandKeys() throws Exception {
    for (var request : java.util.List.of(post("/api/v1/inventory/locations"),
        post("/api/v1/inventory/locations").header("Idempotency-Key",key,key),
        post("/api/v1/inventory/locations").header("Idempotency-Key","bad")))
      mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(locationBody())).andExpect(status().isBadRequest());
    verifyNoInteractions(locations);
  }
  @Test void returnsSanitizedMissingResourceWithoutCaching() throws Exception {
    when(locations.read(id)).thenThrow(new SetupException("LOCATION_NOT_FOUND",404));
    mvc.perform(get("/api/v1/inventory/locations/"+id)).andExpect(status().isNotFound())
        .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.code").value("LOCATION_NOT_FOUND"))
        .andExpect(jsonPath("$.correlationId").exists());
  }
  private String locationBody() { return "{\"code\":\"MAIN\",\"name\":\"Main\",\"type\":\"SELLABLE\",\"reason\":\"Reviewed\"}"; }
}
