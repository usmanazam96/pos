package com.pos.pos.application;
import com.pos.hardware.application.HardwarePosSource;
import com.pos.platform.api.SetupException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;
@Service
public class HardwarePosSourceService implements HardwarePosSource {
  private final CashSessionService cash; private final CashSaleService sales; private final JsonMapper json;
  public HardwarePosSourceService(CashSessionService cash,CashSaleService sales,JsonMapper json){this.cash=cash;this.sales=sales;this.json=json;}
  @Override @Transactional(propagation=Propagation.MANDATORY) public void requireRegister(UUID id){cash.register(id);}
  @Override @Transactional(propagation=Propagation.MANDATORY) public void requireOwnedOpenRegister(UUID id){
    cash.require("sales.prepare");var session=cash.current(id);cash.owner(session,false);
    if(!session.status().equals("OPEN"))throw new SetupException("CASH_SESSION_NOT_OPEN",409);
  }
  @Override @Transactional(propagation=Propagation.MANDATORY) public Document receipt(UUID invoiceId){var document=sales.receipt(invoiceId);var r=document.receipt();return new Document(r.invoiceId(),r.registerId(),0,document.digest(),json.writeValueAsString(r));}
}
