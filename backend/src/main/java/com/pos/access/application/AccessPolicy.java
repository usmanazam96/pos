package com.pos.access.application;

public interface AccessPolicy {

  /** Recheck inside the owner transaction; an allow does not waive owner business rules. */
  AccessDecision require(BrowserActor actor, String permission, ResourceContext resourceContext);
}