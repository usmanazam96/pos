package com.pos.settings.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.settings.application.BranchContextService;
import com.pos.settings.application.BranchContextModels.*;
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

class BranchContextControllerTest {
  BranchContextService service;MockMvc mvc;UUID id=UUID.randomUUID(),key=UUID.randomUUID(),branch=UUID.randomUUID(),region=UUID.randomUUID();
  @BeforeEach void setup(){service=mock(BranchContextService.class);mvc=MockMvcBuilders.standaloneSetup(new BranchContextController(service)).setControllerAdvice(new SetupExceptionHandler())
      .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
  String body(){return """
      {"jurisdiction":"XX-REGION","currencyCode":"PKR","currencyScale":2,"validFrom":"2020-01-01T00:00:00Z","validUntil":"2100-01-01T00:00:00Z","nextReviewAt":"2090-01-01T00:00:00Z","authorityRef":"reviewed-source/reference","evidenceRef":"context/evidence","reason":"Context review"}
      """;}
  @Test void createReturnsOriginalPrivateContextReferenceAndExplicitCurrency()throws Exception{
    when(service.create(eq(key),any())).thenReturn(new Result(id,0,"DRAFT"));mvc.perform(post("/api/v1/settings/branch-contexts").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body()))
        .andExpect(status().isCreated()).andExpect(header().string("Location","/api/v1/settings/branch-contexts/"+id)).andExpect(header().string("ETag","\"0\"")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie"));
    verify(service).create(eq(key),argThat(i->"PKR".equals(i.currencyCode())&&i.currencyScale()==2));
  }
  @Test void selectorsApproverOverridesTimezoneAndCoercionNeverReachOwner()throws Exception{
    for(var bad:java.util.List.of(body().replace("\"currencyScale\":2","\"currencyScale\":\"2\""),body().replace("\"currencyScale\":2","\"currencyScale\":2.1"),body().replace("\"currencyCode\":\"PKR\"","\"currencyCode\":5"),body().replace("\"nextReviewAt\":\"2090-01-01T00:00:00Z\"","\"nextReviewAt\":0")))
      mvc.perform(post("/api/v1/settings/branch-contexts").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
    for(var field:java.util.List.of("tenantId","branchId","regionId","timezone","reviewerId","approved","skipTax","skipCompliance","activate"))
      mvc.perform(post("/api/v1/settings/branch-contexts").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body().replace("\"reason\":","\""+field+"\":true,\"reason\":"))).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/settings/branch-contexts").param("after","")).andExpect(status().isBadRequest());mvc.perform(get("/api/v1/settings/branch-contexts").param("branchId",branch.toString())).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/settings/branch-contexts").param("after",id.toString(),key.toString())).andExpect(status().isBadRequest());verifyNoInteractions(service);
  }
  @Test void approveAndWithdrawRequireStrongOriginalRevision()throws Exception{
    var path="/api/v1/settings/branch-contexts/"+id;String reason="{\"reason\":\"Review\"}";
    mvc.perform(post(path+"/approve").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(reason)).andExpect(status().isPreconditionRequired());
    mvc.perform(post(path+"/approve").header("Idempotency-Key",key).header("If-Match","W/\"0\"").contentType(MediaType.APPLICATION_JSON).content(reason)).andExpect(status().isBadRequest());verifyNoInteractions(service);
    when(service.approve(eq(key),eq(id),eq(0L),any())).thenReturn(new Result(id,1,"APPROVED"));mvc.perform(post(path+"/approve").header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content(reason)).andExpect(status().isOk()).andExpect(header().string("ETag","\"1\""));
    when(service.withdraw(eq(key),eq(id),eq(1L),any())).thenReturn(new Result(id,2,"WITHDRAWN"));mvc.perform(post(path+"/withdraw").header("Idempotency-Key",key).header("If-Match","\"1\"").contentType(MediaType.APPLICATION_JSON).content(reason)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"));
  }
  @Test void currentIsAuthoritativeContextFactsNotTradingAuthority()throws Exception{
    var at=Instant.parse("2026-12-11T00:00:00Z");when(service.current()).thenReturn(new Snapshot(id,1,branch,"XX-REGION","PKR",2,region,0,"Asia/Karachi",at.minusSeconds(1),at,at.plusSeconds(60),"BRANCH_CONTEXT_FACTS_ONLY"));
    mvc.perform(get("/api/v1/settings/branch-contexts/current")).andExpect(status().isOk()).andExpect(jsonPath("$.scope").value("BRANCH_CONTEXT_FACTS_ONLY")).andExpect(jsonPath("$.currencyCode").value("PKR")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().doesNotExist("ETag"));
    mvc.perform(get("/api/v1/settings/branch-contexts/current").param("at","2020-01-01")).andExpect(status().isBadRequest());verify(service,times(1)).current();
  }
  @Test void storageFailuresStayPrivateAndRetryable()throws Exception{
    when(service.get(id)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("private storage detail"));mvc.perform(get("/api/v1/settings/branch-contexts/"+id)).andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.retryable").value(true));
  }
}
