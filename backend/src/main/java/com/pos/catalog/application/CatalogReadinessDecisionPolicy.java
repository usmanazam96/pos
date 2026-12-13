package com.pos.catalog.application;
/** Live catalog-owned scope/decision lookup. Owner adapters re-evaluate their own evidence after lookup. */
public interface CatalogReadinessDecisionPolicy { CatalogReadinessModels.Decision require(CatalogTradingReadiness.Subject subject,String kind); }
