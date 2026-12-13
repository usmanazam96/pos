package com.pos.catalog.domain;

public final class CatalogValidationException extends IllegalArgumentException {

  private final String code;

  public CatalogValidationException(String code) {
    super("The catalog input is invalid");
    this.code = code;
  }

  public String code() {
    return code;
  }
}