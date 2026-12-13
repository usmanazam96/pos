package com.pos.tax.application;
import com.pos.catalog.application.CatalogReadinessModels.*;
import com.pos.catalog.application.CatalogTradingReadiness.Subject;
/** Internal owner evaluation; no HTTP body can provide branch evidence. */
public interface TaxCatalogReadiness { Evaluation evaluate(Subject subject,Scope scope); }
