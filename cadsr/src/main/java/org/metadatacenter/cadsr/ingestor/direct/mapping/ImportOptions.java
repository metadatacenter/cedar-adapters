package org.metadatacenter.cadsr.ingestor.direct.mapping;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Mapping choices that change what the importer publishes. All of them are recorded in the plan, so a plan digest
 * also identifies the options that produced it.
 *
 * @param codeNamespace       the IRI prefix under which answer identities are minted, as
 *                            {@code <namespace><domain public ID>/meanings/<meaning ID>/code=<encoded code>}. Choose it once;
 *                            changing it changes every answer identity
 * @param codeSourceAcronym   provenance of a permissible value, stored as sourceAcronym in JSON and source in YAML
 * @param includeRetiredCodes whether permissible values with an end date stay members. The default keeps them,
 *                            which preserves the membership the legacy importer offered and the validity of
 *                            existing answers
 * @param allowWidening       whether an existing field may be rebound to rules that accept more than its current
 *                            rules. Off by default
 * @param largeListThreshold  the code count above which a domain is reported as a large list
 * @param durationText        whether new fields may use the reviewed quantity-and-unit text profile
 * @param duration whether to map the reviewed domain to native duration
 * @param nativeBoolean whether to plan reviewed Boolean domains offline
 * @param temporalRules whether temporal definitions own precision and zone permission
 */
public record ImportOptions(
    String codeNamespace,
    String codeSourceAcronym,
    boolean includeRetiredCodes,
    boolean allowWidening,
    int largeListThreshold,
    boolean durationText,
    boolean duration,
    boolean temporalRules,
    boolean nativeBoolean) {

  public ImportOptions(String codeNamespace, String codeSourceAcronym, boolean includeRetiredCodes,
                       boolean allowWidening, int largeListThreshold) {
    this(codeNamespace, codeSourceAcronym, includeRetiredCodes, allowWidening, largeListThreshold,
        false, false, false, false);
  }

  public static final String DEFAULT_CODE_NAMESPACE = "https://repo.metadatacenter.org/cadsr/value-domains/";
  public static final String DEFAULT_CODE_SOURCE_ACRONYM = "caDSR";

  public ImportOptions {
    if (duration && durationText) {
      throw new IllegalArgumentException("--duration and --duration-text are mutually exclusive");
    }
    if (codeNamespace == null || !(codeNamespace.startsWith("https://") || codeNamespace.startsWith("http://"))) {
      throw new IllegalArgumentException("The code namespace must be an absolute http(s) IRI: " + codeNamespace);
    }
    if (!codeNamespace.endsWith("/")) {
      codeNamespace = codeNamespace + "/";
    }
    if (codeSourceAcronym == null || codeSourceAcronym.isBlank()) {
      throw new IllegalArgumentException("The code source acronym must not be blank");
    }
    if (largeListThreshold < 1) {
      throw new IllegalArgumentException("The large list threshold must be positive");
    }
  }

  public static ImportOptions defaults() {
    return new ImportOptions(DEFAULT_CODE_NAMESPACE, DEFAULT_CODE_SOURCE_ACRONYM, true, false, 1000);
  }

  public ImportOptions withIncludeRetiredCodes(boolean value) {
    return new ImportOptions(codeNamespace, codeSourceAcronym, value, allowWidening, largeListThreshold,
        durationText, duration, temporalRules, nativeBoolean);
  }

  public ImportOptions withAllowWidening(boolean value) {
    return new ImportOptions(codeNamespace, codeSourceAcronym, includeRetiredCodes, value, largeListThreshold,
        durationText, duration, temporalRules, nativeBoolean);
  }

  public ImportOptions withLargeListThreshold(int value) {
    return new ImportOptions(codeNamespace, codeSourceAcronym, includeRetiredCodes, allowWidening, value,
        durationText, duration, temporalRules, nativeBoolean);
  }

  public ImportOptions withDurationText(boolean value) {
    return new ImportOptions(codeNamespace, codeSourceAcronym, includeRetiredCodes, allowWidening, largeListThreshold,
        value, duration, temporalRules, nativeBoolean);
  }

  public ImportOptions withDuration(boolean value) {
    return new ImportOptions(codeNamespace, codeSourceAcronym, includeRetiredCodes, allowWidening, largeListThreshold,
        durationText, value, temporalRules, nativeBoolean);
  }

  public ImportOptions withTemporalRules(boolean value) {
    return new ImportOptions(codeNamespace, codeSourceAcronym, includeRetiredCodes, allowWidening, largeListThreshold,
        durationText, duration, value, nativeBoolean);
  }

  public ImportOptions withNativeBoolean(boolean value) {
    return new ImportOptions(codeNamespace, codeSourceAcronym, includeRetiredCodes, allowWidening, largeListThreshold,
        durationText, duration, temporalRules, value);
  }

  public ObjectNode toJson() {
    ObjectNode node = JsonNodeFactory.instance.objectNode();
    node.put("allowWidening", allowWidening);
    node.put("codeNamespace", codeNamespace);
    node.put("codeSourceAcronym", codeSourceAcronym);
    node.put("includeRetiredCodes", includeRetiredCodes);
    node.put("largeListThreshold", largeListThreshold);
    if (durationText) node.put("durationText", true);
    if (duration) node.put("duration", true);
    if (temporalRules) node.put("temporalRules", true);
    if (nativeBoolean) node.put("nativeBoolean", true);
    return node;
  }
}
