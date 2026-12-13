package com.pos.access.application;

import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

/** Explicit administrative identity-readiness purpose; never a checkout grant or actor/context switch. */
public final class ReadinessAccess {
  private ReadinessAccess() {}
  public static BrowserActor actor(){var a=SecurityContextHolder.getContext().getAuthentication();if(a==null||!a.isAuthenticated()||!(a.getPrincipal() instanceof BrowserActor actor)||actor.businessId()==null)throw new AccessDeniedException("Verified business required");return actor;}
  public static void require(AccessPolicy access,String permission,String action,UUID branch){var a=actor();access.require(a,permission,new ResourceContext(a.businessId(),branch==null?ResourceContext.ScopeKind.ORGANIZATION:ResourceContext.ScopeKind.BRANCH,branch,"catalog",null,null,action,ResourceContext.OwnershipPolicy.NONE,null,ResourceContext.Sensitivity.INTERNAL));}
  public static void branch(AccessPolicy access,BrowserActor expected,UUID branch){if(!actor().equals(expected))throw new AccessDeniedException("Readiness actor mismatch");require(access,"catalog.readiness.use","READINESS_USE",null);require(access,"catalog.readiness.use","READINESS_USE",branch);}
}
