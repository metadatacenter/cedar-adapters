package org.metadatacenter.adapters.comptox;

import org.jspecify.annotations.Nullable;
import org.metadatacenter.adapters.common.NeutralVocabularyFormat;

import java.util.Locale;

/**
 * Audited CompTox / EPA vocabularies supported by the offline CompTox adapter.
 */
public enum ComptoxVocabulary {

  EPA_PFAS(
      "epa-pfas",
      "EPA-PFAS",
      Kind.SRS_METHOD_LIST,
      NeutralVocabularyFormat.RELATION_MEMBERSHIP,
      "https://metadatacenter.org/terminology/value-sets/epa-pfas",
      "EPA PFAS drinking-water methods (533 & 537.1)",
      null,
      null,
      "US-Gov-Public-Domain",
      "U.S. Environmental Protection Agency (SRS Methods 533 & 537.1; CompTox Chemicals Dashboard)",
      null),

  EPAPFASCAT(
      "epapfascat",
      "EPAPFASCAT",
      Kind.CTX_CHEMICAL_LIST,
      NeutralVocabularyFormat.RELATION_MEMBERSHIP,
      "https://comptox.epa.gov/dashboard/chemical-lists/EPAPFASCAT",
      "EPA PFAS Categories (EPAPFASCAT)",
      "EPAPFASCAT",
      "chemical/list/chemicals/search/by-listname/EPAPFASCAT",
      "US-Gov-Public-Domain",
      "U.S. Environmental Protection Agency (CompTox Chemicals Dashboard EPAPFASCAT)",
      "Ingests the 112 EPAPFASCAT category DTXSIDs themselves; per-category child chemical sets are "
          + "deferred until EPA exposes a related-substance endpoint (USEPA/ccte-api-chemical#10 and #104)."),

  PFASTRIV2(
      "pfastriv2",
      "PFASTRIV2",
      Kind.CTX_CHEMICAL_LIST,
      NeutralVocabularyFormat.RELATION_MEMBERSHIP,
      "https://comptox.epa.gov/dashboard/chemical-lists/PFASTRIV2",
      "EPA Toxics Release Inventory PFAS List (PFASTRIV2)",
      "PFASTRIV2",
      "chemical/list/chemicals/search/by-listname/PFASTRIV2",
      "US-Gov-Public-Domain",
      "U.S. Environmental Protection Agency (CompTox Chemicals Dashboard PFASTRIV2)",
      null),

  PFOAPFOSCERCLAV1(
      "pfoapfoscerclav1",
      "PFOAPFOSCERCLAV1",
      Kind.CTX_CHEMICAL_LIST,
      NeutralVocabularyFormat.RELATION_MEMBERSHIP,
      "https://comptox.epa.gov/dashboard/chemical-lists/PFOAPFOSCERCLAV1",
      "EPA CERCLA Hazardous Substances PFOA/PFOS List (PFOAPFOSCERCLAV1)",
      "PFOAPFOSCERCLAV1",
      "chemical/list/chemicals/search/by-listname/PFOAPFOSCERCLAV1",
      "US-Gov-Public-Domain",
      "U.S. Environmental Protection Agency (CompTox Chemicals Dashboard PFOAPFOSCERCLAV1)",
      null),

  PFASDEV5(
      "pfasdev5",
      "PFASDEV5",
      Kind.CTX_CHEMICAL_LIST,
      NeutralVocabularyFormat.RELATION_MEMBERSHIP,
      "https://comptox.epa.gov/dashboard/chemical-lists/PFASDEV5",
      "EPA PFAS Structures & UVCBs/Polymers Development List (PFASDEV5)",
      "PFASDEV5",
      "chemical/list/chemicals/search/by-listname/PFASDEV5",
      "US-Gov-Public-Domain",
      "U.S. Environmental Protection Agency (CompTox Chemicals Dashboard PFASDEV5)",
      null),

  CPDAT_PUC(
      "cpdat-puc",
      "CPDAT-PUC",
      Kind.CTX_CPDAT_PUC,
      NeutralVocabularyFormat.RELATION_SUBSUMPTION,
      "https://metadatacenter.org/terminology/comptox/cpdat-puc",
      "EPA CPDat Product Use Categories",
      null,
      "exposure/product-data/puc",
      "US-Gov-Public-Domain",
      "U.S. Environmental Protection Agency (CPDat Product Use Categories)",
      "4-level subsumption hierarchy (kindName -> genCat -> prodFam -> prodType)."),

  CPDAT_LPT(
      "cpdat-lpt",
      "CPDAT-LPT",
      Kind.CTX_CPDAT_LPT,
      NeutralVocabularyFormat.RELATION_SUBSUMPTION,
      "https://metadatacenter.org/terminology/comptox/cpdat-list-presence-tags",
      "EPA CPDat List Presence Tags",
      null,
      "exposure/list-presence/tags",
      "US-Gov-Public-Domain",
      "U.S. Environmental Protection Agency (CPDat List Presence Tags)",
      "2-level subsumption hierarchy (kindName -> tagName)."),

