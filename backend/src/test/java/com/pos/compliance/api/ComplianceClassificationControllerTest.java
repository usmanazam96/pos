package com.pos.compliance.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.compliance.application.ComplianceClassificationService;
import com.pos.compliance.application.ComplianceClassificationModels.*;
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

class ComplianceClassificationControllerTest {
  ComplianceClassificationService service;MockMvc mvc;UUID id=UUID.randomUUID(),key=UUID.randomUUID(),product=UUID.randomUUID();
  @BeforeEach void setup(){service=mock(ComplianceClassificationService.class);mvc=MockMvcBuilders.standaloneSetup(new ComplianceClassificationController(service)).setControllerAdvice(new SetupExceptionHandler())
      .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
  String body(){return "{\"productId\":\""+product+"\",\"productVersion\":0,\"jurisdiction\":\"XX-REGION\",\"applicability\":\"NOT_APPLICABLE\",\"classificationCode\":null,\"validFrom\":\"2020-01-01T00:00:00Z\",\"validUntil\":\"2100-01-01T00:00:00Z\",\"nextReviewAt\":\"2090-01-01T00:00:00Z\",\"authorityRef\":\"official-source/reference\",\"evidenceRef\":\"review/evidence\",\"reason\":\"Review applicability\"}";}
  @Test void creationUsesExplicitApplicabilityAndOriginalPrivateReference()throws Exception{
    when(service.create(eq(key),any())).thenReturn(new Result(id,0,"DRAFT"));
    mvc.perform(post("/api/v1/compliance/classifications").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isCreated())
        .andExpect(header().string("Location","/api/v1/compliance/classifications/"+id)).andExpect(header().string("ETag","\"0\"")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie"));
    verify(service).create(eq(key),argThat(i->i.applicability()==Applicability.NOT_APPLICABLE&&i.classificationCode()==null&&i.productVersion()==0));
  }
  @Test void coercionOrdinalDefaultsScopeAndApprovalFlagsNeverReachOwner()throws Exception{
    for(var bad:java.util.List.of(body().replace("\"productVersion\":0","\"productVersion\":\"0\""),body().replace("\"applicability\":\"NOT_APPLICABLE\"","\"applicability\":0"),body().replace("\"applicability\":\"NOT_APPLICABLE\"","\"applicability\":false"),
        body().replace("\"nextReviewAt\":\"2090-01-01T00:00:00Z\"","\"nextReviewAt\":0"),body().replace("\"authorityRef\":\"official-source/reference\"","\"authorityRef\":5")))
      mvc.perform(post("/api/v1/compliance/classifications").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
    for(var field:java.util.List.of("tenantId","branchId","approved","skipTax","skipCompliance","profileSatisfied","reviewerId"))
      mvc.perform(post("/api/v1/compliance/classifications").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body().replace("\"reason\":","\""+field+"\":true,\"reason\":"))).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/compliance/classifications").param("after","")).andExpect(status().isBadRequest());mvc.perform(get("/api/v1/compliance/classifications").param("branchId",id.toString())).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/compliance/classifications").param("after",id.toString(),key.toString())).andExpect(status().isBadRequest());verifyNoInteractions(service);
  }
  @Test void independentApprovalAndWithdrawalUseStrongOriginalRevision()throws Exception{
    var base="/api/v1/compliance/classifications/"+id;
    mvc.perform(post(base+"/approve").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\"}")).andExpect(status().isPreconditionRequired());
    mvc.perform(post(base+"/approve").header("Idempotency-Key",key).header("If-Match","W/\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\"}")).andExpect(status().isBadRequest());verifyNoInteractions(service);
    when(service.approve(eq(key),eq(id),eq(0L),any())).thenReturn(new Result(id,1,"APPROVED"));mvc.perform(post(base+"/approve").header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\"}")).andExpect(status().isOk()).andExpect(header().string("ETag","\"1\""));
    when(service.withdraw(eq(key),eq(id),eq(1L),any())).thenReturn(new Result(id,2,"WITHDRAWN"));mvc.perform(post(base+"/withdraw").header("Idempotency-Key",key).header("If-Match","\"1\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Withdraw\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"));
  }
  @Test void inspectionExplicitlyRemainsAdvisoryAndRegulatedItemsNeedProfiles()throws Exception{
    var at=Instant.parse("2026-12-11T00:00:00Z");when(service.inspect(product)).thenReturn(new Inspection(id,1,key,product,0,"0".repeat(64),"XX-REGION",Applicability.APPLICABLE,"CONTROLLED-EXAMPLE","PROFILE_REQUIRED",at,at.plusSeconds(60),"COMPLIANCE_CLASSIFICATION_INSPECTION_ONLY"));
    mvc.perform(get("/api/v1/compliance/classifications/products/"+product+"/applicability")).andExpect(status().isOk()).andExpect(jsonPath("$.requirementsState").value("PROFILE_REQUIRED"))
        .andExpect(jsonPath("$.scope").value("COMPLIANCE_CLASSIFICATION_INSPECTION_ONLY")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().doesNotExist("ETag"));
    mvc.perform(get("/api/v1/compliance/classifications/products/"+product+"/applicability").param("at","2020-01-01")).andExpect(status().isBadRequest());verify(service,times(1)).inspect(product);
  }
  @Test void storageFailuresRemainPrivateSanitizedAndRetryable()throws Exception{
    when(service.get(id)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("private storage detail"));
    mvc.perform(get("/api/v1/compliance/classifications/"+id)).andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.retryable").value(true));
  }
}
