package com.pos.pos.api;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pos.hardware.api.*;
import com.pos.hardware.application.*;
import com.pos.hardware.application.HardwareModels.Result;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
class DeviceProfileControllerTest {
 DeviceProfileService service;MockMvc http;UUID id=UUID.randomUUID(),key=UUID.randomUUID();
 @BeforeEach void setup(){service=mock(DeviceProfileService.class);http=MockMvcBuilders.standaloneSetup(new DeviceProfileController(service)).setControllerAdvice(new HardwareExceptionHandler()).setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build())).build();}
 @Test void independentReviewRequiresOriginalVersionAndReturnsProtectedReference()throws Exception{
  when(service.approve(eq(key),eq(id),eq(0L),any())).thenReturn(new Result(id,1,"APPROVED",null));
  http.perform(post("/api/v1/hardware/device-profiles/"+id+"/approve").header("Idempotency-Key",key).header("If-Match","\"0\"").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Independent evidence review\"}"))
   .andExpect(status().isOk()).andExpect(header().string("ETag","\"1\"")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Cookie"));
 }
 @Test void preconditionsAndScopeSelectorsCannotBeSkipped()throws Exception{
  http.perform(post("/api/v1/hardware/device-profiles/"+id+"/withdraw").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Retire\"}")).andExpect(status().isPreconditionRequired());
  http.perform(get("/api/v1/hardware/device-profiles/"+id+"/review").param("branchId",id.toString())).andExpect(status().isBadRequest());verifyNoInteractions(service);
 }
 @Test void clientCannotDeclareApprovedOrPhysicallyDelivered()throws Exception{
  for(var field:List.of("status","commissioned","printed","tenantId","branchId","skipReview"))http.perform(post("/api/v1/hardware/device-profiles").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\""+field+"\":true}")).andExpect(status().isBadRequest());verifyNoInteractions(service);
 }
 @Test void evidenceAndTimesCannotBeCoercedFromNumbers()throws Exception{
  for(var field:List.of("environment","evidenceReference","evidenceDigest","testedAt","validUntil","reason"))http.perform(post("/api/v1/hardware/device-profiles").header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content("{\""+field+"\":123}")).andExpect(status().isBadRequest());verifyNoInteractions(service);
 }
}
