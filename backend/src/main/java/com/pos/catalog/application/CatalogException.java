package com.pos.catalog.application;

/** Stable, sanitized business failures; never carries SQL, user input or an inaccessible identity. */
public final class CatalogException extends RuntimeException {

  private final String code;
  private final int status;

  public CatalogException(String code, int status) {
    super("The catalog request could not be completed");
    this.code = code;
    this.status = status;
  }

  public String code() { return code; }

  public int status() { return status; }
}