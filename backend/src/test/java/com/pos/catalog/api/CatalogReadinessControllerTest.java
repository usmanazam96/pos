package com.pos.catalog.api;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.catalog.application.*;
import com.pos.catalog.application.CatalogReadinessModels.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
class CatalogReadinessControllerTest {
  private final UUID id=UUID.randomUUID(),key=UUID.randomUUID();
  private CatalogReadinessScopeService scopes;private CatalogReadinessIssuer issuer;private MockMvc mvc;
  @BeforeEach void setup(){scopes=mock(CatalogReadinessScopeService.class);issuer=mock(CatalogReadinessIssuer.class);mvc=MockMvcBuilders.standaloneSetup(new CatalogReadinessController(scopes,issuer)).setControllerAdvice(new CatalogExceptionHandler()).setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
  private String path(){return "/api/v1/catalog/products/"+id+"/readiness/decisions";}
  private String input(){return "{\"coverageId\":\""+id+"\",\"coverageVersion\":1,\"intent\":\"ACTIVATE\"}";}
  @Test void issuingUsesOriginalProductRevisionAndReturnsReferenceOnly()throws Exception{
    when(issuer.issue(eq(key),eq(id),eq(4L),any())).thenReturn(new Result(id,0,"RECORDED"));
    mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"4\"").contentType(MediaType.APPLICATION_JSON).content(input())).andExpect(status().isCreated()).andExpect(header().string("Location","/api/v1/catalog/readiness/decisions/"+id)).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie")).andExpect(jsonPath("$.status").value("RECORDED"));
  }
  @Test void missingStrongPreconditionsAndUnknownApprovalFactsNeverReachOwners()throws Exception{
    mvc.perform(post(path()).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(input())).andExpect(status().isPreconditionRequired());
    for(var field:List.of("tenantId","configurationDigest","skipTax","taxDecisionId","approved"))mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"4\"").contentType(MediaType.APPLICATION_JSON).content(input().replace("}",",\""+field+"\":true}"))).andExpect(status().isBadRequest());
    mvc.perform(post(path()).param("branchId",id.toString()).header("Idempotency-Key",key).header("If-Match","\"4\"").contentType(MediaType.APPLICATION_JSON).content(input())).andExpect(status().isBadRequest());verifyNoInteractions(scopes,issuer);
  }
  @Test void strictIntentAndVersionTypesRejectCoercion()throws Exception{
    for(var body:List.of(input().replace("ACTIVATE","activate"),input().replace("ACTIVATE","PUBLISH_IDENTIFIER"),input().replace(":1,",":1.0,"),input().replace(":1,",":\"1\",")))mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"4\"").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());verifyNoInteractions(scopes,issuer);
  }
  @Test void applicableDenialIsStableAndSanitized()throws Exception{
    when(issuer.issue(any(),any(),anyLong(),any())).thenThrow(new CatalogException("COMPLIANCE_PROFILE_CONTROLS_REQUIRED",409));mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"4\"").contentType(MediaType.APPLICATION_JSON).content(input())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMPLIANCE_PROFILE_CONTROLS_REQUIRED"));
  }
  @Test void coverageReviewAndWithdrawalUseIndependentRevisionAndNoStore()throws Exception{
    for(boolean approve:List.of(true,false)){
      when(scopes.transition(eq(key),eq(id),eq(approve?0L:1L),any(),eq(approve))).thenReturn(new Result(id,approve?1:2,approve?"APPROVED":"WITHDRAWN"));
      mvc.perform(post("/api/v1/catalog/readiness/coverage/"+id+(approve?"/approve":"/withdraw")).header("Idempotency-Key",key).header("If-Match",approve?"\"0\"":"\"1\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Independent review\"}")).andExpect(status().isOk()).andExpect(header().string("ETag",approve?"\"1\"":"\"2\"")).andExpect(header().string("Cache-Control","no-store"));
    }
  }
  @Test void historicalReadHasNoCommandPreconditionAndRejectsSelectors()throws Exception{
    mvc.perform(get("/api/v1/catalog/readiness/decisions/"+id).param("asOf","2026-01-01")).andExpect(status().isBadRequest());verifyNoInteractions(issuer);
    mvc.perform(get("/api/v1/catalog/readiness/decisions/"+id)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));verify(issuer).get(id);
    mvc.perform(get("/api/v1/catalog/products/"+id+"/readiness/coverage").param("after",id.toString(),id.toString())).andExpect(status().isBadRequest());verifyNoInteractions(scopes);
  }
}
