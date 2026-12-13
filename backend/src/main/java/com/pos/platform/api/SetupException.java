package com.pos.platform.api;

public final class SetupException extends RuntimeException {
  private final String code;
  private final int status;
  public SetupException(String code, int status) { super(code); this.code = code; this.status = status; }
  public String code() { return code; }
  public int status() { return status; }
}
