package com.pos.platform.security;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@Component
public final class InstalledEndpointValidator implements SmartInitializingSingleton {

  private final InstalledEndpointRegistry registry;
  private final RequestMappingHandlerMapping handlerMapping;

  public InstalledEndpointValidator(
      InstalledEndpointRegistry registry,
      @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping) {
    this.registry = registry;
    this.handlerMapping = handlerMapping;
  }

  @Override
  public void afterSingletonsInstantiated() {
    registry.validate(handlerMapping.getHandlerMethods());
  }
}