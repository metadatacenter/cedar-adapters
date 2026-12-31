package org.metadatacenter.cadsr.ingestor.direct.mapping;

import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Identifies each choice by domain public ID, representative meaning ID and exact submitted code.
 * The literal code= keeps a code such as "." intact under URL normalization. The value meaning
 * version stays in the crosswalk. Encode UTF-8 bytes using only RFC 3986 unreserved characters.
 */
public final class CodeIris {

  private CodeIris() {
  }

  static boolean validMeaningId(@Nullable String id) {
    return id != null && !id.isEmpty() && id.chars().allMatch(c -> c >= '0' && c <= '9');
  }

  public static String iri(String namespace, String domainPublicId, String meaningId, String code) {
    if (!validMeaningId(meaningId) || code == null || code.isEmpty()) {
      throw new IllegalArgumentException("A permissible value needs a numeric value meaning ID and a nonempty code");
    }
    String prefix = namespace.endsWith("/") ? namespace : namespace + "/";
    return prefix + encode(domainPublicId) + "/meanings/" + meaningId + "/code=" + encode(code);
  }

  /** Recover the exact code only from a canonical IRI belonging to this domain. */
  public static @Nullable String code(String namespace, String domainPublicId, @Nullable String iri) {
    String prefix = (namespace.endsWith("/") ? namespace : namespace + "/") + encode(domainPublicId) + "/meanings/";
    if (iri == null || !iri.startsWith(prefix)) return null;
    int separator = iri.indexOf("/code=", prefix.length());
    if (separator < 0) return null;
    try {
      String code = decode(iri.substring(separator + "/code=".length()));
      String canonical = iri(namespace, domainPublicId, iri.substring(prefix.length(), separator), code);
      return iri.equals(canonical) ? code : null;
    } catch (IllegalArgumentException malformed) {
      return null;
    }
  }

  static String encode(String text) {
    StringBuilder out = new StringBuilder();
    for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
      int c = b & 0xff;
      if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
          || c == '-' || c == '.' || c == '_' || c == '~') {
        out.append((char) c);
      } else {
        out.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
            .append(Character.toUpperCase(Character.forDigit(c & 0xf, 16)));
      }
    }
    return out.toString();
  }

  static String decode(String encoded) {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    for (int i = 0; i < encoded.length(); i++) {
      char c = encoded.charAt(i);
      if (c == '%' && i + 2 < encoded.length()) {
        bytes.write(Integer.parseInt(encoded.substring(i + 1, i + 3), 16));
        i += 2;
      } else {
        bytes.write(c);
      }
    }
    return bytes.toString(StandardCharsets.UTF_8);
  }
}
