package com.pos.inventory.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.pos.inventory.application.OpeningPostingModels.*;
import com.pos.inventory.application.OpeningPostingService;
import com.pos.platform.api.SetupException;
import com.pos.platform.api.SetupExceptionHandler;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class OpeningPostingControllerTest {
  private final UUID id = UUID.randomUUID(); private final UUID key = UUID.randomUUID();
  private OpeningPostingService service; private MockMvc mvc;
  @BeforeEach void setup() {
    service = mock(OpeningPostingService.class);
    mvc = MockMvcBuilders.standaloneSetup(new OpeningPostingController(service)).setControllerAdvice(new SetupExceptionHandler())
        .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();
  }
  @Test void postsApprovedRevisionWithOriginalKeyAndReturnsImmutableReferences() throws Exception {
    when(service.post(eq(key), eq(id), eq(1L), any())).thenReturn(new PostResult(id,id,id,id,2,"POSTED"));
    mvc.perform(post("/api/v1/inventory/openings/" + id + "/post").header("Idempotency-Key",key).header("If-Match","\"1\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Post reviewed source\"}"))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie"))
        .andExpect(header().string("ETag","\"2\"")).andExpect(jsonPath("$.status").value("POSTED"))
        .andExpect(jsonPath("$.movementId").value(id.toString()));
  }
  @Test void missingOrAmbiguousPreconditionAndMissingKeyNeverReachTheOwner() throws Exception {
    var route = "/api/v1/inventory/openings/" + id + "/post";
    mvc.perform(post(route).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Post\"}"))
        .andExpect(status().isPreconditionRequired());
    for (var match : java.util.List.of("*", "W/\"1\"", "\"1\",\"2\"", "1"))
      mvc.perform(post(route).header("Idempotency-Key",key).header("If-Match",match).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Post\"}"))
          .andExpect(status().isBadRequest());
    mvc.perform(post(route).header("If-Match","\"1\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Post\"}"))
        .andExpect(status().isBadRequest()); verifyNoInteractions(service);
  }
  @Test void policyRequiresExplicitStringValueAndRejectsTenantSelectors() throws Exception {
    mvc.perform(post("/api/v1/inventory/opening-policy").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
        .content("{\"maximumBranchValuePkr\":1000,\"reason\":\"Opening ceiling\"}")).andExpect(status().isBadRequest());
    mvc.perform(post("/api/v1/inventory/opening-policy").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
        .content("{\"maximumBranchValuePkr\":\"1000\",\"reason\":\"Opening ceiling\",\"tenantId\":\""+id+"\"}")).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/inventory/valuation/"+id).param("branchId",id.toString())).andExpect(status().isBadRequest()); verifyNoInteractions(service);
  }
  @Test void policyReturnsConfiguredCeilingAndZeroInitialRevision() throws Exception {
    when(service.configure(eq(key),any())).thenReturn(new Policy(id,id,"1000","Reviewed",id,Instant.parse("2026-12-10T00:00:00Z")));
    mvc.perform(post("/api/v1/inventory/opening-policy").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
        .content("{\"maximumBranchValuePkr\":\"1000\",\"reason\":\"Reviewed\"}"))
        .andExpect(status().isOk()).andExpect(header().string("ETag","\"0\"")).andExpect(jsonPath("$.maximumBranchValuePkr").value("1000"));
  }
  @Test void quantityAndMovementProjectionsHaveNoValuationFields() throws Exception {
    when(service.balance(id,id)).thenReturn(new Balance(id,id,id,"UNTRACKED","10",1));
    mvc.perform(get("/api/v1/inventory/balances/"+id+"/"+id)).andExpect(status().isOk())
        .andExpect(header().string("ETag","\"1\"")).andExpect(jsonPath("$.onHand").value("10"))
        .andExpect(jsonPath("$.carryingValuePkr").doesNotExist()).andExpect(jsonPath("$.averageBaseCostPkr").doesNotExist());
    when(service.movement(id)).thenReturn(new Movement(id,id,id,id,id,id,"10","1",0,0,LocalDate.of(2026,12,10),"Asia/Karachi",Instant.parse("2026-12-10T00:00:00Z"),id,"Post"));
    mvc.perform(get("/api/v1/inventory/movements/"+id)).andExpect(status().isOk())
        .andExpect(jsonPath("$.baseQuantity").value("10")).andExpect(jsonPath("$.totalCostPkr").doesNotExist());
  }
  @Test void inaccessibleMovementAndUnknownOutcomeUseSanitizedProblems() throws Exception {
    when(service.movement(id)).thenThrow(new SetupException("STOCK_MOVEMENT_NOT_FOUND",404));
    mvc.perform(get("/api/v1/inventory/movements/"+id)).andExpect(status().isNotFound())
        .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.code").value("STOCK_MOVEMENT_NOT_FOUND"));
    when(service.post(eq(key),eq(id),eq(1L),any())).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("Sensitive SQL detail"));
    mvc.perform(post("/api/v1/inventory/openings/"+id+"/post").header("Idempotency-Key",key).header("If-Match","\"1\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Post\"}"))
        .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.retryable").value(true))
        .andExpect(jsonPath("$.message").value("The outcome may be unknown; retry with the original command key"));
  }
  @Test void commitFailureIsAnUnknownOutcomeAndNeverLeaksDatabaseDetails() throws Exception {
    when(service.post(eq(key),eq(id),eq(1L),any())).thenThrow(new org.springframework.transaction.TransactionSystemException("Sensitive commit detail"));
    mvc.perform(post("/api/v1/inventory/openings/"+id+"/post").header("Idempotency-Key",key).header("If-Match","\"1\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Post\"}"))
        .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.retryable").value(true))
        .andExpect(jsonPath("$.message").value("The outcome may be unknown; retry with the original command key"));
  }
}
