package org.metadatacenter.adapters.comptox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.adapters.common.NeutralVocabularyConcept;
import org.metadatacenter.adapters.common.NeutralVocabularyDocument;
import org.metadatacenter.adapters.common.NeutralVocabularyEdge;
import org.metadatacenter.adapters.common.NeutralVocabularyFormat;
import org.metadatacenter.adapters.common.NeutralVocabularyPresentation;
import org.metadatacenter.adapters.common.NeutralVocabularyProvenance;
import org.metadatacenter.adapters.common.NeutralVocabularyValidator;
import org.metadatacenter.adapters.common.RawArchiveWriter;

import java.io.IOException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Converts archived EPA SRS and CompTox CTX API v1.2.0 payloads into standards-agnostic
 * {@code CEDAR-VOCAB-JSON} v1 {@link NeutralVocabularyDocument}s for
 * {@code cedar-terminology-server-ingest}.
 *
 * <p>Supports:
 * <ul>
 *   <li>{@code EPA-PFAS-JSON} v1 (EPA drinking-water methods 533 &amp; 537.1, {@code membership})</li>
 *   <li>{@code COMPTOX-LIST-JSON} v1 (audited EPA PFAS chemical lists {@code EPAPFASCAT},
 *       {@code PFASTRIV2}, {@code PFOAPFOSCERCLAV1}, {@code PFASDEV5}, and approved open-license
 *       lists, {@code membership})</li>
 *   <li>{@code COMPTOX-VOCAB-JSON} v1 (CPDat Product Use Categories 4-level {@code subsumption},
 *       CPDat List Presence Tags 2-level {@code subsumption}, MMDB Harmonized Media
 *       {@code membership}, OECD-derived Harmonized Functional Use Categories {@code membership},
 *       and ToxCast / InvitroDB assay annotations {@code membership})</li>
 * </ul>
 *
 * <p>Defaults to {@link BeilsteinSynonymFilter.Mode#DROP}, enforces {@link ComptoxLicensePolicy},
 * keeps DTXSID / canonical CompTox IRI as primary IRI (CASRN as notation and secondary search
 * term), and records the raw archive SHA-256 digest and attribution in {@code provenance}.
 */
public final class ComptoxToNeutralConverter {

  public static final String ADAPTER_NAME = "cedar-adapters-comptox";
  public static final String ADAPTER_VERSION = "1.1.0";
  public static final String DEFAULT_SOURCE_SYSTEM = "epa";
  public static final String DEFAULT_BACKEND = "comptox-adapter";
  public static final String ASSAY_IRI_PREFIX = "https://comptox.epa.gov/dashboard/assay-endpoints/";

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Pattern NON_SLUG = Pattern.compile("[^a-z0-9]+");

  public record Options(
      BeilsteinSynonymFilter.Mode beilsteinMode,
      String sourceSystem,
      @Nullable String acronymOverride,
      @Nullable String licenseOverride,
      @Nullable String attributionOverride,
      boolean requireCompleteMembership) {

    public Options(
        BeilsteinSynonymFilter.Mode beilsteinMode,
        String sourceSystem,
        @Nullable String acronymOverride,
        @Nullable String licenseOverride,
        boolean requireCompleteMembership) {
      this(beilsteinMode, sourceSystem, acronymOverride, licenseOverride, null, requireCompleteMembership);
    }

    public static Options defaults() {
      return new Options(
          BeilsteinSynonymFilter.DEFAULT_MODE,
          DEFAULT_SOURCE_SYSTEM,
          null,
          null,
          null,
          true);
    }
  }

  private ComptoxToNeutralConverter() {}

  public static NeutralVocabularyDocument convert(Path archiveFile, Options options) throws IOException {
    String rawSha256 = RawArchiveWriter.sha256Hex(archiveFile);
    JsonNode archive = JSON.readTree(archiveFile.toFile());
    return convertNode(archive, rawSha256, options);
  }

  public static NeutralVocabularyDocument convert(JsonNode archive, @Nullable String rawArchiveSha256, Options options)
      throws IOException {
    return convertNode(archive, rawArchiveSha256, options);
  }

  private static NeutralVocabularyDocument convertNode(
      JsonNode archive, @Nullable String rawArchiveSha256, Options options) throws IOException {
    if (archive == null || !archive.isObject()) {
      throw new IOException("CompTox archive must be a JSON object");
    }
    String format = ComptoxArchiveFetcher.text(archive, "format");
    int schemaVersion = archive.path("schemaVersion").asInt(0);
    if (schemaVersion != ComptoxArchiveFetcher.ARCHIVE_SCHEMA_VERSION) {
      throw new IOException("Unsupported CompTox archive schemaVersion=" + schemaVersion);
    }
    if (ComptoxArchiveFetcher.ARCHIVE_FORMAT.equals(format)
        || ComptoxArchiveFetcher.CTX_LIST_ARCHIVE_FORMAT.equals(format)) {
      return convertChemicalList(archive, format, rawArchiveSha256, options);
    }
    if (ComptoxArchiveFetcher.CTX_VOCAB_ARCHIVE_FORMAT.equals(format)) {
      return convertCtxVocabulary(archive, format, rawArchiveSha256, options);
    }
    throw new IOException("Unrecognized CompTox archive format '" + format + "' schemaVersion=" + schemaVersion);
  }

  // ---- Chemical lists (EPA-PFAS-JSON and COMPTOX-LIST-JSON) ------------------------------------

  private static NeutralVocabularyDocument convertChemicalList(
      JsonNode archive, String format, @Nullable String rawArchiveSha256, Options options) throws IOException {
    String collectionIri = ComptoxArchiveFetcher.text(archive, "collectionIri");
    if (!NeutralVocabularyFormat.isValidIri(collectionIri)) {
      throw new IOException("CompTox archive missing valid collectionIri");
    }

    String listName = !ComptoxArchiveFetcher.text(archive, "listName").isEmpty()
        ? ComptoxArchiveFetcher.text(archive, "listName")
        : (!ComptoxArchiveFetcher.text(archive, "acronym").isEmpty()
            ? ComptoxArchiveFetcher.text(archive, "acronym")
            : ComptoxArchiveFetcher.DEFAULT_ACRONYM);
    String ctxType = ComptoxArchiveFetcher.text(archive, "ctxType");

    // Enforce audited source + denylist guardrails (rejects DRUGBANK, WIKIANTISEPTICS, etc. even if ctxType=federal).
    ComptoxLicensePolicy.AuditedSource audited = ComptoxLicensePolicy.requireAuditedSource(
        listName, ctxType.isEmpty() ? null : ctxType);

    String licenseCandidate = firstNonBlank(
        options.licenseOverride(),
        archive.has("license") ? ComptoxArchiveFetcher.text(archive, "license") : null,
        audited.license());
    String attribution = firstNonBlank(
        options.attributionOverride(),
        ComptoxArchiveFetcher.text(archive, "attribution"),
        audited.attribution());
    String license = ComptoxLicensePolicy.requireAllowedWithAttribution(licenseCandidate, attribution);

    String acronym = firstNonBlank(
        options.acronymOverride(),
        ComptoxArchiveFetcher.text(archive, "acronym"),
        audited.key());
    String title = firstNonBlank(
        ComptoxArchiveFetcher.text(archive, "title"),
        "EPA PFAS drinking-water methods");
    String retrievedAt = ComptoxArchiveFetcher.text(archive, "retrievedAt");
    String sourceUrl = ComptoxArchiveFetcher.text(archive, "sourceUrl");
    String upstreamUpdatedAt = ComptoxArchiveFetcher.text(archive, "upstreamUpdatedAt");
    String policyNote = ComptoxArchiveFetcher.text(archive, "policyNote");
    boolean isEpaPfasCat = "EPAPFASCAT".equalsIgnoreCase(listName);

    ComptoxArchiveFetcher.requireArray(archive.path("chemicals"), "CompTox archive chemicals");
    ComptoxArchiveFetcher.requireArray(archive.path("sets"), "CompTox archive sets");

    BeilsteinSynonymFilter synonymFilter = new BeilsteinSynonymFilter(options.beilsteinMode());
    Set<String> chemicalIds = new HashSet<>();
    Map<String, NeutralVocabularyConcept> conceptByIri = new LinkedHashMap<>();

    // Also inspect raw responses if present to identify beilstein-only synonyms on legacy archives.
    Map<String, Set<String>> beilsteinFromResponses = extractBeilsteinFromResponses(archive.get("responses"));

    for (JsonNode chemical : archive.path("chemicals")) {
      String id = ComptoxArchiveFetcher.dtxsid(chemical);
      String cas = ComptoxArchiveFetcher.text(chemical, "casrn");
      String label = ComptoxArchiveFetcher.text(chemical, "label");
      if (!chemicalIds.add(id) || label.isEmpty()) {
        throw new IOException("Duplicate or unnamed CompTox chemical: " + id);
      }
      String iri = ComptoxArchiveFetcher.CHEMICAL_IRI_PREFIX + id;
      ComptoxArchiveFetcher.requireArray(chemical.path("names"), "CompTox chemical names");

      Set<String> explicitBeilstein = new LinkedHashSet<>();
      JsonNode bNode = chemical.get("beilsteinNames");
      if (bNode != null && bNode.isArray()) {
        for (JsonNode n : bNode) {
          if (n.isTextual() && !n.asText().isBlank()) {
            explicitBeilstein.add(n.asText().trim());
          }
        }
      } else {
        explicitBeilstein.addAll(beilsteinFromResponses.getOrDefault(id, Set.of()));
      }

      List<String> openNames = new ArrayList<>();
      for (JsonNode name : chemical.path("names")) {
        if (!name.isTextual() || name.asText().isBlank()) {
          throw new IOException("Invalid CompTox chemical name for " + id);
        }
        String trimmed = name.asText().trim();
        if (!explicitBeilstein.contains(trimmed)) {
          openNames.add(trimmed);
        }
      }
      // Guarantee CASRN is searchable as a secondary synonym when present and real (not NOCAS_*).
      if (!cas.isEmpty() && !cas.toUpperCase(Locale.ROOT).startsWith("NOCAS_") && !openNames.contains(cas)) {
        openNames.add(cas);
      }
      Set<String> selectedNames = synonymFilter.select(openNames, explicitBeilstein);

      NeutralVocabularyConcept.Builder cb = NeutralVocabularyConcept.builder(iri, label);
      cb.addNotation(id, NeutralVocabularyFormat.DEFAULT_NOTATION_PROPERTY);
      if (!cas.isEmpty()) {
        cb.addNotation(cas, NeutralVocabularyFormat.DEFAULT_NOTATION_PROPERTY);
      }
      for (String synonym : selectedNames) {
        cb.addSynonym(synonym, "", NeutralVocabularyFormat.DEFAULT_SYNONYM_PROPERTY);
      }
      if (isEpaPfasCat) {
        StringBuilder def = new StringBuilder("EPA PFAS structural category record (EPAPFASCAT)");
        boolean hasMarkush = chemical.has("isMarkush") && !chemical.get("isMarkush").isNull();
        boolean hasRelated = chemical.has("relatedSubstanceCount") && chemical.get("relatedSubstanceCount").isNumber();
        if (hasMarkush || hasRelated) {
          def.append(" [");
          if (hasMarkush) {
            def.append("isMarkush=").append(chemical.get("isMarkush").asBoolean());
            if (hasRelated) {
              def.append(", ");
            }
          }
          if (hasRelated) {
            def.append("relatedSubstanceCount=").append(chemical.get("relatedSubstanceCount").asInt());
          }
          def.append("]");
        }
        def.append(". Per-category child chemicals are deferred pending USEPA/ccte-api-chemical#10 and #104.");
        cb.addDefinition(def.toString(), "en", NeutralVocabularyFormat.DEFAULT_DEFINITION_PROPERTY);
      }
      conceptByIri.put(iri, cb.build());
    }

    if (chemicalIds.isEmpty()) {
      throw new IOException("CompTox archive contains no chemicals");
    }

    Set<String> setIris = new LinkedHashSet<>();
    Set<String> referencedChemicals = new HashSet<>();
    List<NeutralVocabularyEdge> edges = new ArrayList<>();
    Map<String, NeutralVocabularyPresentation.LinkPattern> resourceLinks = new LinkedHashMap<>();

    for (JsonNode set : archive.path("sets")) {
      String iri = ComptoxArchiveFetcher.text(set, "iri");
      String label = ComptoxArchiveFetcher.text(set, "label");
      if (!NeutralVocabularyFormat.isValidIri(iri) || !setIris.add(iri) || label.isEmpty()) {
        throw new IOException("Invalid or duplicate CompTox set: " + iri);
      }
      NeutralVocabularyConcept.Builder setConcept = NeutralVocabularyConcept.builder(iri, label);
      String desc = ComptoxArchiveFetcher.text(set, "description");
      if (!desc.isEmpty()) {
        setConcept.addDefinition(desc, "en", NeutralVocabularyFormat.DEFAULT_DEFINITION_PROPERTY);
      }
      conceptByIri.put(iri, setConcept.build());

      if (set.has("landingPage")) {
        String lp = set.get("landingPage").isTextual() ? set.get("landingPage").asText().trim() : null;
        resourceLinks.put(iri, new NeutralVocabularyPresentation.LinkPattern(lp, null));
      } else if (iri.startsWith(ComptoxArchiveFetcher.SRS_LIST_PAGE_PREFIX)
          || iri.startsWith(ComptoxArchiveFetcher.CHEMICAL_LIST_PAGE_PREFIX)) {
        resourceLinks.put(iri, new NeutralVocabularyPresentation.LinkPattern(iri, null));
      } else {
        resourceLinks.put(iri, new NeutralVocabularyPresentation.LinkPattern(null, null));
      }

      ComptoxArchiveFetcher.requireArray(set.path("members"), "CompTox set members");
      Set<String> members = new HashSet<>();
      for (JsonNode member : set.path("members")) {
        String id = member.asText();
        if (!chemicalIds.contains(id) || !members.add(id)) {
          throw new IOException("Unknown or duplicate CompTox set member '" + id + "' in " + iri);
        }
        edges.add(new NeutralVocabularyEdge(
            ComptoxArchiveFetcher.CHEMICAL_IRI_PREFIX + id,
            iri,
            NeutralVocabularyFormat.RELATION_MEMBERSHIP,
            NeutralVocabularyFormat.DEFAULT_MEMBERSHIP_PREDICATE));
        referencedChemicals.add(id);
      }
      if (members.isEmpty()) {
        throw new IOException("Empty CompTox set: " + iri);
      }
    }

    if (setIris.isEmpty()) {
      throw new IOException("CompTox archive contains no sets");
    }
    if (options.requireCompleteMembership() && !referencedChemicals.equals(chemicalIds)) {
      throw new IOException("Incomplete CompTox collection: some chemicals belong to no set");
    }

    NeutralVocabularyPresentation presentation = new NeutralVocabularyPresentation(
        options.sourceSystem(),
        "EPA",
        Map.of("class", new NeutralVocabularyPresentation.LinkPattern("{termIriRaw}", null)),
        resourceLinks);

    NeutralVocabularyProvenance.Builder provBuilder = NeutralVocabularyProvenance.builder()
        .adapter(ADAPTER_NAME)
        .adapterVersion(ADAPTER_VERSION)
        .upstreamFormat(format)
        .putMetadata("beilsteinPolicy", options.beilsteinMode().name().toLowerCase(Locale.ROOT))
        .putMetadata("licensePolicyBasis", audited.policyBasis());
    if (!attribution.isEmpty()) {
      provBuilder.putMetadata("attribution", attribution);
    }
    if (!sourceUrl.isEmpty()) {
      provBuilder.sourceUrl(sourceUrl);
    }
    if (!upstreamUpdatedAt.isEmpty()) {
      provBuilder.putMetadata("upstreamUpdatedAt", upstreamUpdatedAt);
    }
    if (!policyNote.isEmpty()) {
      provBuilder.putMetadata("policyNote", policyNote);
    }
    if (isEpaPfasCat) {
      provBuilder.putMetadata("childChemicalStatus",
          "deferred pending USEPA/ccte-api-chemical#10 and #104 (category DTXSID records only)");
    }
    if (!retrievedAt.isEmpty()) {
      provBuilder.retrievedAt(retrievedAt);
    }
    if (rawArchiveSha256 != null && !rawArchiveSha256.isBlank()) {
      provBuilder.rawArchiveSha256(rawArchiveSha256);
    }

    NeutralVocabularyDocument doc = NeutralVocabularyDocument.builder(
            acronym, collectionIri, title, NeutralVocabularyFormat.RELATION_MEMBERSHIP)
        .sourceSystem(options.sourceSystem())
        .backend(DEFAULT_BACKEND)
        .hashAllNames(true)
        .viewingRestriction(NeutralVocabularyFormat.DEFAULT_VIEWING_RESTRICTION)
        .license(license)
        .presentation(presentation)
        .provenance(provBuilder.build())
        .addConcepts(new ArrayList<>(conceptByIri.values()))
        .addEdges(edges)
        .addRoots(new ArrayList<>(setIris))
        .build();

    NeutralVocabularyValidator.validate(doc);
    return doc;
  }

  // ---- Exposure & Bioactivity vocabularies (COMPTOX-VOCAB-JSON) --------------------------------

  private static NeutralVocabularyDocument convertCtxVocabulary(
      JsonNode archive, String format, @Nullable String rawArchiveSha256, Options options) throws IOException {
    String vocabId = firstNonBlank(
        ComptoxArchiveFetcher.text(archive, "vocabulary"),
        ComptoxArchiveFetcher.text(archive, "acronym"));
    ComptoxVocabulary vocabulary = ComptoxVocabulary.parse(vocabId);
    ComptoxLicensePolicy.AuditedSource audited = ComptoxLicensePolicy.requireAuditedSource(vocabulary.acronym(), null);

    String collectionIri = firstNonBlank(
        ComptoxArchiveFetcher.text(archive, "collectionIri"),
        vocabulary.ontologyIri());
    if (!NeutralVocabularyFormat.isValidIri(collectionIri)) {
      throw new IOException("CompTox vocabulary archive missing valid collectionIri");
    }
    String licenseCandidate = firstNonBlank(
        options.licenseOverride(),
        archive.has("license") ? ComptoxArchiveFetcher.text(archive, "license") : null,
        audited.license());
    String attribution = firstNonBlank(
        options.attributionOverride(),
        ComptoxArchiveFetcher.text(archive, "attribution"),
        audited.attribution());
    String license = ComptoxLicensePolicy.requireAllowedWithAttribution(licenseCandidate, attribution);

    String acronym = firstNonBlank(options.acronymOverride(), ComptoxArchiveFetcher.text(archive, "acronym"),
        vocabulary.acronym());
    String title = firstNonBlank(ComptoxArchiveFetcher.text(archive, "title"), vocabulary.title());
    String retrievedAt = ComptoxArchiveFetcher.text(archive, "retrievedAt");
    String sourceUrl = ComptoxArchiveFetcher.text(archive, "sourceUrl");
    String policyNote = firstNonBlank(ComptoxArchiveFetcher.text(archive, "policyNote"), vocabulary.policyNote());

    JsonNode records = archive.path("records");
    ComptoxArchiveFetcher.requireArray(records, "CompTox vocabulary records");
    if (records.isEmpty()) {
      throw new IOException("CompTox vocabulary archive '" + acronym + "' contains no records");
    }

    GraphResult graph = switch (vocabulary.kind()) {
      case CTX_CPDAT_PUC -> buildCpdatPucGraph(collectionIri, records);
      case CTX_CPDAT_LPT -> buildCpdatLptGraph(collectionIri, records);
      case CTX_MMDB_MEDIA -> buildMmdbMediaGraph(collectionIri, title, records);
      case CTX_FUNCTIONAL_USE -> buildFunctionalUseGraph(collectionIri, title, records);
      case CTX_TOXCAST_ASSAYS -> buildToxCastAssaysGraph(collectionIri, title, records);
      default -> throw new IOException("Unsupported vocabulary kind in COMPTOX-VOCAB-JSON: " + vocabulary.kind());
    };

    NeutralVocabularyPresentation presentation = new NeutralVocabularyPresentation(
        options.sourceSystem(),
        "EPA",
        vocabulary.kind() == ComptoxVocabulary.Kind.CTX_TOXCAST_ASSAYS
            ? Map.of("class", new NeutralVocabularyPresentation.LinkPattern("{termIriRaw}", null))
            : Map.of(),
        Map.of());

    NeutralVocabularyProvenance.Builder provBuilder = NeutralVocabularyProvenance.builder()
        .adapter(ADAPTER_NAME)
        .adapterVersion(ADAPTER_VERSION)
        .upstreamFormat(format)
        .putMetadata("vocabulary", vocabulary.cliId())
        .putMetadata("beilsteinPolicy", options.beilsteinMode().name().toLowerCase(Locale.ROOT))
        .putMetadata("licensePolicyBasis", audited.policyBasis())
        .putMetadata("attribution", attribution);
    if (!sourceUrl.isEmpty()) {
      provBuilder.sourceUrl(sourceUrl);
    }
    if (!policyNote.isEmpty()) {
      provBuilder.putMetadata("policyNote", policyNote);
    }
    if (!retrievedAt.isEmpty()) {
      provBuilder.retrievedAt(retrievedAt);
    }
    if (rawArchiveSha256 != null && !rawArchiveSha256.isBlank()) {
      provBuilder.rawArchiveSha256(rawArchiveSha256);
    }

    NeutralVocabularyDocument doc = NeutralVocabularyDocument.builder(
            acronym, collectionIri, title, vocabulary.relationType())
        .sourceSystem(options.sourceSystem())
        .backend(DEFAULT_BACKEND)
        .hashAllNames(true)
        .viewingRestriction(NeutralVocabularyFormat.DEFAULT_VIEWING_RESTRICTION)
        .license(license)
        .presentation(presentation)
        .provenance(provBuilder.build())
        .addConcepts(graph.concepts())
        .addEdges(graph.edges())
        .addRoots(graph.roots())
        .build();

    NeutralVocabularyValidator.validate(doc);
    return doc;
  }

  private record GraphResult(
      List<NeutralVocabularyConcept> concepts,
      List<NeutralVocabularyEdge> edges,
      List<String> roots) {}

  /** Mutable builder holder for deduplicating hierarchical concepts while accumulating metadata. */
  private static final class MutableConcept {
    final String iri;
    final String prefLabel;
    final Set<String> synonyms = new LinkedHashSet<>();
    final Set<String> definitions = new LinkedHashSet<>();
    final Set<String> notations = new LinkedHashSet<>();

    MutableConcept(String iri, String prefLabel) {
      this.iri = iri;
      this.prefLabel = prefLabel;
    }

    NeutralVocabularyConcept build() {
      NeutralVocabularyConcept.Builder b = NeutralVocabularyConcept.builder(iri, prefLabel);
      for (String notation : notations) {
        b.addNotation(notation, NeutralVocabularyFormat.DEFAULT_NOTATION_PROPERTY);
      }
      for (String syn : synonyms) {
        b.addSynonym(syn, "en", NeutralVocabularyFormat.DEFAULT_SYNONYM_PROPERTY);
      }
      for (String def : definitions) {
        b.addDefinition(def, "en", NeutralVocabularyFormat.DEFAULT_DEFINITION_PROPERTY);
      }
      return b.build();
    }
  }

  /**
   * CPDat Product Use Categories: 4-level {@code subsumption} hierarchy
   * ({@code kindName} -> {@code genCat} -> {@code prodFam} -> {@code prodType}).
   */
  private static GraphResult buildCpdatPucGraph(String baseIri, JsonNode records) throws IOException {
    Map<String, MutableConcept> concepts = new LinkedHashMap<>();
    Set<String> edgeKeys = new LinkedHashSet<>();
    List<NeutralVocabularyEdge> edges = new ArrayList<>();
    Set<String> roots = new LinkedHashSet<>();

    for (JsonNode row : records) {
      String kindName = firstNonBlank(ComptoxArchiveFetcher.text(row, "kindName"),
          ComptoxArchiveFetcher.text(row, "kind"));
      String genCat = ComptoxArchiveFetcher.text(row, "genCat");
      String prodFam = ComptoxArchiveFetcher.text(row, "prodFam");
      String prodType = ComptoxArchiveFetcher.text(row, "prodType");
      String definition = firstNonBlank(ComptoxArchiveFetcher.text(row, "definition"),
          ComptoxArchiveFetcher.text(row, "description"));
      String id = scalarText(row.get("id"));

      if (kindName.isEmpty() || genCat.isEmpty()) {
        throw new IOException("CPDat PUC record must have non-blank kindName and genCat");
      }

      String kindSlug = slug(kindName);
      String kindIri = baseIri + "/kind/" + kindSlug;
      concepts.computeIfAbsent(kindIri, k -> new MutableConcept(k, kindName));
      roots.add(kindIri);

      String genSlug = slug(genCat);
      String genIri = baseIri + "/gencat/" + kindSlug + "/" + genSlug;
      concepts.computeIfAbsent(genIri, k -> new MutableConcept(k, genCat));
      addUniqueEdge(edges, edgeKeys, genIri, kindIri, NeutralVocabularyFormat.RELATION_SUBSUMPTION);

      String deepestIri = genIri;
      if (!prodFam.isEmpty()) {
        String famSlug = slug(prodFam);
        String famIri = baseIri + "/prodfam/" + kindSlug + "/" + genSlug + "/" + famSlug;
        concepts.computeIfAbsent(famIri, k -> new MutableConcept(k, prodFam));
        addUniqueEdge(edges, edgeKeys, famIri, genIri, NeutralVocabularyFormat.RELATION_SUBSUMPTION);
        deepestIri = famIri;

        if (!prodType.isEmpty()) {
          String typeSlug = slug(prodType);
          String typeIri = baseIri + "/prodtype/" + kindSlug + "/" + genSlug + "/" + famSlug + "/" + typeSlug;
          concepts.computeIfAbsent(typeIri, k -> new MutableConcept(k, prodType));
          addUniqueEdge(edges, edgeKeys, typeIri, famIri, NeutralVocabularyFormat.RELATION_SUBSUMPTION);
          deepestIri = typeIri;
        }
      } else if (!prodType.isEmpty()) {
        String typeSlug = slug(prodType);
        String typeIri = baseIri + "/prodtype/" + kindSlug + "/" + genSlug + "/" + typeSlug;
        concepts.computeIfAbsent(typeIri, k -> new MutableConcept(k, prodType));
        addUniqueEdge(edges, edgeKeys, typeIri, genIri, NeutralVocabularyFormat.RELATION_SUBSUMPTION);
        deepestIri = typeIri;
      }

      MutableConcept leaf = concepts.get(deepestIri);
      if (leaf != null) {
        if (!id.isEmpty()) {
          leaf.notations.add("PUC:" + id);
        }
        if (!definition.isEmpty()) {
          leaf.definitions.add(definition);
        }
      }
    }

    return new GraphResult(
        concepts.values().stream().map(MutableConcept::build).toList(),
        edges,
        new ArrayList<>(roots));
  }

  /**
   * CPDat List Presence Tags: 2-level {@code subsumption} hierarchy
   * ({@code kindName} -> {@code tagName}).
   */
  private static GraphResult buildCpdatLptGraph(String baseIri, JsonNode records) throws IOException {
    Map<String, MutableConcept> concepts = new LinkedHashMap<>();
    Set<String> edgeKeys = new LinkedHashSet<>();
    List<NeutralVocabularyEdge> edges = new ArrayList<>();
    Set<String> roots = new LinkedHashSet<>();

    for (JsonNode row : records) {
      String kindName = firstNonBlank(ComptoxArchiveFetcher.text(row, "kindName"),
          ComptoxArchiveFetcher.text(row, "kind"), "General");
      String tagName = firstNonBlank(ComptoxArchiveFetcher.text(row, "tagName"),
          ComptoxArchiveFetcher.text(row, "name"));
      String definition = firstNonBlank(ComptoxArchiveFetcher.text(row, "tagDefinition"),
          ComptoxArchiveFetcher.text(row, "definition"),
          ComptoxArchiveFetcher.text(row, "description"));
      String id = scalarText(row.get("id"));

      if (tagName.isEmpty()) {
        throw new IOException("CPDat List Presence Tag record missing tagName");
      }

      String kindSlug = slug(kindName);
      String kindIri = baseIri + "/kind/" + kindSlug;
      concepts.computeIfAbsent(kindIri, k -> new MutableConcept(k, kindName));
      roots.add(kindIri);

      String tagIri = baseIri + "/tag/" + (!id.isEmpty() ? slug(id) : (kindSlug + "/" + slug(tagName)));
      MutableConcept tagConcept = concepts.computeIfAbsent(tagIri, k -> new MutableConcept(k, tagName));
      if (!id.isEmpty()) {
        tagConcept.notations.add("LPT:" + id);
      }
      if (!definition.isEmpty()) {
        tagConcept.definitions.add(definition);
      }
      addUniqueEdge(edges, edgeKeys, tagIri, kindIri, NeutralVocabularyFormat.RELATION_SUBSUMPTION);
    }

    return new GraphResult(
        concepts.values().stream().map(MutableConcept::build).toList(),
        edges,
        new ArrayList<>(roots));
  }

  /** MMDB Harmonized Media: {@code membership} vocabulary under a single collection root. */
  private static GraphResult buildMmdbMediaGraph(String baseIri, String title, JsonNode records) throws IOException {
    Map<String, MutableConcept> concepts = new LinkedHashMap<>();
    Set<String> edgeKeys = new LinkedHashSet<>();
    List<NeutralVocabularyEdge> edges = new ArrayList<>();

    concepts.put(baseIri, new MutableConcept(baseIri, title));

    for (JsonNode row : records) {
      String medium = firstNonBlank(
          ComptoxArchiveFetcher.text(row, "harmonizedMedium"),
          ComptoxArchiveFetcher.text(row, "medium"),
          ComptoxArchiveFetcher.text(row, "name"));
      String desc = firstNonBlank(
          ComptoxArchiveFetcher.text(row, "harmonizedMediumDesc"),
          ComptoxArchiveFetcher.text(row, "definition"),
          ComptoxArchiveFetcher.text(row, "description"));
      String id = scalarText(row.get("id"));

      if (medium.isEmpty()) {
        throw new IOException("MMDB Harmonized Media record missing harmonizedMedium");
      }

      String iri = baseIri + "/" + slug(medium);
      MutableConcept c = concepts.computeIfAbsent(iri, k -> new MutableConcept(k, medium));
      if (!id.isEmpty()) {
        c.notations.add("MMDB:" + id);
      }
      c.notations.add(medium);
      if (!desc.isEmpty()) {
        c.definitions.add(desc);
      }
      addUniqueEdge(edges, edgeKeys, iri, baseIri, NeutralVocabularyFormat.RELATION_MEMBERSHIP);
    }

    return new GraphResult(
        concepts.values().stream().map(MutableConcept::build).toList(),
        edges,
        List.of(baseIri));
  }

  /** OECD-derived CPDat Harmonized Functional Use Categories: {@code membership} vocabulary. */
  private static GraphResult buildFunctionalUseGraph(String baseIri, String title, JsonNode records)
      throws IOException {
    Map<String, MutableConcept> concepts = new LinkedHashMap<>();
    Set<String> edgeKeys = new LinkedHashSet<>();
    List<NeutralVocabularyEdge> edges = new ArrayList<>();

    concepts.put(baseIri, new MutableConcept(baseIri, title));

    for (JsonNode row : records) {
      String name = firstNonBlank(
          ComptoxArchiveFetcher.text(row, "title"),
          ComptoxArchiveFetcher.text(row, "category"),
          ComptoxArchiveFetcher.text(row, "harmonizedFunctionalUse"),
          ComptoxArchiveFetcher.text(row, "name"));
      String desc = firstNonBlank(
          ComptoxArchiveFetcher.text(row, "description"),
          ComptoxArchiveFetcher.text(row, "definition"));
      String id = scalarText(row.get("id"));

      if (name.isEmpty()) {
        throw new IOException("Functional Use Category record missing title/category");
      }

      String iri = baseIri + "/" + slug(name);
      MutableConcept c = concepts.computeIfAbsent(iri, k -> new MutableConcept(k, name));
      if (!id.isEmpty()) {
        c.notations.add("FUNC:" + id);
      }
      c.notations.add(name);
      if (!desc.isEmpty()) {
        c.definitions.add(desc);
      }
      addUniqueEdge(edges, edgeKeys, iri, baseIri, NeutralVocabularyFormat.RELATION_MEMBERSHIP);
    }

    return new GraphResult(
        concepts.values().stream().map(MutableConcept::build).toList(),
        edges,
        List.of(baseIri));
  }

  /** ToxCast / InvitroDB assay annotations: {@code membership} vocabulary keyed by canonical AEID IRI. */
  private static GraphResult buildToxCastAssaysGraph(String baseIri, String title, JsonNode records)
      throws IOException {
    Map<String, MutableConcept> concepts = new LinkedHashMap<>();
    Set<String> edgeKeys = new LinkedHashSet<>();
    List<NeutralVocabularyEdge> edges = new ArrayList<>();

    concepts.put(baseIri, new MutableConcept(baseIri, title));

    for (JsonNode row : records) {
      String aeid = scalarText(row.get("aeid"));
      String endpointName = firstNonBlank(
          ComptoxArchiveFetcher.text(row, "assayComponentEndpointName"),
          ComptoxArchiveFetcher.text(row, "assayName"),
          ComptoxArchiveFetcher.text(row, "name"));
      if (aeid.isEmpty() || endpointName.isEmpty()) {
        throw new IOException("ToxCast assay record must have non-blank aeid and assayComponentEndpointName");
      }

      String iri = ASSAY_IRI_PREFIX + slug(aeid);
      MutableConcept c = concepts.computeIfAbsent(iri, k -> new MutableConcept(k, endpointName));
      c.notations.add("AEID:" + aeid);
      c.notations.add(aeid);

      String componentName = ComptoxArchiveFetcher.text(row, "assayComponentName");
      if (!componentName.isEmpty() && !componentName.equals(endpointName)) {
        c.synonyms.add(componentName);
      }
      String geneSymbol = ComptoxArchiveFetcher.text(row, "intendedTargetGeneSymbol");
      if (!geneSymbol.isEmpty()) {
        c.synonyms.add(geneSymbol);
      }

      StringBuilder def = new StringBuilder();
      String endpointDesc = firstNonBlank(
          ComptoxArchiveFetcher.text(row, "assayComponentEndpointDesc"),
          ComptoxArchiveFetcher.text(row, "description"));
      if (!endpointDesc.isEmpty()) {
        def.append(endpointDesc);
      }
      List<String> facets = new ArrayList<>();
      addFacet(facets, "source", ComptoxArchiveFetcher.text(row, "assaySourceName"));
      addFacet(facets, "targetFamily", ComptoxArchiveFetcher.text(row, "intendedTargetFamily"));
      addFacet(facets, "function", ComptoxArchiveFetcher.text(row, "assayFunctionType"));
      addFacet(facets, "organism", ComptoxArchiveFetcher.text(row, "organism"));
      addFacet(facets, "tissue", ComptoxArchiveFetcher.text(row, "tissue"));
      if (!facets.isEmpty()) {
        if (!def.isEmpty()) {
          def.append(" ");
        }
        def.append("[").append(String.join("; ", facets)).append("]");
      }
      if (!def.isEmpty()) {
        c.definitions.add(def.toString());
      }

      addUniqueEdge(edges, edgeKeys, iri, baseIri, NeutralVocabularyFormat.RELATION_MEMBERSHIP);
    }

    return new GraphResult(
        concepts.values().stream().map(MutableConcept::build).toList(),
        edges,
        List.of(baseIri));
  }

  private static void addFacet(List<String> facets, String key, String value) {
    if (!value.isEmpty()) {
      facets.add(key + "=" + value);
    }
  }

  private static void addUniqueEdge(
      List<NeutralVocabularyEdge> edges, Set<String> seen, String child, String parent, String relationType) {
    if (!child.equals(parent) && seen.add(child + "\u0000" + parent)) {
      edges.add(new NeutralVocabularyEdge(
          child, parent, relationType, NeutralVocabularyFormat.defaultPredicateFor(relationType)));
    }
  }

  private static String slug(String value) {
    String normalized = Normalizer.normalize(value.trim(), Normalizer.Form.NFKD)
        .replaceAll("\\p{M}+", "")
        .toLowerCase(Locale.ROOT);
    String collapsed = NON_SLUG.matcher(normalized).replaceAll("-").replaceAll("^-+|-+$", "");
    return collapsed.isEmpty() ? "item" : collapsed;
  }

  private static String scalarText(@Nullable JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode()) {
      return "";
    }
    if (node.isTextual()) {
      return node.asText().trim();
    }
    if (node.isNumber()) {
      return node.asText().trim();
    }
    return "";
  }

  private static String firstNonBlank(@Nullable String... candidates) {
    for (String candidate : candidates) {
      if (candidate != null && !candidate.isBlank()) {
        return candidate.trim();
      }
    }
    return "";
  }

  private static Map<String, Set<String>> extractBeilsteinFromResponses(@Nullable JsonNode responses) {
    Map<String, Set<String>> byId = new LinkedHashMap<>();
    if (responses == null || !responses.isArray()) {
      return byId;
    }
    for (JsonNode response : responses) {
      String url = ComptoxArchiveFetcher.text(response, "url");
      if (!url.contains("chemical/synonym/")) {
        continue;
      }
      String body = ComptoxArchiveFetcher.text(response, "body");
      if (body.isEmpty()) {
        continue;
      }
      try {
        JsonNode parsed = JSON.readTree(body);
        if (!parsed.isArray()) {
          continue;
        }
        for (JsonNode item : parsed) {
          String id = ComptoxArchiveFetcher.text(item, "dtxsid");
          if (id.isEmpty()) {
            continue;
          }
          Set<String> open = new HashSet<>();
          for (String group : List.of("valid", "good")) {
            for (JsonNode n : item.path(group)) {
              if (n.isTextual() && !n.asText().isBlank()) {
                open.add(n.asText().trim());
              }
            }
          }
          for (JsonNode n : item.path("beilstein")) {
            if (n.isTextual() && !n.asText().isBlank()) {
              String trimmed = n.asText().trim();
              if (!open.contains(trimmed)) {
                byId.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).add(trimmed);
              }
            }
          }
        }
      } catch (IOException ignored) {
        // Ignore non-JSON response entries
      }
    }
    return byId;
  }
}
