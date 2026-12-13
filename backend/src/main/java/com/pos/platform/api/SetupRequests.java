package com.pos.platform.api;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.UUID;

public final class SetupRequests {
  private SetupRequests() {}
  public static void noQuery(HttpServletRequest request) {
    if (!request.getParameterMap().isEmpty()) throw new SetupException("INVALID_QUERY", 400);
  }
  public static UUID key(HttpServletRequest request) {
    var values = Collections.list(request.getHeaders("Idempotency-Key"));
    if (values.isEmpty()) throw new SetupException("IDEMPOTENCY_KEY_REQUIRED", 400);
    if (values.size() != 1 || !values.getFirst().matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))
      throw new SetupException("INVALID_IDEMPOTENCY_KEY", 400);
    return UUID.fromString(values.getFirst());
  }
}
