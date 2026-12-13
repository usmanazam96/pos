package com.pos.pos.api;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.pos.application.*;
import com.pos.pos.application.CashSaleModels.*;
import com.pos.platform.api.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
class CashSaleControllerTest {
 private final UUID id=UUID.randomUUID(),key=UUID.randomUUID(),invoice=UUID.randomUUID();private CashSaleService service;private MockMvc mvc;
 @BeforeEach void setup(){service=mock(CashSaleService.class);mvc=MockMvcBuilders.standaloneSetup(new CashSaleController(service)).setControllerAdvice(new SetupExceptionHandler()).setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
 private String path(){return "/api/v1/pos/cash-preparations/"+id+"/post";}
 private String body(){return "{\"preparationDigest\":\""+"a".repeat(64)+"\",\"reason\":\"Confirm cash received\"}";}
 @Test void originalKeyRevisionAndDigestAreBoundToPostedInvoiceReference()throws Exception{when(service.post(eq(key),eq(id),eq(0L),any())).thenReturn(new Result(invoice,0,"POSTED"));mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isCreated()).andExpect(header().string("Location","/api/v1/pos/cash-invoices/"+invoice)).andExpect(header().string("ETag","\"0\"")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie")).andExpect(jsonPath("$.invoiceId").value(invoice.toString())).andExpect(jsonPath("$.status").value("POSTED"));}
 @Test void clientMoneyStockOwnerAndReadinessOverridesNeverReachThePostingOwner()throws Exception{for(var field:List.of("tenantId","ownerId","receivedCash","quantity","net","tax","cost","skipCompliance","skipStock"))mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content(body().replace("}",",\""+field+"\":true}"))).andExpect(status().isBadRequest());mvc.perform(post(path()).param("skipTax","true").header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void originalStrongRevisionIsRequiredAndLiveOwnerConflictsRemainFailClosed()throws Exception{mvc.perform(post(path()).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isPreconditionRequired());mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","W/\"0\"").contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isBadRequest());when(service.post(any(),any(),anyLong(),any())).thenThrow(new SetupException("COMPLIANCE_PROFILE_CONTROLS_REQUIRED",409));mvc.perform(post(path()).header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMPLIANCE_PROFILE_CONTROLS_REQUIRED"));}
 @Test void historicalReceiptReadIsPrivateAndAcceptsNoRecalculationSelectors()throws Exception{mvc.perform(get("/api/v1/pos/cash-invoices/"+invoice+"/receipt").param("asOf","2020-01-01")).andExpect(status().isBadRequest());verifyNoInteractions(service);mvc.perform(get("/api/v1/pos/cash-invoices/"+invoice+"/receipt")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));verify(service).receipt(invoice);}
}
