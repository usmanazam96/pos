package com.pos.catalog.application;

public final class CatalogSearchUnavailableException extends RuntimeException {

  public CatalogSearchUnavailableException() {
    super("Catalog search is temporarily unavailable");
  }
}
