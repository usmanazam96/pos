package com.pos.tax.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.tax.application.TaxAssignmentService;
import com.pos.tax.application.TaxAssignmentModels.*;
import com.pos.platform.api.SetupExceptionHandler;
import java.util.UUID;
import java.time.Instant;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class TaxAssignmentControllerTest {
  TaxAssignmentService service;MockMvc mvc;UUID id=UUID.randomUUID(),key=UUID.randomUUID(),product=UUID.randomUUID(),policy=UUID.randomUUID();
  @BeforeEach void setup(){service=mock(TaxAssignmentService.class);mvc=MockMvcBuilders.standaloneSetup(new TaxAssignmentController(service)).setControllerAdvice(new SetupExceptionHandler())
      .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
  String body(){return "{\"productId\":\""+product+"\",\"policyId\":\""+policy+"\",\"productVersion\":3,\"policyVersion\":1,\"validFrom\":\"2020-01-01T00:00:00Z\",\"validUntil\":\"2100-01-01T00:00:00Z\",\"evidenceRef\":\"source/reference\",\"reason\":\"Reviewed applicability\"}";}
  @Test void creationCarriesReviewedVersionsAndReturnsPrivateOriginalReference()throws Exception{
    when(service.create(eq(key),any())).thenReturn(new Result(id,0,"DRAFT"));
    mvc.perform(post("/api/v1/tax/assignments").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body()))
        .andExpect(status().isCreated()).andExpect(header().string("Location","/api/v1/tax/assignments/"+id)).andExpect(header().string("ETag","\"0\""))
        .andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie"));
    verify(service).create(eq(key),argThat(i->i.productId().equals(product)&&i.policyId().equals(policy)&&i.productVersion()==3&&i.policyVersion()==1));
  }
  @Test void scopeSelectorsApprovalFlagsAndCoercedVersionsNeverReachOwner()throws Exception{
    for(var bad:java.util.List.of(body().replace("\"productVersion\":3","\"productVersion\":\"3\""),body().replace("\"policyVersion\":1","\"policyVersion\":1.1"),
        body().replace("\"validFrom\":\"2020-01-01T00:00:00Z\"","\"validFrom\":0"),body().replace("\"evidenceRef\":\"source/reference\"","\"evidenceRef\":5")))
      mvc.perform(post("/api/v1/tax/assignments").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
    for(var field:java.util.List.of("branchId","tenantId","approved","skipCompliance","configurationDigest"))
      mvc.perform(post("/api/v1/tax/assignments").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body().replace("\"reason\":","\""+field+"\":true,\"reason\":"))).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/tax/assignments").param("branchId",id.toString())).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/tax/assignments").param("after",id.toString(),key.toString())).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/tax/assignments").param("after","")).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/tax/assignments/applicability/history")).andExpect(status().isBadRequest());verifyNoInteractions(service);
  }
  @Test void approvalRequiresStrongOriginalRevisionAndWithdrawalDispatchesSeparately()throws Exception{
    var base="/api/v1/tax/assignments/"+id;
    mvc.perform(post(base+"/approve").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\"}")).andExpect(status().isPreconditionRequired());
    mvc.perform(post(base+"/approve").header("Idempotency-Key",key).header("If-Match","W/\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\"}")).andExpect(status().isBadRequest());
    verifyNoInteractions(service);when(service.approve(eq(key),eq(id),eq(0L),any())).thenReturn(new Result(id,1,"APPROVED"));
    mvc.perform(post(base+"/approve").header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\"}")).andExpect(status().isOk()).andExpect(header().string("ETag","\"1\""));
    when(service.withdraw(eq(key),eq(id),eq(1L),any())).thenReturn(new Result(id,2,"WITHDRAWN"));
    mvc.perform(post(base+"/withdraw").header("Idempotency-Key",key).header("If-Match","\"1\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Withdraw\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"));
  }
  @Test void applicabilityInspectionExplicitlyCarriesNoTradingAuthority()throws Exception{
    var now=Instant.parse("2026-12-11T00:00:00Z");
    when(service.inspect(product)).thenReturn(new Inspection(id,1,key,product,policy,1,3,"0".repeat(64),"USD","CONFIGURED","EXCLUSIVE",now,now.plusSeconds(60),"TAX_APPLICABILITY_INSPECTION_ONLY"));
    mvc.perform(get("/api/v1/tax/assignments/products/"+product+"/applicability")).andExpect(status().isOk()).andExpect(jsonPath("$.scope").value("TAX_APPLICABILITY_INSPECTION_ONLY"))
        .andExpect(header().string("Cache-Control","no-store")).andExpect(header().doesNotExist("ETag"));
    mvc.perform(get("/api/v1/tax/assignments/products/"+product+"/applicability").param("skipCompliance","true")).andExpect(status().isBadRequest());
    verify(service,times(1)).inspect(product);
  }
  @Test void storageFailureRemainsSanitizedRetryableAndPrivate()throws Exception{
    when(service.get(id)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("private storage detail"));
    mvc.perform(get("/api/v1/tax/assignments/"+id)).andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.retryable").value(true))
        .andExpect(jsonPath("$.message").value("The outcome may be unknown; retry with the original command key"));
  }
}
