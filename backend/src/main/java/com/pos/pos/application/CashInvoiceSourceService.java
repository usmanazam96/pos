package com.pos.pos.application;
import com.pos.pos.infrastructure.*;
import com.pos.inventory.application.CashSaleIssueSource;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class CashInvoiceSourceService implements CashSaleIssueSource {
 private final CashSessionService sessions;private final CashSaleRepository repository;private final CashRepository cash;
 public CashInvoiceSourceService(CashSessionService sessions,CashSaleRepository repository,CashRepository cash){this.sessions=sessions;this.repository=repository;this.cash=cash;}
 @Override @Transactional(propagation=Propagation.MANDATORY) public CashSaleIssueSource.Source requireInvoice(UUID id){var a=sessions.require("sales.post");var i=repository.invoice(a.businessId(),a.activeBranchId(),id);var s=cash.session(a.businessId(),a.activeBranchId(),i.sessionId(),false);sessions.owner(s,false);if(!s.status().equals("OPEN"))throw new com.pos.platform.api.SetupException("CASH_SESSION_NOT_OPEN",409);var f=i.facts();return new CashSaleIssueSource.Source(i.id(),i.branchId(),i.ownerId(),i.postedAt(),i.businessDate(),i.timezone(),f.locationId(),f.variantId(),f.catalog().baseUnitId(),f.baseQuantity(),f.stock());}
}
