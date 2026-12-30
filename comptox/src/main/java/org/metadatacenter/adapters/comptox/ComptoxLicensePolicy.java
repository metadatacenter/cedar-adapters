package org.metadatacenter.adapters.comptox;

import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Enforces copyright and licensing guardrails before CompTox / EPA lists or vocabularies are
 * fetched or emitted for CEDAR ingestion.
 *
 * <p>Core EPA-authored works are U.S. public domain (17 U.S.C. § 105), but EPA's CTX API also
 * redistributes third-party lists with incompatible terms and tags Wikipedia CC BY-SA lists with
 * {@code type: "federal"}. This policy therefore:
 * <ol>
 *   <li>Explicitly rejects known restricted third-party lists ({@code DRUGBANK}, {@code DRUGBANKV2},
 *       {@code T3DB}, {@code LIPIDMAPSv2}, {@code COSMOSDB}, {@code SWISSLIPIDS2022}) and CC BY-SA
 *       Wikipedia lists ({@code WIKIANTISEPTICS}, {@code WIKIFLAVORS}), regardless of CTX's
 *       {@code type} field.</li>
 *   <li>Allowlists only audited EPA/federal public-domain lists and approved open-license
 *       vocabularies with recorded attribution (such as OECD-derived Functional Use Categories and
 *       audited CC-BY NORMAN lists) — never trusting CTX {@code type: "federal"} alone.</li>
 *   <li>Requires every emitted vocabulary to carry an allowlisted license and, for attribution
 *       licenses, recorded attribution text.</li>
 * </ol>
 */
public final class ComptoxLicensePolicy {

  /** Normalized allowlist of public-domain and compatible open redistribution licenses. */
  public static final Set<String> ALLOWED_LICENSES = Set.of(
      "public",
      "public-domain",
      "us-gov-public-domain",
      "cc0",
      "cc0-1.0",
      "cc-by-4.0",
      "cc-by-3.0",
      "oecd-attribution",
      "mit",
      "apache-2.0",
      "bsd-2-clause",
      "bsd-3-clause");

  /** Licenses that require explicit attribution recorded in provenance metadata. */
  public static final Set<String> ATTRIBUTION_REQUIRED_LICENSES = Set.of(
      "cc-by-4.0",
      "cc-by-3.0",
      "oecd-attribution");

  /**
   * Explicitly prohibited CompTox lists (normalized uppercase key -> rejection reason).
   * Never admitted even if CTX metadata marks {@code type: "federal"}.
   */
  public static final Map<String, String> REJECTED_LISTS;

  /**
   * Audited allowlist of CompTox lists and vocabularies permitted for bulk offline ingestion.
   * Keyed by normalized uppercase identifier.
   */
  public static final Map<String, AuditedSource> AUDITED_SOURCES;

  public record AuditedSource(
      String key,
      String license,
      String attribution,
      String policyBasis) {}

  static {
    Map<String, String> rejected = new LinkedHashMap<>();
    rejected.put("DRUGBANK", "Restricted third-party database (DrugBank non-commercial/commercial license)");
    rejected.put("DRUGBANKV2", "Restricted third-party database (DrugBank non-commercial/commercial license)");
    rejected.put("T3DB", "Restricted third-party database (Toxin and Toxin Target Database terms)");
    rejected.put("LIPIDMAPSV2", "Restricted third-party database (LIPID MAPS redistribution restrictions)");
    rejected.put("COSMOSDB", "Restricted third-party database (COSMOS DB redistribution restrictions)");
    rejected.put("SWISSLIPIDS2022", "Restricted third-party database (SwissLipids redistribution terms)");
    rejected.put("WIKIANTISEPTICS", "CC BY-SA Wikipedia list (incompatible share-alike license; CTX type=federal is not sufficient)");
    rejected.put("WIKIFLAVORS", "CC BY-SA Wikipedia list (incompatible share-alike license; CTX type=federal is not sufficient)");
    REJECTED_LISTS = Collections.unmodifiableMap(rejected);

    Map<String, AuditedSource> audited = new LinkedHashMap<>();
    register(audited, "EPA-PFAS", "US-Gov-Public-Domain",
        "U.S. Environmental Protection Agency (SRS Methods 533 & 537.1; CompTox Chemicals Dashboard)",
        "Audited EPA public-domain drinking-water method lists (17 U.S.C. 105)");
    register(audited, "EPAPFASCAT", "US-Gov-Public-Domain",
        "U.S. Environmental Protection Agency (CompTox Chemicals Dashboard EPAPFASCAT)",
        "Audited EPA public-domain PFAS category list (112 category DTXSIDs; 17 U.S.C. 105)");
    register(audited, "PFASTRIV2", "US-Gov-Public-Domain",
        "U.S. Environmental Protection Agency (CompTox Chemicals Dashboard PFASTRIV2)",
        "Audited EPA public-domain Toxics Release Inventory PFAS list (17 U.S.C. 105)");
    register(audited, "PFOAPFOSCERCLAV1", "US-Gov-Public-Domain",
        "U.S. Environmental Protection Agency (CompTox Chemicals Dashboard PFOAPFOSCERCLAV1)",
        "Audited EPA public-domain CERCLA PFOA/PFOS hazardous substances list (17 U.S.C. 105)");
    register(audited, "PFASDEV5", "US-Gov-Public-Domain",
        "U.S. Environmental Protection Agency (CompTox Chemicals Dashboard PFASDEV5)",
        "Audited EPA public-domain PFAS UVCBs/polymers development list (17 U.S.C. 105)");
    register(audited, "CPDAT-PUC", "US-Gov-Public-Domain",
        "U.S. Environmental Protection Agency (CPDat Product Use Categories)",
        "Audited EPA public-domain exposure product use taxonomy (17 U.S.C. 105)");
    register(audited, "CPDAT-LPT", "US-Gov-Public-Domain",
        "U.S. Environmental Protection Agency (CPDat List Presence Tags)",
        "Audited EPA public-domain exposure list presence taxonomy (17 U.S.C. 105)");
    register(audited, "MMDB-MEDIA", "US-Gov-Public-Domain",
        "U.S. Environmental Protection Agency (MMDB Harmonized Media)",
        "Audited EPA public-domain Multimedia Monitoring Database harmonized media (17 U.S.C. 105)");
    register(audited, "CPDAT-FUNC-USE", "OECD-Attribution",
        "U.S. EPA CPDat Harmonized Functional Use Categories, derived from OECD Internationally Harmonised Functional, Product and Article Use Categories (ENV/JM/MONO(2017)14)",
        "Audited EPA vocabulary derived from OECD harmonised functional use categories with required attribution");
    register(audited, "TOXCAST-ASSAYS", "US-Gov-Public-Domain",
        "U.S. Environmental Protection Agency (ToxCast / InvitroDB Assay Annotations)",
        "Audited EPA public-domain bioactivity assay annotations (17 U.S.C. 105)");
    // Approved CC-BY NORMAN Suspect List Exchange lists (open CC-BY-4.0 with attribution)
    register(audited, "NORMANSUSDAT", "CC-BY-4.0",
        "NORMAN Network Suspect List Exchange (SUSDAT), licensed under CC-BY-4.0",
        "Audited open-license CC-BY-4.0 NORMAN list with required attribution");
    register(audited, "NORMANPFAS", "CC-BY-4.0",
        "NORMAN Network Suspect List Exchange (PFAS), licensed under CC-BY-4.0",
        "Audited open-license CC-BY-4.0 NORMAN list with required attribution");
    AUDITED_SOURCES = Collections.unmodifiableMap(audited);
  }

