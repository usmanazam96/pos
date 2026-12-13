package com.pos.settings.application;
import com.pos.access.application.ActiveBranchAccess;
import com.pos.platform.api.SetupException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class ReceiptIssuerIdentityService implements ReceiptIssuerIdentity {
 private final JdbcClient jdbc;
 public ReceiptIssuerIdentityService(JdbcClient jdbc){this.jdbc=jdbc;}
 @Override @Transactional(propagation=Propagation.MANDATORY) public Identity capture(){var a=ActiveBranchAccess.actor();return jdbc.sql("select b.name business_name,r.name branch_name from business b join branch r on r.business_id=b.id where b.id=? and r.id=?").params(a.businessId(),a.activeBranchId()).query((r,n)->new Identity(r.getString("business_name"),r.getString("branch_name"))).optional().orElseThrow(()->new SetupException("RECEIPT_ISSUER_NOT_FOUND",404));}
}
