package vigil.api;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;
import vigil.shared.VigilError;
import vigil.shared.VigilError.Code;

/**
 * The opaque cursors of AR-I-64 and AR-I-81 (AR-I-01): {@code {epoch milliseconds}.{tie breaker}}
 * in base64url without padding, the tie breaker a UUID (usage records) or a whole number (audit
 * sequence). A text that is not such a cursor is bad_request.
 */
final class PageCursor {

  private static final Pattern BASE64URL = Pattern.compile("^[A-Za-z0-9_-]+$");
  private static final Pattern MILLIS = Pattern.compile("^-?[0-9]{1,18}$");
  private static final Pattern SEQUENCE = Pattern.compile("^[0-9]{1,18}$");
  private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

  /** A decoded cursor. */
  record Parts(Instant at, String tieBreaker) {}

  private PageCursor() {}

  static String encode(Instant at, String tieBreaker) {
    return ENCODER.encodeToString(
        (at.toEpochMilli() + "." + tieBreaker).getBytes(StandardCharsets.US_ASCII));
  }

  /** The cursor's time and a UUID tie breaker, or {@code null} for no cursor. */
  static Parts withId(String text) {
    Parts parts = decode(text);
    if (parts != null && !IncidentGuard.UUID_TEXT.matcher(parts.tieBreaker()).matches()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return parts;
  }

  /** The cursor's time and a whole-number tie breaker, or {@code null} for no cursor. */
  static Parts withSequence(String text) {
    Parts parts = decode(text);
    if (parts != null && !SEQUENCE.matcher(parts.tieBreaker()).matches()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return parts;
  }

  static UUID id(Parts parts) {
    return UUID.fromString(parts.tieBreaker());
  }

  private static Parts decode(String text) {
    if (text == null) {
      return null;
    }
    if (!BASE64URL.matcher(text).matches()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    String value;
    try {
      value = new String(DECODER.decode(text), StandardCharsets.ISO_8859_1);
    } catch (IllegalArgumentException e) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    int dot = value.indexOf('.');
    if (dot < 0 || !MILLIS.matcher(value.substring(0, dot)).matches()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    Parts parts =
        new Parts(
            Instant.ofEpochMilli(Long.parseLong(value.substring(0, dot))),
            value.substring(dot + 1));
    if (!encode(parts.at(), parts.tieBreaker()).equals(text)) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return parts;
  }
}
