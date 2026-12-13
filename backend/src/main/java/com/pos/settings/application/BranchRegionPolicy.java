package com.pos.settings.application;

import com.pos.access.application.BrowserActor;

/** Internal policy prerequisite, not a public settings read or an alternate settings writer. */
public interface BranchRegionPolicy {
  void requireConfigured(BrowserActor actor);
  BranchRegionModels.Region capture(BrowserActor actor);
  BranchRegionModels.Region captureReadiness(BrowserActor actor,java.util.UUID branchId);
}
