package com.pos.compliance.application;
import com.pos.catalog.application.CatalogReadinessModels.*;
import com.pos.catalog.application.CatalogTradingReadiness.Subject;
/** Internal owner evaluation; no HTTP body can provide branch evidence. */
public interface ComplianceCatalogReadiness { Evaluation evaluate(Subject subject,Scope scope); }
