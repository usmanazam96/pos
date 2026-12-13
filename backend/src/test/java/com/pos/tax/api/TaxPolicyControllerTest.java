package com.pos.tax.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.tax.application.TaxPolicyService;
import com.pos.tax.application.TaxPolicyModels.*;
import com.pos.platform.api.SetupExceptionHandler;
import com.pos.platform.api.SetupException;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class TaxPolicyControllerTest {
  TaxPolicyService service;MockMvc mvc;UUID id=UUID.randomUUID(),key=UUID.randomUUID();
  @BeforeEach void setup(){service=mock(TaxPolicyService.class);mvc=MockMvcBuilders.standaloneSetup(new TaxPolicyController(service)).setControllerAdvice(new SetupExceptionHandler())
      .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
  String body(){return """
      {"jurisdiction":"XX-REGION","scopeKey":"GENERAL","currencyCode":"USD","mode":"CONFIGURED","basis":"EXCLUSIVE","currencyScale":2,"rounding":"HALF_UP",
        "cashRate":"18","cardRate":"5","onlineRate":"0","validFrom":"2020-01-01T00:00:00Z","validUntil":"2100-01-01T00:00:00Z","evidenceRef":"source/reference","reason":"Reviewed source"}
      """;}
  @Test void createUsesOriginalKeyAndExactStringsAndReturnsPrivateRevision() throws Exception {
    when(service.create(eq(key),any())).thenReturn(new Result(id,0,"DRAFT"));
    mvc.perform(post("/api/v1/tax/policies").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body()))
        .andExpect(status().isCreated()).andExpect(header().string("ETag","\"0\"")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie"));
    verify(service).create(eq(key),argThat(i->"18".equals(i.cashRate())&&"5".equals(i.cardRate())&&"0".equals(i.onlineRate())));
  }
  @Test void numericRatesOrdinalEnumsLossyScaleAndUnknownBypassSelectorsAreRejectedBeforeOwner() throws Exception {
    for(var invalid:java.util.List.of(body().replace("\"cashRate\":\"18\"","\"cashRate\":18"),body().replace("\"mode\":\"CONFIGURED\"","\"mode\":1"),
        body().replace("\"currencyScale\":2","\"currencyScale\":2.1"),body().replace("\"currencyScale\":2","\"currencyScale\":\"2\""),
        body().replace("\"validFrom\":\"2020-01-01T00:00:00Z\"","\"validFrom\":0"),body().replace("\"jurisdiction\":\"XX-REGION\"","\"jurisdiction\":5"),
        body().replace("\"reason\":\"Reviewed source\"","\"reason\":\"Reviewed source\",\"approved\":true")))
      mvc.perform(post("/api/v1/tax/policies").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/tax/policies").param("tenantId",id.toString())).andExpect(status().isBadRequest());verifyNoInteractions(service);
  }
  @Test void approvalAndSuspensionRequireStrongReviewedRevisionAndNeverAcceptClientApprover() throws Exception {
    var path="/api/v1/tax/policies/"+id+"/approve";
    mvc.perform(post(path).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\"}")).andExpect(status().isPreconditionRequired());
    mvc.perform(post(path).header("Idempotency-Key",key).header("If-Match","W/\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\"}")).andExpect(status().isBadRequest());
    mvc.perform(post(path).header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\",\"reviewerId\":\""+id+"\"}")).andExpect(status().isBadRequest());
    verifyNoInteractions(service);
    when(service.approve(eq(key),eq(id),eq(0L),any())).thenReturn(new Result(id,1,"APPROVED"));
    mvc.perform(post(path).header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Review\"}")).andExpect(status().isOk()).andExpect(header().string("ETag","\"1\""));
    when(service.suspend(eq(key),eq(id),eq(1L),any())).thenReturn(new Result(id,2,"SUSPENDED"));
    mvc.perform(post("/api/v1/tax/policies/"+id+"/suspend").header("Idempotency-Key",key).header("If-Match","\"1\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Withdraw\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUSPENDED"));
  }
  @Test void readErrorsAndStorageFailuresUsePrivateSanitizedEnvelope() throws Exception {
    when(service.get(id)).thenThrow(new SetupException("NOT_FOUND",404));
    mvc.perform(get("/api/v1/tax/policies/"+id)).andExpect(status().isNotFound()).andExpect(header().string("Cache-Control","no-store"));
    when(service.history(id)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("private database detail"));
    mvc.perform(get("/api/v1/tax/policies/"+id+"/history")).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.retryable").value(true));
  }
}
