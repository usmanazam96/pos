package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.hardware.application.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
@SpringBootTest(classes=PosApplication.class,properties="spring.flyway.target=51")
@Testcontainers
class PostgreSqlDeviceProfileUpgradeIT extends HardwareWorkflowContract {
 @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
 @Test void populatedV51DeviceAndUncertainReceiptUpgradeWithoutProfilesGrantsOrRecoveryChanges(){
  var sale=sold();var d=printer(sale.register());var root=printJob(sale,d);var key=UUID.randomUUID();var handoff=hardware.handoff(key,root,0,printReason());var artifact=hardware.artifact(root);int commands=count("command_receipt"),events=count("audit_event");
  var latest=Flyway.configure().dataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();assertEquals(2,latest.migrate().migrationsExecuted);latest.validate();assertEquals("53",latest.info().current().getVersion().toString());
  assertEquals(0,count("hw_device_profile"));assertEquals(0,count("hw_profile_event"));assertEquals(0,jdbc.sql("select count(*) from access_role_permission where role_id=? and permission_code like 'hardware.profiles.%'").param(role).query(Integer.class).single());assertEquals(commands,count("command_receipt"));assertEquals(events,count("audit_event"));assertEquals(artifact,hardware.artifact(root));assertEquals(handoff,hardware.handoff(key,root,0,printReason()));assertEquals(1,hardware.job(root).attemptCount());assertEquals(1,count("pos_cash_invoice"));assertEquals("8",stock.balance(location,variant).onHand());assertEquals(0,latest.migrate().migrationsExecuted);
 }
}
