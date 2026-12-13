package com.pos.pricing.api;

import com.pos.access.application.AccessPolicyService.AuthorizationUnavailableException;
import com.pos.catalog.application.CatalogException;
import com.pos.catalog.domain.CatalogValidationException;
import com.pos.platform.idempotency.LocalCommandExecutor.CommandStorageUnavailableException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import com.pos.pricing.application.PricingException;
import com.pos.pricing.domain.PricingValidationException;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = PricingController.class)
public class PricingExceptionHandler {

  @ExceptionHandler(PricingException.class)
  public ResponseEntity<Problem> pricing(PricingException exception) {
    return problem(exception.status(), exception.code(), false);
  }

  @ExceptionHandler({PricingValidationException.class, CatalogValidationException.class})
  public ResponseEntity<Problem> validation(RuntimeException exception) {
    var code = exception instanceof PricingValidationException pricing ? pricing.code()
        : ((CatalogValidationException) exception).code();
    return problem(422, code, false);
  }

  @ExceptionHandler(CatalogException.class)
  public ResponseEntity<Problem> catalog(CatalogException exception) {
    return problem(exception.status(), exception.code(), false);
  }

  @ExceptionHandler(IdempotencyConflictException.class)
  public ResponseEntity<Problem> conflict() { return problem(409, "IDEMPOTENCY_PAYLOAD_MISMATCH", false); }

  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Problem> forbidden() { return problem(403, "FORBIDDEN", false); }

  @ExceptionHandler({AuthorizationUnavailableException.class, CommandStorageUnavailableException.class,
      DataAccessException.class})
  public ResponseEntity<Problem> unavailable() { return problem(503, "PRICING_UNAVAILABLE", true); }

  @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
      ServletRequestBindingException.class})
  public ResponseEntity<Problem> invalid() { return problem(400, "INVALID_REQUEST", false); }

  private static ResponseEntity<Problem> problem(int status, String code, boolean retryable) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE)
        .body(new Problem(code, "The pricing request could not be completed", List.of(), UUID.randomUUID(), retryable));
  }

  public record Problem(String code, String message, List<Object> fieldErrors, UUID correlationId, boolean retryable) {}
}