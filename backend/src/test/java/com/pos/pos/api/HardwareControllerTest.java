package com.pos.pos.api;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.hardware.api.HardwareController;
import com.pos.hardware.application.HardwareService;
import com.pos.hardware.application.HardwareModels.*;
import com.pos.platform.api.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
class HardwareControllerTest {
 HardwareService service;MockMvc http;final UUID id=UUID.randomUUID(),key=UUID.randomUUID(),device=UUID.randomUUID();
 @BeforeEach void setup(){service=mock(HardwareService.class);http=MockMvcBuilders.standaloneSetup(new HardwareController(service)).setControllerAdvice(new com.pos.hardware.api.HardwareExceptionHandler()).setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
 @Test void handoffUsesOriginalRevisionAndKeyWithoutAcceptingPhysicalSuccess()throws Exception{when(service.handoff(eq(key),eq(id),eq(0L),any())).thenReturn(new Result(id,1,"DELIVERY_UNCERTAIN",0));http.perform(post("/api/v1/hardware/print-jobs/"+id+"/handoff").header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Explicit handoff\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DELIVERY_UNCERTAIN")).andExpect(header().string("ETag","\"1\"")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie"));}
 @Test void liveStateSuccessFlagsAndCallerReceiptFactsAreRejected()throws Exception{for(var field:List.of("tenantId","branchId","printed","acknowledged","receipt","digest","skipCommissioning","transport"))http.perform(post("/api/v1/hardware/devices").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"registerId\":\""+id+"\",\"kind\":\"RECEIPT_PRINTER\",\"code\":\"P\",\"name\":\"Printer\",\"model\":\"Browser\",\"reason\":\"Explicit target\",\""+field+"\":true}")).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void uncertainCopyAcknowledgementMustBeAnActualBoolean()throws Exception{for(var flag:List.of("1","\"true\""))http.perform(post("/api/v1/hardware/print-jobs/"+id+"/copies").header("Idempotency-Key",key).header("If-Match","\"1\"").contentType(MediaType.APPLICATION_JSON).content("{\"deviceId\":\""+device+"\",\"reason\":\"Explicit copy\",\"acknowledgeUncertainDelivery\":"+flag+"}")).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void strongPreconditionsAndNoRecalculationSelectorsAreRequired()throws Exception{http.perform(post("/api/v1/hardware/receipts/"+id+"/print-jobs").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"deviceId\":\""+device+"\",\"reason\":\"Original\"}")).andExpect(status().isPreconditionRequired());http.perform(get("/api/v1/hardware/print-jobs/"+id+"/artifact").param("recalculate","true")).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void scannerPayloadRemainsAnExactString()throws Exception{http.perform(post("/api/v1/hardware/devices/"+id+"/scan-resolution").contentType(MediaType.APPLICATION_JSON).content("{\"rawValue\":123456789012,\"symbology\":\"UPC_A\"}")).andExpect(status().isBadRequest());verifyNoInteractions(service);}
}
