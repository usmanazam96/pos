package com.pos.catalog.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.pos.catalog.application.CatalogException;
import com.pos.catalog.application.CatalogLifecycleModels.*;
import com.pos.catalog.application.CatalogLifecycleService;
import com.pos.catalog.application.CatalogModels.MutationResult;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class CatalogLifecycleControllerTest {
  private final UUID id = UUID.randomUUID(); private final UUID key = UUID.randomUUID();
  private CatalogLifecycleService service; private MockMvc mvc;
  @BeforeEach void setup() {
    service = mock(CatalogLifecycleService.class);
    mvc = MockMvcBuilders.standaloneSetup(new CatalogLifecycleController(service)).setControllerAdvice(new CatalogExceptionHandler())
        .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();
  }
  @Test void reviewRejectsClientSelectorsAndDispatchesOnlyToProtectedCandidateRead() throws Exception {
    var path = "/api/v1/catalog/products/"+id+"/activation-candidate";
    mvc.perform(get(path).param("skipTax","true")).andExpect(status().isBadRequest());
    verifyNoInteractions(service);
    when(service.activationCandidate(id)).thenThrow(new CatalogException("ACTIVE_DEFAULT_PRICE_REQUIRED",409));
    mvc.perform(get(path)).andExpect(status().isConflict()).andExpect(header().string("Cache-Control","no-store"));
    verify(service).activationCandidate(id);
  }
  @Test void activationUsesStrongOriginalRevisionAndCommandIdentityAndReturnsNoStore() throws Exception {
    when(service.transition(eq(key),eq(id),eq(4L),eq("ACTIVATE"),any())).thenReturn(new MutationResult(id,5,"ACTIVE"));
    mvc.perform(post("/api/v1/catalog/products/"+id+"/activate").header("Idempotency-Key",key).header("If-Match","\"4\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Reviewed activation\"}"))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie"))
        .andExpect(header().string("ETag","\"5\"")).andExpect(jsonPath("$.status").value("ACTIVE"));
  }
  @Test void missingPreconditionAndClientTaxComplianceBypassFlagsNeverReachOwner() throws Exception {
    var path = "/api/v1/catalog/products/"+id+"/activate";
    mvc.perform(post(path).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Activate\"}"))
        .andExpect(status().isPreconditionRequired());
    for (var field : java.util.List.of("skipTax","complianceApproved","notApplicable","tenantId"))
      mvc.perform(post(path).header("Idempotency-Key",key).header("If-Match","\"4\"").contentType(MediaType.APPLICATION_JSON)
          .content("{\"reason\":\"Activate\",\""+field+"\":true}")).andExpect(status().isBadRequest());
    mvc.perform(post(path).param("branchId",id.toString()).header("Idempotency-Key",key).header("If-Match","\"4\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Activate\"}")).andExpect(status().isBadRequest());
    verifyNoInteractions(service);
  }
  @Test void missingReadinessOwnerAndTransientFailureRemainSanitizedFailClosed() throws Exception {
    when(service.transition(eq(key),eq(id),eq(4L),eq("ACTIVATE"),any())).thenThrow(new CatalogException("TAX_ACTIVATION_OWNER_REQUIRED",409));
    mvc.perform(post("/api/v1/catalog/products/"+id+"/activate").header("Idempotency-Key",key).header("If-Match","\"4\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Activate\"}"))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TAX_ACTIVATION_OWNER_REQUIRED"));
    when(service.transition(eq(key),eq(id),eq(4L),eq("ACTIVATE"),any())).thenThrow(new CatalogException("ACTIVATION_READINESS_UNAVAILABLE",503));
    mvc.perform(post("/api/v1/catalog/products/"+id+"/activate").header("Idempotency-Key",key).header("If-Match","\"4\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Activate\"}"))
        .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.retryable").value(true));
  }
  @Test void identifierPublicationRequiresStringBarcodeAndResolveDoesNotAcceptTrustedWorkflowFlags() throws Exception {
    mvc.perform(post("/api/v1/catalog/products/"+id+"/identifiers").header("Idempotency-Key",key).header("If-Match","\"5\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"variantId\":\""+id+"\",\"unitId\":\""+id+"\",\"rawValue\":4006381333931,\"symbology\":\"EAN_13\",\"reason\":\"Label\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(post("/api/v1/catalog/identifiers/resolve").contentType(MediaType.APPLICATION_JSON).content("{\"sku\":\"SKU\",\"skipCompliance\":true}"))
        .andExpect(status().isBadRequest()); verifyNoInteractions(service);
  }
  @Test void withdrawalDispatchesIndependentlyAndReadStateHasStrongVersion() throws Exception {
    when(service.transition(eq(key),eq(id),eq(5L),eq("DEACTIVATE"),any())).thenReturn(new MutationResult(id,6,"INACTIVE"));
    mvc.perform(post("/api/v1/catalog/products/"+id+"/deactivate").header("Idempotency-Key",key).header("If-Match","\"5\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Safety withdrawal\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
    when(service.state(id)).thenReturn(new State(id,"INACTIVE",6,java.util.List.of()));
    mvc.perform(get("/api/v1/catalog/products/"+id+"/lifecycle")).andExpect(status().isOk()).andExpect(header().string("ETag","\"6\""));
  }
  @Test void historicalInspectionNeedsNoCommandKeyAndNeverCallsOperationalResolution() throws Exception {
    when(service.inspect(any())).thenReturn(new IdentifierPeriod(id,id,id,id,id,"04006381333931","1",java.time.Instant.parse("2026-12-10T00:00:00Z"),null));
    mvc.perform(post("/api/v1/catalog/identifiers/inspect").contentType(MediaType.APPLICATION_JSON)
        .content("{\"rawValue\":\"4006381333931\",\"symbology\":\"EAN_13\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString())).andExpect(header().string("Cache-Control","no-store"));
    verify(service,never()).resolve(any());
  }
}
