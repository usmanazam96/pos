package com.pos.settings.application;
import com.pos.access.application.BrowserActor;
import java.util.UUID;
import java.time.Instant;
/** Transactional, explicit covered-branch facts at one server evaluation instant. */
public interface BranchContextReadiness { BranchContextModels.Snapshot captureReadiness(BrowserActor actor,UUID branch,Instant at); }
