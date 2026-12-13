package com.pos.pricing.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pos.pricing.application.PricingException;
import com.pos.pricing.application.PricingModels.MutationResult;
import com.pos.pricing.application.PricingModels.RuleInput;
import com.pos.pricing.application.PricingService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class PricingControllerTest {

  private static final UUID ID = UUID.fromString("a7c15f56-d11b-4da1-8fb4-d678773b0364");
  private static final UUID KEY = UUID.fromString("10c74212-2d3f-47c8-92b0-3b223ebf556b");
  private PricingService service;
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    service = mock(PricingService.class);
    var json = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    mvc = MockMvcBuilders.standaloneSetup(new PricingController(service))
        .setControllerAdvice(new PricingExceptionHandler())
        .setMessageConverters(new JacksonJsonHttpMessageConverter(json)).build();
  }

  @Test
  void ruleCreateUsesIdempotencyAndReturnsNoStoreRevision() throws Exception {
    when(service.createRule(eq(KEY), any(RuleInput.class))).thenReturn(new MutationResult(ID, 0, "DRAFT"));
    mvc.perform(post("/api/v1/pricing/rules").header("Idempotency-Key", KEY)
            .contentType(MediaType.APPLICATION_JSON).content(ruleBody()))
        .andExpect(status().isCreated()).andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.id").value(ID.toString())).andExpect(jsonPath("$.version").value(0));
    verify(service).createRule(eq(KEY), any(RuleInput.class));
  }

  @Test
  void rejectsMissingKeysUnexpectedQueriesAndCustomerAssertionsBeforeServiceCalls() throws Exception {
    invalid(mvc.perform(post("/api/v1/pricing/rules").contentType(MediaType.APPLICATION_JSON)
        .content(ruleBody())), 400, "IDEMPOTENCY_KEY_REQUIRED");
    invalid(mvc.perform(get("/api/v1/pricing/rules").param("tenantId", ID.toString())), 400, "INVALID_QUERY");
    invalid(mvc.perform(post("/api/v1/pricing/evaluations").header("Idempotency-Key", KEY)
        .contentType(MediaType.APPLICATION_JSON).content("""
            {"sourceType":"RETAIL_SIMULATION","sourceId":"a7c15f56-d11b-4da1-8fb4-d678773b0364",
             "sourceVersion":0,"basis":"RETAIL_SIMULATION","businessTime":"2026-10-01T00:00:00Z",
             "customerId":"a7c15f56-d11b-4da1-8fb4-d678773b0364","lines":[]}
            """)), 400, "INVALID_REQUEST");
    verifyNoInteractions(service);
  }

  @Test
  void requiresOptimisticRevisionAndRejectsMalformedPreconditions() throws Exception {
    invalid(mvc.perform(put("/api/v1/pricing/rules/" + ID).header("Idempotency-Key", KEY)
        .contentType(MediaType.APPLICATION_JSON).content(ruleBody())), 428, "PRECONDITION_REQUIRED");
    invalid(mvc.perform(put("/api/v1/pricing/rules/" + ID).header("Idempotency-Key", KEY)
        .header(HttpHeaders.IF_MATCH, "W/\"0\"").contentType(MediaType.APPLICATION_JSON).content(ruleBody())),
        400, "INVALID_PRECONDITION");
    verifyNoInteractions(service);
  }

  private static String ruleBody() {
    return """
        {"name":"Summer draft","type":"PERCENTAGE","value":"10","priority":10,
         "stackingGroup":"summer","minimumQuantity":"0","includedVariantIds":[],
         "excludedVariantIds":[],"enabled":true}
        """;
  }

  private static void invalid(org.springframework.test.web.servlet.ResultActions result,
      int expectedStatus, String code) throws Exception {
    var response = result.andExpect(status().is(expectedStatus))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.code").value(code)).andReturn().getResponse();
    assertEquals(true, response.getContentAsString().contains("correlationId"));
  }
}