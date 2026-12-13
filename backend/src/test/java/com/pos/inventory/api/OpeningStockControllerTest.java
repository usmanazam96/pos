package com.pos.inventory.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.pos.inventory.application.OpeningStockModels.Result;
import com.pos.inventory.application.OpeningStockService;
import com.pos.platform.api.SetupExceptionHandler;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class OpeningStockControllerTest {
  private final UUID key = UUID.randomUUID(); private final UUID id = UUID.randomUUID();
  private OpeningStockService service; private MockMvc mvc;
  @BeforeEach void setup() {
    service = mock(OpeningStockService.class);
    mvc = MockMvcBuilders.standaloneSetup(new OpeningStockController(service)).setControllerAdvice(new SetupExceptionHandler())
        .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();
  }
  private String source(String quantity) {
    return "{\"locationId\":\"" + id + "\",\"variantId\":\"" + id + "\",\"baseQuantity\":" + quantity
        + ",\"totalCostPkr\":\"123.12345678\",\"evidenceReference\":\"COUNT-1\",\"reason\":\"Opening\"}";
  }
  @Test void proposesExactSourceAndReturnsOriginalRevisionReference() throws Exception {
    when(service.propose(eq(key), any())).thenReturn(new Result(id, 0, "AWAITING_APPROVAL"));
    mvc.perform(post("/api/v1/inventory/openings").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(source("\"10\"")))
        .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(header().string("Vary", "Cookie")).andExpect(header().string("ETag", "\"0\""))
        .andExpect(header().string("Location", "/api/v1/inventory/openings/" + id));
  }
  @Test void refusesCoercedDecimalAndUnknownTenantBeforeCallingOwner() throws Exception {
    mvc.perform(post("/api/v1/inventory/openings").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(source("10")))
        .andExpect(status().isBadRequest());
    mvc.perform(post("/api/v1/inventory/openings").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
        .content(source("\"10\"").replace("}", ",\"tenantId\":\"" + id + "\"}"))).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/inventory/openings/" + id).param("branchId", id.toString())).andExpect(status().isBadRequest());
    verifyNoInteractions(service);
  }
  @Test void approvalRequiresOneStrongEtagAndCommandKey() throws Exception {
    var route = "/api/v1/inventory/openings/" + id + "/approve";
    mvc.perform(post(route).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Checked\"}"))
        .andExpect(status().isPreconditionRequired());
    for (var match : java.util.List.of("*", "W/\"0\"", "\"0\",\"1\"", "-1"))
      mvc.perform(post(route).header("Idempotency-Key", key).header("If-Match", match).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Checked\"}"))
          .andExpect(status().isBadRequest());
    mvc.perform(post(route).header("If-Match", "\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Checked\"}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(service);
  }
  @Test void approvesOnlyRequestedRevisionAndPublishesPendingPostingStatus() throws Exception {
    when(service.approve(eq(key), eq(id), eq(0L), any())).thenReturn(new Result(id, 1, "APPROVED_PENDING_POSTING"));
    mvc.perform(post("/api/v1/inventory/openings/" + id + "/approve").header("Idempotency-Key", key).header("If-Match", "\"0\"")
        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Checked\"}"))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.status").value("APPROVED_PENDING_POSTING"));
  }
}
