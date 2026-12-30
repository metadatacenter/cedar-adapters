package org.metadatacenter.adapters.common;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Format constants and identifier checks for {@code CEDAR-VOCAB-JSON} v1, the standards-agnostic
 * neutral vocabulary interchange format ingested by {@code cedar-terminology-server-ingest}.
 */
public final class NeutralVocabularyFormat {

  public static final String FORMAT = "CEDAR-VOCAB-JSON";
  public static final int SCHEMA_VERSION = 1;

  public static final String RELATION_SUBSUMPTION = "subsumption";
  public static final String RELATION_MEMBERSHIP = "membership";
  public static final Set<String> VALID_RELATION_TYPES = Set.of(RELATION_SUBSUMPTION, RELATION_MEMBERSHIP);

  public static final String DEFAULT_SUBSUMPTION_PREDICATE = "rdfs:subClassOf";
  public static final String DEFAULT_MEMBERSHIP_PREDICATE = "skos:member";

  public static final String DEFAULT_LABEL_PROPERTY = "rdfs:label";
  public static final String DEFAULT_SYNONYM_PROPERTY = "skos:altLabel";
  public static final String DEFAULT_DEFINITION_PROPERTY = "skos:definition";
  public static final String DEFAULT_NOTATION_PROPERTY = "skos:notation";

  public static final String DEFAULT_SOURCE_SYSTEM = "neutral";
  public static final String DEFAULT_BACKEND = "neutral-file";
  public static final String DEFAULT_VIEWING_RESTRICTION = "public";

  public static final Pattern ACRONYM_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]*");

  private NeutralVocabularyFormat() {}

  public static String defaultPredicateFor(String relationType) {
    return RELATION_MEMBERSHIP.equals(relationType)
        ? DEFAULT_MEMBERSHIP_PREDICATE
        : DEFAULT_SUBSUMPTION_PREDICATE;
  }

  public static boolean isValidIri(@Nullable String value) {
    if (value == null || value.isBlank()) {
      return false;
    }
    for (int i = 0; i < value.length(); i++) {
      if (Character.isWhitespace(value.charAt(i))) {
        return false;
      }
    }
    try {
      URI uri = URI.create(value);
      String scheme = uri.getScheme();
      if (scheme == null || scheme.isBlank() || !uri.isAbsolute()) {
        return false;
      }
      String lower = scheme.toLowerCase(Locale.ROOT);
      if ("http".equals(lower) || "https".equals(lower)) {
        return uri.getHost() != null && !uri.getHost().isBlank();
      }
      return uri.getRawSchemeSpecificPart() != null && !uri.getRawSchemeSpecificPart().isBlank();
    } catch (IllegalArgumentException invalid) {
      return false;
    }
  }
}
