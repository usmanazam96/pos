package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.pos.application.CashModels;
import com.pos.tax.application.TaxPolicyModels;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/** Explicit opt-in headed harness; never discovered by ordinary Test/IT patterns or production packaging. */
@SpringBootTest(classes=PosApplication.class,webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,
    properties={"server.address=127.0.0.1","server.port=8080","server.ssl.enabled=true","server.ssl.key-store-type=PKCS12"})
@EnabledIfEnvironmentVariable(named="POS_HARDWARE_ACCEPTANCE",matches="isolated")
@Import(HardwareBrowserAcceptanceHarness.FaultConfiguration.class)
@Testcontainers
class HardwareBrowserAcceptanceHarness extends HardwareWorkflowContract {
  private static final Path DIRECTORY=Path.of(System.getenv().getOrDefault("POS_HARDWARE_ACCEPTANCE_DIRECTORY",".tools/hardware-browser")).toAbsolutePath();
  private static final boolean RESUME="copy-checkpoint".equals(System.getenv("POS_HARDWARE_ACCEPTANCE_RESUME"));
  private static final boolean NEGATIVES="required".equals(System.getenv("POS_HARDWARE_ACCEPTANCE_NEGATIVES"));
  private static final JsonMapper JSON=JsonMapper.builder().build();
  @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",POSTGRES::getJdbcUrl);p.add("spring.datasource.username",POSTGRES::getUsername);p.add("spring.datasource.password",POSTGRES::getPassword);
    p.add("server.ssl.key-store",()->System.getenv("POS_BROWSER_ACCEPTANCE_PFX"));p.add("server.ssl.key-store-password",()->System.getenv("POS_BROWSER_ACCEPTANCE_TLS_PASSWORD"));
  }
  @Autowired PasswordEncoder passwords;
  @Test void holdForHardwareBrowser()throws Exception{
    Files.createDirectories(DIRECTORY);assertFalse(Files.exists(DIRECTORY.resolve("manifest.json")),"Use a fresh evidence directory");
    var sale=sold();var frozen=sales.receipt(sale.invoice());
    jdbc.sql("update branch set name='Receipt acceptance' where id=?").param(branch).update();
    jdbc.sql("update app_user set password_hash=? where id=?").params(passwords.encode("local-browser-acceptance-only"),user).update();
    assertEquals(0,count("hw_owned_device"));assertEquals(0,count("hw_receipt_job"));
    var manifest=new LinkedHashMap<String,Object>(Map.of("scope","DISPOSABLE_HARDWARE_BROWSER_ONLY","url","https://localhost:5173/app/hardware","username",user.toString(),"businessId",tenant.toString(),"branchId",branch.toString(),"registerId",sale.register().toString(),"invoiceId",sale.invoice().toString(),"receiptDigest",frozen.digest()));
    if(NEGATIVES){var wrongRegister=register();var wrongDevice=printer(wrongRegister);manifest.put("wrongRegisterId",wrongRegister.toString());manifest.put("wrongDeviceId",wrongDevice.toString());}
    if(RESUME){
      assertTrue(NEGATIVES,"Copy checkpoint requires negative-mode final state");
      var originalDevice=printer(sale.register());var originalJob=printJob(sale,originalDevice);
      hardware.withdraw(UUID.randomUUID(),originalDevice,0,new com.pos.hardware.application.HardwareModels.Reason("Fresh checkpoint terminal withdrawal"));
      var replacement=printer(sale.register());manifest.put("originalJobId",originalJob.toString());manifest.put("replacementDeviceId",replacement.toString());
      manifest.put("checkpoint","REAL_OWNER_QUEUED_ORIGINAL_WITH_WITHDRAWN_TARGET_NO_COPY");
    }
    Files.writeString(DIRECTORY.resolve("manifest.json"),JSON.writeValueAsString(manifest));
    for(var stage:RESUME?List.of("handoff","artifact"):List.of("request","handoff","artifact"))Files.writeString(DIRECTORY.resolve("fault-"+stage+".once"),"ARMED");
    SecurityContextHolder.clearContext();var deadline=Instant.now().plus(Duration.ofMinutes(45));
    while(!Files.exists(DIRECTORY.resolve("finish"))){
      if(Instant.now().isAfter(deadline))throw new AssertionError("Headed hardware acceptance timed out; no pass recorded");
      if(Files.exists(DIRECTORY.resolve("freeze.once"))&&!Files.exists(DIRECTORY.resolve("freeze.done"))){
        assertTrue(Files.exists(DIRECTORY.resolve("handoff-evidence.json")));as(user,branch);
        cash.stop(UUID.randomUUID(),sale.session(),0,new CashModels.Reason("Stop after committed print handoff"));
        as(reviewer,branch);policies.suspend(UUID.randomUUID(),policy,1,new TaxPolicyModels.Reason("Suspend fresh trading after print handoff"));
        SecurityContextHolder.clearContext();Files.writeString(DIRECTORY.resolve("freeze.done"),"STOPPED_AND_TAX_SUSPENDED");
      }
      Thread.sleep(500);
    }
    as(user,branch);assertTrue(Files.exists(DIRECTORY.resolve("freeze.done")));assertTrue(Files.exists(DIRECTORY.resolve("artifact-evidence.json")));
    var observed=JSON.readTree(Files.readString(DIRECTORY.resolve("ui-observations.json")));
    for(var field:RESUME?List.of("handoffReloadRecovery","artifactGetRetry","reloadDidNotReopenDialog","explicitCopyLabel"):List.of("requestReloadRecovery","handoffReloadRecovery","artifactGetRetry","reloadDidNotReopenDialog","explicitCopyLabel"))assertTrue(observed.path(field).asBoolean(),field);
    if(NEGATIVES&&!RESUME){
      for(var field:List.of("wrongRegisterRefused","duplicateActiveRefused","withdrawnHandoffRefused","reservedCodeRefused","copyDialogCancelled"))assertTrue(observed.path(field).asBoolean(),field);
      var refused=Files.readAllLines(DIRECTORY.resolve("negative-refusals.jsonl")).stream().map(JSON::readTree).map(n->n.path("code").asText()).toList();
      assertTrue(refused.containsAll(List.of("DEVICE_REGISTER_MISMATCH","REGISTER_DEVICE_ALREADY_BOUND","DEVICE_WITHDRAWN","DEVICE_CODE_RESERVED")),refused.toString());
    }else if(!NEGATIVES)assertTrue(observed.path("originalDialogCancelled").asBoolean());
    if(RESUME)assertTrue(observed.path("copyDialogCancelled").asBoolean());
    for(var table:List.of("pos_cash_invoice","inventory_sale_issue","inventory_sale_cost_event","pos_cash_sale_movement","pos_cash_receipt"))assertEquals(1,count(table),table);
    assertEquals("8",stock.balance(location,variant).onHand());assertEquals("80",stock.valuation(variant).carryingValuePkr());
    assertEquals("336.00",jdbc.sql("select sum(amount) from pos_cash_ledger where tenant_id=?").param(tenant).query(java.math.BigDecimal.class).single().setScale(2).toPlainString());
    assertEquals(frozen,sales.receipt(sale.invoice()));assertEquals(NEGATIVES?3:1,count("hw_owned_device"));assertEquals(2,count("hw_receipt_job"));
    var jobs=hardware.discover(sale.invoice()).jobs();assertEquals(List.of(0,1),jobs.stream().map(j->j.copyNumber()).toList());
    for(var j:jobs){boolean undispatched=NEGATIVES&&j.copyNumber()==0;assertEquals(undispatched?"QUEUED":"DELIVERY_UNCERTAIN",j.state());assertEquals(undispatched?0:1,j.attemptCount());assertEquals(frozen.digest(),j.receiptDigest());}
    if(NEGATIVES){assertEquals("WITHDRAWN",hardware.device(jobs.getFirst().deviceId()).status());assertNotEquals(jobs.getFirst().deviceId(),jobs.getLast().deviceId());assertEquals(0L,jobs.getLast().observedOriginalVersion());assertFalse(jobs.getLast().uncertainAcknowledged());}else{assertTrue(jobs.getLast().uncertainAcknowledged());assertEquals(1L,jobs.getLast().observedOriginalVersion());}assertEquals(jobs.getFirst().id(),jobs.getLast().originalJobId());
    for(var stage:RESUME?List.of("handoff"):List.of("request","handoff")){
      var trace=Files.readAllLines(DIRECTORY.resolve(stage+"-trace.jsonl")).stream().map(JSON::readTree).toList();
      var fault=JSON.readTree(Files.readString(DIRECTORY.resolve(stage+"-evidence.json")));var key=fault.path("key").asText();
      var recovered=trace.stream().filter(n->n.path("key").asText().equals(key)).toList();assertEquals(2,recovered.size(),stage);
      assertEquals(recovered.getFirst(),recovered.getLast(),stage+" must replay original source/revision/key/result");
    }
    Files.writeString(DIRECTORY.resolve("result.json"),JSON.writeValueAsString(Map.of("status","RECONCILIATION_PASSED","invoiceId",sale.invoice().toString(),"receiptDigest",frozen.digest(),"jobs",2,"copyNumbers",List.of(0,1),"delivery",NEGATIVES?"QUEUED_ORIGINAL_AND_UNCERTAIN_COPY":"DELIVERY_UNCERTAIN","stock","8","carryingValue","80","drawer","336.00")));
  }
  @TestConfiguration(proxyBeanMethods=false) static class FaultConfiguration{
    @Bean FilterRegistrationBean<OncePerRequestFilter> hardwareAcceptanceFaultFilter(){
      var filter=new OncePerRequestFilter(){
        @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
          var uri=request.getRequestURI();String stage=null;
          if(request.getMethod().equals("POST")&&uri.matches("/api/v1/hardware/receipts/[0-9a-f-]+/print-jobs"))stage="request";
          if(request.getMethod().equals("POST")&&uri.matches("/api/v1/hardware/print-jobs/[0-9a-f-]+/handoff"))stage="handoff";
          if(request.getMethod().equals("GET")&&uri.matches("/api/v1/hardware/print-jobs/[0-9a-f-]+/artifact"))stage="artifact";
          if(request.getMethod().equals("POST")&&uri.equals("/api/v1/hardware/devices"))stage="device";
          if(request.getMethod().equals("POST")&&uri.matches("/api/v1/hardware/devices/[0-9a-f-]+/withdraw"))stage="withdraw";
          if(stage==null){chain.doFilter(request,response);return;}
          var wrapper=new ContentCachingResponseWrapper(response);chain.doFilter(request,wrapper);
          if(NEGATIVES&&wrapper.getStatus()>=400){var problem=JSON.readTree(wrapper.getContentAsByteArray());Files.writeString(DIRECTORY.resolve("negative-refusals.jsonl"),JSON.writeValueAsString(Map.of("path",uri,"status",wrapper.getStatus(),"code",problem.path("code").asText()))+System.lineSeparator(),StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
          if(wrapper.getStatus()>=200&&wrapper.getStatus()<300){
            var facts=JSON.readTree(wrapper.getContentAsByteArray());var captured=new LinkedHashMap<String,Object>();captured.put("path",uri);
            captured.put("id",facts.path(stage.equals("artifact")?"jobId":"id").asText());
            if(!stage.equals("artifact")){captured.put("key",request.getHeader("Idempotency-Key"));captured.put("ifMatch",request.getHeader("If-Match"));captured.put("version",facts.path("version").asLong());}
            var serialized=JSON.writeValueAsString(captured);Files.writeString(DIRECTORY.resolve(stage+"-trace.jsonl"),serialized+System.lineSeparator(),StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            if(Files.deleteIfExists(DIRECTORY.resolve("fault-"+stage+".once"))){
              Files.writeString(DIRECTORY.resolve(stage+"-evidence.json"),serialized);wrapper.resetBuffer();wrapper.setStatus(503);wrapper.setContentType("application/json");wrapper.getWriter().write("{\"code\":\"CONTROLLED_HARDWARE_RESPONSE_LOST\"}");
            }
          }
          wrapper.copyBodyToResponse();
        }
      };var registration=new FilterRegistrationBean<OncePerRequestFilter>(filter);registration.setOrder(Ordered.LOWEST_PRECEDENCE);return registration;
    }
  }
}
