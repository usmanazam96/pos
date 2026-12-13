package com.pos.pos.api;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.pos.application.*;
import com.pos.pos.application.CashModels.*;
import com.pos.platform.api.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
class CashControllerTest {
 private final UUID id=UUID.randomUUID(),key=UUID.randomUUID();private CashSessionService sessions;private CashPreparationService preparations;private MockMvc mvc;
 @BeforeEach void setup(){sessions=mock(CashSessionService.class);preparations=mock(CashPreparationService.class);mvc=MockMvcBuilders.standaloneSetup(new CashController(sessions,preparations)).setControllerAdvice(new SetupExceptionHandler()).setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
 private String path(){return "/api/v1/pos/cash-sessions/"+id+"/preparations";}
 private String input(){return "{\"locationId\":\""+id+"\",\"variantId\":\""+id+"\",\"baseQuantity\":\"2\",\"receivedCash\":\"300.00\",\"reason\":\"Prepare intended cash sale\"}";}
 @Test void preparationUsesOriginalSessionRevisionAndReturnsPrivateNonpostingReference()throws Exception{when(preparations.prepare(eq(key),eq(id),eq(0L),any())).thenReturn(new Result(id,0,"PREPARED"));mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content(input())).andExpect(status().isCreated()).andExpect(header().string("Location","/api/v1/pos/cash-preparations/"+id)).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie")).andExpect(jsonPath("$.status").value("PREPARED"));}
 @Test void strictInputsRejectCallerOwnerTaxPricePaymentAndStockFlags()throws Exception{for(var field:List.of("ownerId","tenantId","branchId","taxRate","unitPrice","paymentMethod","skipCompliance","consumeStock"))mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content(input().replace("}",",\""+field+"\":true}"))).andExpect(status().isBadRequest());for(var body:List.of(input().replace("\"2\"","2"),input().replace("\"300.00\"","300.00")))mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());verifyNoInteractions(preparations,sessions);}
 @Test void originalRevisionIsRequiredAndReadinessQueryHasNoBypassSelectors()throws Exception{mvc.perform(post(path()).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(input())).andExpect(status().isPreconditionRequired());mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","W/\"0\"").contentType(MediaType.APPLICATION_JSON).content(input())).andExpect(status().isBadRequest());mvc.perform(get("/api/v1/pos/cash-preparations/"+id+"/readiness").param("skipTax","true")).andExpect(status().isBadRequest());verifyNoInteractions(preparations,sessions);}
 @Test void applicableComplianceConflictIsNeverTranslatedIntoPaymentAuthority()throws Exception{when(preparations.prepare(any(),any(),anyLong(),any())).thenThrow(new SetupException("COMPLIANCE_PROFILE_CONTROLS_REQUIRED",409));mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content(input())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMPLIANCE_PROFILE_CONTROLS_REQUIRED"));}
 @Test void safetyStopUsesOriginalSessionVersionAndDoesNotExposeASettlementRoute()throws Exception{when(sessions.stop(eq(key),eq(id),eq(0L),any())).thenReturn(new Result(id,1,"STOPPED"));mvc.perform(post("/api/v1/pos/cash-sessions/"+id+"/stop").header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Stop accepting cash\"}")).andExpect(status().isOk()).andExpect(header().string("ETag","\"1\"")).andExpect(jsonPath("$.status").value("STOPPED"));}
}