  MMDB_MEDIA(
      "mmdb-media",
      "MMDB-MEDIA",
      Kind.CTX_MMDB_MEDIA,
      NeutralVocabularyFormat.RELATION_MEMBERSHIP,
      "https://metadatacenter.org/terminology/comptox/mmdb-harmonized-media",
      "EPA MMDB Harmonized Media",
      null,
      "exposure/mmdb/medium-categories",
      "US-Gov-Public-Domain",
      "U.S. Environmental Protection Agency (MMDB Harmonized Media)",
      null),

  CPDAT_FUNC_USE(
      "cpdat-func-use",
      "CPDAT-FUNC-USE",
      Kind.CTX_FUNCTIONAL_USE,
      NeutralVocabularyFormat.RELATION_MEMBERSHIP,
      "https://metadatacenter.org/terminology/comptox/cpdat-functional-use-categories",
      "EPA CPDat Harmonized Functional Use Categories (OECD-derived)",
      null,
      "exposure/functional-use/category",
      "OECD-Attribution",
      "U.S. EPA CPDat Harmonized Functional Use Categories, derived from OECD Internationally Harmonised Functional, Product and Article Use Categories (ENV/JM/MONO(2017)14)",
      "OECD-derived controlled vocabulary; attribution is recorded in provenance."),

  TOXCAST_ASSAYS(
      "toxcast-assays",
      "TOXCAST-ASSAYS",
      Kind.CTX_TOXCAST_ASSAYS,
      NeutralVocabularyFormat.RELATION_MEMBERSHIP,
      "https://metadatacenter.org/terminology/comptox/toxcast-assays",
      "EPA ToxCast / InvitroDB Assay Annotations",
      null,
      "bioactivity/assay/",
      "US-Gov-Public-Domain",
      "U.S. Environmental Protection Agency (ToxCast / InvitroDB Assay Annotations)",
      null);

  public enum Kind {
    SRS_METHOD_LIST,
    CTX_CHEMICAL_LIST,
    CTX_CPDAT_PUC,
    CTX_CPDAT_LPT,
    CTX_MMDB_MEDIA,
    CTX_FUNCTIONAL_USE,
    CTX_TOXCAST_ASSAYS
  }

  private final String cliId;
  private final String acronym;
  private final Kind kind;
  private final String relationType;
  private final String ontologyIri;
  private final String title;
  private final @Nullable String ctxListName;
  private final @Nullable String ctxEndpoint;
  private final String license;
  private final String attribution;
  private final @Nullable String policyNote;

  ComptoxVocabulary(
      String cliId,
      String acronym,
      Kind kind,
      String relationType,
      String ontologyIri,
      String title,
      @Nullable String ctxListName,
      @Nullable String ctxEndpoint,
      String license,
      String attribution,
      @Nullable String policyNote) {
    this.cliId = cliId;
    this.acronym = acronym;
    this.kind = kind;
    this.relationType = relationType;
    this.ontologyIri = ontologyIri;
    this.title = title;
    this.ctxListName = ctxListName;
    this.ctxEndpoint = ctxEndpoint;
    this.license = license;
    this.attribution = attribution;
    this.policyNote = policyNote;
  }

  public String cliId() {
    return cliId;
  }

  public String acronym() {
    return acronym;
  }

  public Kind kind() {
    return kind;
  }

  public String relationType() {
    return relationType;
  }

  public String ontologyIri() {
    return ontologyIri;
  }

  public String title() {
    return title;
  }

  public @Nullable String ctxListName() {
    return ctxListName;
  }

  public @Nullable String ctxEndpoint() {
    return ctxEndpoint;
  }

  public String license() {
    return license;
  }

  public String attribution() {
    return attribution;
  }

  public @Nullable String policyNote() {
    return policyNote;
  }

  public static ComptoxVocabulary parse(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new IllegalArgumentException("Vocabulary identifier must not be blank");
    }
    String normalized = raw.trim().toLowerCase(Locale.ROOT);
    for (ComptoxVocabulary vocab : values()) {
      if (vocab.cliId.equals(normalized)
          || vocab.acronym.toLowerCase(Locale.ROOT).equals(normalized)
          || (vocab.ctxListName != null && vocab.ctxListName.toLowerCase(Locale.ROOT).equals(normalized))) {
        return vocab;
      }
    }
    throw new IllegalArgumentException("Unknown CompTox vocabulary '" + raw
        + "'. Run 'ComptoxAdapterCli list' to see supported vocabularies.");
  }

  public static @Nullable ComptoxVocabulary findByAcronymOrId(@Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return parse(raw);
    } catch (IllegalArgumentException ignored) {
      return null;
    }
  }
}
