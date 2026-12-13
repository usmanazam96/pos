package com.pos.access.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Request-local evidence; this is not a reusable authorization token. */
public record AccessDecision(
    boolean allowed,
    UUID decisionId,
    long policyVersion,
    List<UUID> grantIds,
    Set<String> fieldMask,
    String requiredApproval) {

  public AccessDecision {
    grantIds = List.copyOf(grantIds);
    fieldMask = Set.copyOf(fieldMask);
  }
}