  private static void register(Map<String, AuditedSource> target, String key, String license,
                               String attribution, String basis) {
    target.put(normalizeKey(key), new AuditedSource(key, license, attribution, basis));
  }

  private ComptoxLicensePolicy() {}

  public static boolean isAllowed(@Nullable String license) {
    if (license == null || license.isBlank()) {
      return false;
    }
    return ALLOWED_LICENSES.contains(license.trim().toLowerCase(Locale.ROOT));
  }

  public static boolean requiresAttribution(@Nullable String license) {
    if (license == null || license.isBlank()) {
      return false;
    }
    return ATTRIBUTION_REQUIRED_LICENSES.contains(license.trim().toLowerCase(Locale.ROOT));
  }

  public static boolean isRejectedList(@Nullable String listName) {
    if (listName == null || listName.isBlank()) {
      return false;
    }
    return REJECTED_LISTS.containsKey(normalizeKey(listName));
  }

  public static boolean isAuditedSource(@Nullable String sourceKey) {
    if (sourceKey == null || sourceKey.isBlank()) {
      return false;
    }
    return AUDITED_SOURCES.containsKey(normalizeKey(sourceKey));
  }

  public static @Nullable AuditedSource findAuditedSource(@Nullable String sourceKey) {
    if (sourceKey == null || sourceKey.isBlank()) {
      return null;
    }
    return AUDITED_SOURCES.get(normalizeKey(sourceKey));
  }

  public static String requireAllowed(@Nullable String license) {
    if (license == null || !isAllowed(license)) {
      throw new IllegalArgumentException(
          "Refusing to emit vocabulary under non-allowlisted license '" + license
              + "'; allowed licenses: " + ALLOWED_LICENSES);
    }
    return license.trim();
  }

  /**
   * Validates that a license is allowlisted and, when attribution is required (e.g. CC-BY or
   * OECD-derived), that attribution text is recorded.
   */
  public static String requireAllowedWithAttribution(@Nullable String license, @Nullable String attribution) {
    String validated = requireAllowed(license);
    if (requiresAttribution(validated) && (attribution == null || attribution.isBlank())) {
      throw new IllegalArgumentException(
          "License '" + validated + "' requires non-blank attribution recorded in provenance");
    }
    return validated;
  }

  /**
   * Enforces the audited source allowlist and explicit third-party / share-alike denylist.
   * CTX's {@code type: "federal"} flag is never sufficient on its own because CTX assigns it to
   * Wikipedia CC BY-SA lists such as {@code WIKIANTISEPTICS} and {@code WIKIFLAVORS}.
   */
  public static AuditedSource requireAuditedSource(@Nullable String sourceKey, @Nullable String ctxType) {
    if (sourceKey == null || sourceKey.isBlank()) {
      throw new IllegalArgumentException("CompTox source/list name is required");
    }
    String normalized = normalizeKey(sourceKey);
    String rejection = REJECTED_LISTS.get(normalized);
    if (rejection != null) {
      throw new IllegalArgumentException(
          "Refusing prohibited CompTox list '" + sourceKey.trim() + "': " + rejection
              + (ctxType != null && !ctxType.isBlank() ? " (CTX type='" + ctxType + "' does not override policy)" : ""));
    }
    AuditedSource audited = AUDITED_SOURCES.get(normalized);
    if (audited == null) {
      throw new IllegalArgumentException(
          "Refusing unaudited CompTox list '" + sourceKey.trim()
              + "': only audited EPA public-domain and open-license vocabularies are permitted"
              + (ctxType != null && !ctxType.isBlank() ? " (CTX type='" + ctxType + "' is not trusted alone)" : ""));
    }
    requireAllowedWithAttribution(audited.license(), audited.attribution());
    return audited;
  }

  private static String normalizeKey(String key) {
    return key.trim().toUpperCase(Locale.ROOT);
  }
}
