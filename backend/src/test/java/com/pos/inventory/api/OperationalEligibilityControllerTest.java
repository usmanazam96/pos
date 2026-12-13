package com.pos.inventory.api;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.inventory.application.*;
import com.pos.inventory.application.OperationalEligibilityModels.*;
import com.pos.platform.api.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
class OperationalEligibilityControllerTest {
  private final UUID location=UUID.randomUUID(),variant=UUID.randomUUID(),key=UUID.randomUUID(),id=UUID.randomUUID();
  private OperationalEligibilityService service;private MockMvc mvc;
  @BeforeEach void setup(){service=mock(OperationalEligibilityService.class);mvc=MockMvcBuilders.standaloneSetup(new OperationalEligibilityController(service)).setControllerAdvice(new SetupExceptionHandler()).setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
  private String path(){return "/api/v1/inventory/eligibility/"+location+"/"+variant;}
  private String body(){return "{\"validUntil\":\"2100-01-01T00:00:00Z\",\"nextReviewAt\":\"2090-01-01T00:00:00Z\",\"authorityRef\":\"authority\",\"evidenceRef\":\"evidence\",\"reason\":\"Independent stock review\"}";}
  @Test void captureUsesOriginalPoolRevisionAndReturnsPrivateSourceReference()throws Exception{
    when(service.create(eq(key),eq(location),eq(variant),eq(1L),any())).thenReturn(new Result(id,0,"DRAFT"));mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"1\"").contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isCreated()).andExpect(header().string("Location","/api/v1/inventory/eligibility/reviews/"+id)).andExpect(header().string("ETag","\"0\"")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie"));
  }
  @Test void missingAndWeakRevisionOrCallerApprovalFlagsNeverReachTheOwner()throws Exception{
    mvc.perform(post(path()).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isPreconditionRequired());
    for(var version:List.of("1","W/\"1\"","\"-1\""))mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match",version).contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isBadRequest());
    for(var field:List.of("tenantId","branchId","eligible","skipTax","physicalQuantity","catalogDigest"))mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"1\"").contentType(MediaType.APPLICATION_JSON).content(body().replace("}",",\""+field+"\":true}"))).andExpect(status().isBadRequest());verifyNoInteractions(service);
  }
  @Test void querySelectorsAndCoercedReferencesAreRejected()throws Exception{
    mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"1\"").contentType(MediaType.APPLICATION_JSON).content(body().replace("\"authority\"","123"))).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/inventory/availability/"+location+"/"+variant).param("skipCompliance","true")).andExpect(status().isBadRequest());verifyNoInteractions(service);
  }
  @Test void liveOwnerDenialRemainsConflictRatherThanOptimisticAvailability()throws Exception{
    when(service.read(location,variant)).thenThrow(new SetupException("COMPLIANCE_PROFILE_CONTROLS_REQUIRED",409));mvc.perform(get("/api/v1/inventory/availability/"+location+"/"+variant)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMPLIANCE_PROFILE_CONTROLS_REQUIRED")).andExpect(header().string("Cache-Control","no-store"));
  }
  @Test void reviewAndSafetyWithdrawalRetainSeparateOriginalRevision()throws Exception{
    for(boolean approve:List.of(true,false)){when(service.transition(eq(key),eq(id),eq(approve?0L:1L),any(),eq(approve))).thenReturn(new Result(id,approve?1:2,approve?"APPROVED":"WITHDRAWN"));mvc.perform(post("/api/v1/inventory/eligibility/reviews/"+id+(approve?"/approve":"/withdraw")).header("Idempotency-Key",key).header("If-Match",approve?"\"0\"":"\"1\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Independent decision\"}")).andExpect(status().isOk()).andExpect(header().string("ETag",approve?"\"1\"":"\"2\""));}
  }
}
