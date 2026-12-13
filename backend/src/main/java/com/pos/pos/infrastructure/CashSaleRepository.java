package com.pos.pos.infrastructure;
import com.pos.pos.application.CashSaleModels.*;
import com.pos.pos.application.CashModels.Facts;
import com.pos.catalog.application.CatalogReceiptLabels;
import com.pos.platform.api.SetupException;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
@Repository
public class CashSaleRepository {
 private final JdbcClient jdbc;private final JsonMapper json;
 public CashSaleRepository(JdbcClient jdbc,JsonMapper json){this.jdbc=jdbc;this.json=json;}
 public long number(UUID t,UUID b){jdbc.sql("insert into pos_cash_invoice_counter(tenant_id,branch_id,last_number) select ?,?,0 where not exists(select 1 from pos_cash_invoice_counter where tenant_id=? and branch_id=?)").params(t,b,t,b).update();var n=jdbc.sql("select last_number from pos_cash_invoice_counter where tenant_id=? and branch_id=? for update").params(t,b).query(Long.class).single();if(n==Long.MAX_VALUE)throw new SetupException("INVOICE_NUMBER_LIMIT",409);jdbc.sql("update pos_cash_invoice_counter set last_number=? where tenant_id=? and branch_id=?").params(n+1,t,b).update();return n+1;}
 public UUID byPreparation(UUID t,UUID b,UUID preparation){return jdbc.sql("select id from pos_cash_invoice where tenant_id=? and branch_id=? and preparation_id=?").params(t,b,preparation).query(UUID.class).optional().orElse(null);}
 public void insert(UUID t,Invoice i){var f=i.facts();jdbc.sql("""
  insert into pos_cash_invoice(id,tenant_id,branch_id,invoice_number,display_number,preparation_id,preparation_digest,session_id,owner_id,posted_at,business_date,timezone,currency_code,location_id,variant_id,base_quantity,net,tax,gross,received_cash,change_due,facts,labels,issuer,reason,version)
  values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,0)
  """).params(i.id(),t,i.branchId(),i.number(),i.displayNumber(),i.preparationId(),i.preparationDigest(),i.sessionId(),i.ownerId(),utc(i.postedAt()),i.businessDate(),i.timezone(),i.currencyCode(),f.locationId(),f.variantId(),new BigDecimal(f.baseQuantity()),new BigDecimal(f.tax().net()),new BigDecimal(f.tax().tax()),new BigDecimal(f.tax().gross()),new BigDecimal(f.receivedCash()),new BigDecimal(f.change()),json.writeValueAsString(f),json.writeValueAsString(i.labels()),json.writeValueAsString(i.issuer()),i.reason()).update();}
 public Invoice invoice(UUID t,UUID b,UUID id){return jdbc.sql("select * from pos_cash_invoice where tenant_id=? and branch_id=? and id=?").params(t,b,id).query((r,n)->new Invoice(id,b,r.getLong("invoice_number"),r.getString("display_number"),r.getObject("preparation_id",UUID.class),r.getString("preparation_digest"),r.getObject("session_id",UUID.class),r.getObject("owner_id",UUID.class),r.getObject("posted_at",OffsetDateTime.class).toInstant(),r.getObject("business_date",LocalDate.class),r.getString("timezone"),r.getString("currency_code"),json.readValue(r.getString("facts"),Facts.class),json.readValue(r.getString("labels"),CatalogReceiptLabels.Labels.class),json.readValue(r.getString("issuer"),Issuer.class),r.getString("reason"),r.getLong("version"))).optional().orElseThrow(()->new SetupException("CASH_INVOICE_NOT_FOUND",404));}
 public void cash(UUID t,Invoice i){jdbc.sql("insert into pos_cash_sale_movement(id,tenant_id,branch_id,invoice_id,session_id,actor_id,amount,received_cash,change_due,currency_code,occurred_at) values(?,?,?,?,?,?,?,?,?,'PKR',?)").params(i.id(),t,i.branchId(),i.id(),i.sessionId(),i.ownerId(),new BigDecimal(i.facts().tax().gross()),new BigDecimal(i.facts().receivedCash()),new BigDecimal(i.facts().change()),utc(i.postedAt())).update();}
 public void receipt(UUID t,UUID b,Receipt r){var text=json.writeValueAsString(r);var digest=com.pos.platform.idempotency.LocalCommandExecutor.hashCanonicalPayload("cash-sale-receipt-v1:"+text);jdbc.sql("insert into pos_cash_receipt(invoice_id,tenant_id,branch_id,receipt,digest) values(?,?,?,?,?)").params(r.invoiceId(),t,b,text,digest).update();}
 public ReceiptDocument receipt(UUID t,UUID b,UUID id){return jdbc.sql("select receipt,digest from pos_cash_receipt where tenant_id=? and branch_id=? and invoice_id=?").params(t,b,id).query((r,n)->new ReceiptDocument(json.readValue(r.getString("receipt"),Receipt.class),r.getString("digest"))).optional().orElseThrow(()->new SetupException("CASH_RECEIPT_NOT_FOUND",404));}
 private static OffsetDateTime utc(Instant i){return i.atOffset(ZoneOffset.UTC);}
}
