package com.pos.catalog.application;

import com.pos.access.application.BrowserActor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** Short-lived, authenticated navigation state; restarting the process requires restarting the page. */
@Component
public final class CatalogCursor {

  private final byte[] secret = new byte[32];

  public CatalogCursor() { new SecureRandom().nextBytes(secret); }

  public record Position(Instant cutoff, Instant lastAt, UUID lastId) {}

  public Position read(String token, BrowserActor actor, String queryBinding) {
    if (token == null) {
      return new Position(Instant.now().truncatedTo(ChronoUnit.MICROS), null, null);
    }
    try {
      if (token.length() > 1600) { throw new IllegalArgumentException(); }
      var parts = token.split("\\.", -1);
      if (parts.length != 2) { throw new IllegalArgumentException(); }
      var payload = Base64.getUrlDecoder().decode(parts[0]);
      if (!MessageDigest.isEqual(sign(payload), Base64.getUrlDecoder().decode(parts[1]))) {
        throw new IllegalArgumentException();
      }
      var fields = new String(payload, StandardCharsets.UTF_8).split("\\|", -1);
      if (fields.length != 9 || !fields[0].equals("1")
          || !fields[1].equals(actor.businessId().toString()) || !fields[2].equals(actor.userId().toString())
          || !fields[3].equals(Long.toString(actor.authorizationEpoch())) || !fields[4].equals(queryBinding)) {
        throw new IllegalArgumentException();
      }
      var cutoff = Instant.parse(fields[5]);
      var last = Instant.parse(fields[6]);
      if (cutoff.isAfter(Instant.now()) || cutoff.isBefore(Instant.now().minusSeconds(1800))
          || last.isAfter(cutoff) || !fields[8].equals("END")) {
        throw new IllegalArgumentException();
      }
      return new Position(cutoff, last, UUID.fromString(fields[7]));
    } catch (IllegalArgumentException exception) {
      throw new CatalogException("INVALID_CURSOR", 400);
    }
  }

  public String write(Position page, Instant lastAt, UUID lastId, BrowserActor actor, String binding) {
    var payload = String.join("|", "1", actor.businessId().toString(), actor.userId().toString(),
        Long.toString(actor.authorizationEpoch()), binding, page.cutoff().toString(),
        lastAt.toString(), lastId.toString(), "END").getBytes(StandardCharsets.UTF_8);
    var encoder = Base64.getUrlEncoder().withoutPadding();
    return encoder.encodeToString(payload) + "." + encoder.encodeToString(sign(payload));
  }

  private byte[] sign(byte[] payload) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret, "HmacSHA256"));
      return mac.doFinal(payload);
    } catch (java.security.GeneralSecurityException exception) {
      throw new IllegalStateException("Cursor authentication unavailable");
    }
  }
}