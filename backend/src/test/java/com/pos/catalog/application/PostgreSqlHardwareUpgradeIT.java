package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.hardware.application.*;
import com.pos.hardware.application.HardwareModels.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
@SpringBootTest(classes=PosApplication.class,properties="spring.flyway.target=49")
@Testcontainers
class PostgreSqlHardwareUpgradeIT extends CashSaleWorkflowContract {
 @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
 @Autowired HardwareService hardware;
 @Test void populatedV49SaleUpgradesWithoutDevicesGrantsOrImplicitPrintJobs(){
  var session=readySession();var preparation=prep(session,"2");var key=UUID.randomUUID();var input=input(preparation);var invoice=sales.post(key,preparation,0,input);var frozen=sales.receipt(invoice.invoiceId());int receipts=count("command_receipt"),events=count("audit_event");
  var latest=Flyway.configure().dataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();assertEquals(4,latest.migrate().migrationsExecuted);assertEquals("53",latest.info().current().getVersion().toString());latest.validate();
  assertEquals(0,count("hw_owned_device"));assertEquals(0,count("hw_receipt_job"));assertEquals(0,jdbc.sql("select count(*) from access_role_permission where role_id=? and permission_code like 'hardware.%'").param(role).query(Integer.class).single());assertEquals(receipts,count("command_receipt"));assertEquals(events,count("audit_event"));assertEquals(frozen,sales.receipt(invoice.invoiceId()));assertEquals(invoice,sales.post(key,preparation,0,input));
  for(var code:HardwareWorkflowContract.HARDWARE)jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,"hardware."+code).update();var device=hardware.register(UUID.randomUUID(),new RegisterInput(cash.session(session).registerId(),Kind.RECEIPT_PRINTER,"BROWSER","Browser target","Manual dialog","Explicit target after upgrade"));var job=hardware.request(UUID.randomUUID(),invoice.invoiceId(),0,new PrintInput(device.id(),"Request frozen receipt after upgrade"));hardware.handoff(UUID.randomUUID(),job.id(),0,new Reason("Manual handoff after upgrade"));assertEquals(frozen.digest(),hardware.artifact(job.id()).receiptDigest());assertEquals(1,count("pos_cash_invoice"));assertEquals("8",stock.balance(location,variant).onHand());assertEquals(0,latest.migrate().migrationsExecuted);
 }
}
