package com.pos.settings.application;
/** Internal selected-business/branch display facts. Financial purpose authorization belongs to the caller. */
public interface ReceiptIssuerIdentity {
 Identity capture();
 record Identity(String businessName,String branchName) {}
}
