package org.metadatacenter.adapters.fhir.codesystem;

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
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Converts a FHIR R4/R5 {@code CodeSystem} JSON resource into a standards-agnostic
 * {@code CEDAR-VOCAB-JSON} v1 {@link NeutralVocabularyDocument} for offline ingestion into
 * {@code cedar-terminology-server-ingest}.
 *
 * <p>Only {@code content == "complete"} CodeSystems are converted by default (with
 * {@code content == "example"} opt-in). Inline {@code url|version} canonical URLs are split cleanly
 * via {@link FhirCanonical}, and deterministic URL-scoped slugs prevent intra-HL7 short-ID
 * collisions.
 */
public final class FhirCodeSystemToNeutralConverter {

  public static final String ADAPTER_NAME = "cedar-adapters-fhir";
  public static final String ADAPTER_VERSION = "1.0.0";
  public static final String DEFAULT_SOURCE_SYSTEM = "fhir";
  public static final String DEFAULT_BACKEND = "fhir-adapter";

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Pattern NON_SLUG = Pattern.compile("[^A-Za-z0-9._-]+");
  private static final Pattern MULTI_DASH = Pattern.compile("-+");

  public record Options(
      boolean includeExamples,
      @Nullable String sourceSystemOverride,
      @Nullable String acronymOverride,
      @Nullable String authorityLabelOverride,
      @Nullable String packageName,
      @Nullable String packageVersion) {

    public static Options defaults() {
      return new Options(false, null, null, null, null, null);
    }
  }

  public record ConversionResult(
      NeutralVocabularyDocument document,
      String slug,
      String canonicalUrl,
      String contentMode,
      int conflictingDisplays) {}

  private FhirCodeSystemToNeutralConverter() {}

  /** Fast pre-check so package conversion skips ineligible resources cleanly. */
  public static boolean mayConvert(@Nullable JsonNode root, boolean includeExamples) {
    if (root == null || !root.isObject()) return false;
    if (!"CodeSystem".equals(text(root, "resourceType"))) return false;
    String content = text(root, "content");
    if (content == null) return false;
    if (!"complete".equals(content) && !(includeExamples && "example".equals(content))) return false;
    String rawUrl = text(root, "url");
    if (rawUrl == null || rawUrl.isBlank()) return false;
    JsonNode concepts = root.get("concept");
    if ((concepts == null || (concepts.isArray() && concepts.isEmpty())) && root.path("count").asInt() == 0) {
      return false;
    }
    return true;
  }

  public static Optional<ConversionResult> convert(Path codeSystemFile, Options options) throws IOException {
    byte[] bytes = Files.readAllBytes(codeSystemFile);
    return convert(bytes, options);
  }

  public static Optional<ConversionResult> convert(byte[] jsonBytes, Options options) throws IOException {
    String rawSha256 = RawArchiveWriter.sha256Hex(jsonBytes);
    JsonNode root = JSON.readTree(jsonBytes);
    return convert(root, rawSha256, options);
  }

  public static Optional<ConversionResult> convert(
      JsonNode root, @Nullable String rawArchiveSha256, Options options) throws IOException {
    if (!mayConvert(root, options.includeExamples())) {
      return Optional.empty();
    }
    String content = text(root, "content");
    String rawUrl = text(root, "url");
    if (content == null || rawUrl == null) {
      return Optional.empty();
    }

    FhirCanonical.Parsed parsedUrl = FhirCanonical.splitUrl(rawUrl);
    String canonicalUrl = parsedUrl.system();
    String declaredVersion = parsedUrl.version() != null ? parsedUrl.version() : text(root, "version");
    String releasedAt = normalizeReleaseDate(text(root, "date"));

    Optional<FhirCodeSystemRegistry.Entry> curated = FhirCodeSystemRegistry.defaultRegistry()
        .lookupBySystemUri(canonicalUrl);

    String derivedSlug = deriveSlug(canonicalUrl);
    String acronym = options.acronymOverride() != null && !options.acronymOverride().isBlank()
        ? options.acronymOverride().trim()
        : curated.map(FhirCodeSystemRegistry.Entry::sourceAcronym).orElse(derivedSlug);

    String sourceSystem = options.sourceSystemOverride() != null && !options.sourceSystemOverride().isBlank()
        ? options.sourceSystemOverride().trim().toLowerCase(Locale.ROOT)
        : curated.map(FhirCodeSystemRegistry.Entry::sourceSystem).orElse(DEFAULT_SOURCE_SYSTEM);

    String authorityLabel = options.authorityLabelOverride() != null && !options.authorityLabelOverride().isBlank()
        ? options.authorityLabelOverride().trim()
        : curated.map(FhirCodeSystemRegistry.Entry::authority)
            .orElse(DEFAULT_SOURCE_SYSTEM.equals(sourceSystem)
                ? "HL7 FHIR"
                : firstNonBlank(text(root, "publisher"), sourceSystem.toUpperCase(Locale.ROOT)));

    String title = firstNonBlank(text(root, "title"), text(root, "name"), text(root, "id"), derivedSlug);
    JsonNode concepts = root.get("concept");
    if ((concepts == null || (concepts.isArray() && concepts.isEmpty())) && root.path("count").asInt() == 0) {
      return Optional.empty();
    }
    if (concepts == null || !concepts.isArray()) {
      throw new IOException("Missing or invalid concept array for " + canonicalUrl);
    }

    Map<String, ConceptAccumulator> accumulators = new LinkedHashMap<>();
    Set<NeutralVocabularyEdge> edges = new LinkedHashSet<>();
    walkConcepts(canonicalUrl, concepts, null, accumulators, hierarchyProperties(root), edges);
    if (accumulators.isEmpty()) {
      throw new IOException("No valid concept codes for " + canonicalUrl);
    }

    List<NeutralVocabularyConcept> conceptList = new ArrayList<>(accumulators.size());
    int conflictingDisplays = 0;
    for (Map.Entry<String, ConceptAccumulator> entry : accumulators.entrySet()) {
      ConceptAccumulator acc = entry.getValue();
      if (acc.conflictingDisplay) {
        conflictingDisplays++;
      }
      NeutralVocabularyConcept.Builder cb = NeutralVocabularyConcept.builder(entry.getKey(), acc.prefLabel)
          .obsolete(acc.obsolete)
          .replacedBy(acc.replacedBy);
      for (NeutralVocabularyConcept.LocalizedText l : acc.labels) {
        cb.addLabel(l.value(), l.lang(), l.property());
      }
      for (NeutralVocabularyConcept.LocalizedText s : acc.synonyms) {
        cb.addSynonym(s.value(), s.lang(), s.property());
      }
      for (NeutralVocabularyConcept.LocalizedText d : acc.definitions) {
        cb.addDefinition(d.value(), d.lang(), d.property());
      }
      for (NeutralVocabularyConcept.Notation n : acc.notations) {
        cb.addNotation(n.value(), n.property());
      }
      conceptList.add(cb.build());
    }

    JsonNode caseSensitiveNode = root.get("caseSensitive");
    Boolean codeCaseSensitive = caseSensitiveNode != null && caseSensitiveNode.isBoolean()
        ? caseSensitiveNode.booleanValue() : null;

    Map<String, NeutralVocabularyPresentation.LinkPattern> links = new LinkedHashMap<>();
    if (canonicalUrl.startsWith("http://") || canonicalUrl.startsWith("https://")) {
      links.put("ontology", new NeutralVocabularyPresentation.LinkPattern(canonicalUrl, null));
      links.put("class", new NeutralVocabularyPresentation.LinkPattern("{termIriRaw}", null));
      links.put("branch", new NeutralVocabularyPresentation.LinkPattern("{termIriRaw}", null));
    }
    NeutralVocabularyPresentation presentation = new NeutralVocabularyPresentation(
        sourceSystem, authorityLabel, links, Map.of());

    NeutralVocabularyProvenance.Builder provBuilder = NeutralVocabularyProvenance.builder()
        .adapter(ADAPTER_NAME)
        .adapterVersion(ADAPTER_VERSION)
        .retrievedAt(Instant.now().toString())
        .sourceUrl(canonicalUrl)
        .upstreamFormat("FHIR-CodeSystem-JSON")
        .putMetadata("contentMode", content)
        .putMetadata("conflictingDisplays", Integer.toString(conflictingDisplays));
    if (rawArchiveSha256 != null && !rawArchiveSha256.isBlank()) {
      provBuilder.rawArchiveSha256(rawArchiveSha256);
    }
    if (options.packageName() != null && !options.packageName().isBlank()) {
      provBuilder.putMetadata("fhirPackage", options.packageName());
    }
    if (options.packageVersion() != null && !options.packageVersion().isBlank()) {
      provBuilder.putMetadata("fhirPackageVersion", options.packageVersion());
    }

    NeutralVocabularyDocument doc = NeutralVocabularyDocument.builder(
            acronym, canonicalUrl, title, NeutralVocabularyFormat.RELATION_SUBSUMPTION)
        .sourceSystem(sourceSystem)
        .backend(DEFAULT_BACKEND)
        .version(declaredVersion)
        .releasedAt(releasedAt)
        .hashAllNames(false)
        .codeCaseSensitive(codeCaseSensitive)
        .viewingRestriction(NeutralVocabularyFormat.DEFAULT_VIEWING_RESTRICTION)
        .presentation(presentation)
        .provenance(provBuilder.build())
        .addConcepts(conceptList)
        .addEdges(List.copyOf(edges))
        .build();

    NeutralVocabularyValidator.validate(doc);
    return Optional.of(new ConversionResult(doc, derivedSlug, canonicalUrl, content, conflictingDisplays));
  }

  private static final class ConceptAccumulator {
    final String prefLabel;
    boolean conflictingDisplay;
    boolean obsolete;
    @Nullable String replacedBy;
    final List<NeutralVocabularyConcept.LocalizedText> labels = new ArrayList<>();
    final List<NeutralVocabularyConcept.LocalizedText> synonyms = new ArrayList<>();
    final List<NeutralVocabularyConcept.LocalizedText> definitions = new ArrayList<>();
    final List<NeutralVocabularyConcept.Notation> notations = new ArrayList<>();

    ConceptAccumulator(String prefLabel) {
      this.prefLabel = prefLabel;
    }

    void merge(boolean obsolete, @Nullable String replacedBy) {
      this.obsolete |= obsolete;
      this.replacedBy = smaller(this.replacedBy, replacedBy);
    }
  }

  private enum HierarchyProperty { PARENT, CHILD }

  // Property codes are local to a CodeSystem. For example, HL7 uses "subsumedBy" for #parent.
  private static Map<String, HierarchyProperty> hierarchyProperties(JsonNode root) throws IOException {
    String meaning = text(root, "hierarchyMeaning");
    if (meaning != null && !"is-a".equals(meaning)) return Map.of();
    Map<String, HierarchyProperty> properties = new LinkedHashMap<>();
    for (JsonNode declaration : root.path("property")) {
      String code = text(declaration, "code");
      if (code == null) continue;
      HierarchyProperty relation = switch (declaration.path("uri").asText()) {
        case "http://hl7.org/fhir/concept-properties#parent" -> HierarchyProperty.PARENT;
        case "http://hl7.org/fhir/concept-properties#child" -> HierarchyProperty.CHILD;
        default -> null;
      };
      if (relation == null) continue;
      HierarchyProperty previous = properties.putIfAbsent(code, relation);
      if (previous != null && previous != relation) {
        throw new IOException("Conflicting hierarchy declarations for " + code);
      }
    }
    return properties;
  }

  private static void walkConcepts(
      String canonicalUrl,
      JsonNode concepts,
      @Nullable String parentIri,
      Map<String, ConceptAccumulator> accumulators,
      Map<String, HierarchyProperty> hierarchy,
      Set<NeutralVocabularyEdge> edges) throws IOException {
    for (JsonNode node : concepts) {
      if (node == null || !node.isObject()) {
        continue;
      }
      String code = text(node, "code");
      if (code == null || code.isBlank()) {
        continue;
      }
      String iri = conceptIri(canonicalUrl, code);
      String display = text(node, "display");
      String prefLabel = display != null ? display : code;
      ConceptAccumulator acc = accumulators.get(iri);
      if (acc == null) {
        acc = new ConceptAccumulator(prefLabel);
        accumulators.put(iri, acc);
      } else if (!acc.prefLabel.equals(prefLabel)) {
        acc.conflictingDisplay = true;
      }
      acc.merge(isObsolete(node), replacedByIri(canonicalUrl, node));
      acc.notations.add(new NeutralVocabularyConcept.Notation(code, NeutralVocabularyFormat.DEFAULT_NOTATION_PROPERTY));

      String definition = text(node, "definition");
      if (definition != null) {
        acc.definitions.add(new NeutralVocabularyConcept.LocalizedText(
            definition, "", NeutralVocabularyFormat.DEFAULT_DEFINITION_PROPERTY));
      }

      JsonNode designations = node.get("designation");
      if (designations != null && designations.isArray()) {
        for (JsonNode d : designations) {
          String value = text(d, "value");
          if (value == null) {
            continue;
          }
          String lang = text(d, "language");
          String prop = designationProperty(d.get("use"));
          NeutralVocabularyConcept.LocalizedText textEntry =
              new NeutralVocabularyConcept.LocalizedText(value, lang == null ? "" : lang, prop);
          if ("rdfs:label".equals(prop)) {
            acc.labels.add(textEntry);
          } else {
            acc.synonyms.add(textEntry);
          }
        }
      }

      if (parentIri != null && !parentIri.equals(iri)) {
        edges.add(new NeutralVocabularyEdge(iri, parentIri, NeutralVocabularyFormat.RELATION_SUBSUMPTION));
      }
      // Retain multiple parents and forward references. The document validator checks both
      // endpoints after all concepts have been read. Nested and explicit edges can overlap.
      for (JsonNode property : node.path("property")) {
        String key = text(property, "code");
        HierarchyProperty relation = key == null ? null : hierarchy.get(key);
        if (relation == null) continue;
        String target = text(property, "valueCode");
        if (target == null) throw new IOException("Missing valueCode for hierarchy property " + key + " on " + iri);
        String other = conceptIri(canonicalUrl, target);
        edges.add(relation == HierarchyProperty.PARENT
            ? new NeutralVocabularyEdge(iri, other, NeutralVocabularyFormat.RELATION_SUBSUMPTION)
            : new NeutralVocabularyEdge(other, iri, NeutralVocabularyFormat.RELATION_SUBSUMPTION));
      }

      JsonNode children = node.get("concept");
      if (children != null && children.isArray() && !children.isEmpty()) {
        walkConcepts(canonicalUrl, children, iri, accumulators, hierarchy, edges);
      }
    }
  }

  private static boolean isObsolete(JsonNode concept) {
    JsonNode props = concept.get("property");
    if (props == null || !props.isArray()) {
      return false;
    }
    for (JsonNode prop : props) {
      String code = text(prop, "code");
      if ("status".equalsIgnoreCase(code)) {
        String val = text(prop, "valueCode");
        if (val == null) val = text(prop, "valueString");
        if (val != null && ("retired".equalsIgnoreCase(val)
            || "deprecated".equalsIgnoreCase(val)
            || "inactive".equalsIgnoreCase(val))) {
          return true;
        }
      } else if (("deprecated".equalsIgnoreCase(code) || "inactive".equalsIgnoreCase(code))
          && prop.path("valueBoolean").asBoolean(false)) {
        return true;
      }
    }
    return false;
  }

  private static @Nullable String replacedByIri(String canonicalUrl, JsonNode concept) {
    JsonNode props = concept.get("property");
    if (props == null || !props.isArray()) {
      return null;
    }
    String smallest = null;
    for (JsonNode prop : props) {
      String code = text(prop, "code");
      if ("replacedBy".equalsIgnoreCase(code)) {
        String val = text(prop, "valueCode");
        if (val != null) {
          smallest = smaller(smallest, conceptIri(canonicalUrl, val));
        }
      }
    }
    return smallest;
  }

  private static @Nullable String smaller(@Nullable String held, @Nullable String offered) {
    return held == null || (offered != null && offered.compareTo(held) < 0) ? offered : held;
  }

  private static String designationProperty(@Nullable JsonNode use) {
    if (use != null && use.isObject()) {
      String code = text(use, "code");
      if ("display".equalsIgnoreCase(code)) {
        return "rdfs:label";
      }
    }
    return "skos:altLabel";
  }

  /** Derives a deterministic, URL-scoped slug from a canonical FHIR CodeSystem URL. */
  public static String deriveSlug(String rawUrl) {
    String base = FhirCanonical.splitUrl(rawUrl).system();
    if (base.startsWith("http://terminology.hl7.org/CodeSystem/")) {
      return "tho-" + cleanSlug(base.substring("http://terminology.hl7.org/CodeSystem/".length()));
    }
    if (base.startsWith("https://terminology.hl7.org/CodeSystem/")) {
      return "tho-" + cleanSlug(base.substring("https://terminology.hl7.org/CodeSystem/".length()));
    }
    if (base.startsWith("http://hl7.org/fhir/CodeSystem/")) {
      return "fhir-cs-" + cleanSlug(base.substring("http://hl7.org/fhir/CodeSystem/".length()));
    }
    if (base.startsWith("https://hl7.org/fhir/CodeSystem/")) {
      return "fhir-cs-" + cleanSlug(base.substring("https://hl7.org/fhir/CodeSystem/".length()));
    }
    if (base.startsWith("http://hl7.org/fhir/")) {
      String tail = base.substring("http://hl7.org/fhir/".length()).replace("/CodeSystem/", "/");
      return "fhir-" + cleanSlug(tail);
    }
    if (base.startsWith("https://hl7.org/fhir/")) {
      String tail = base.substring("https://hl7.org/fhir/".length()).replace("/CodeSystem/", "/");
      return "fhir-" + cleanSlug(tail);
    }
    try {
      URI uri = URI.create(base);
      if ("urn".equalsIgnoreCase(uri.getScheme())) {
        return "urn-" + cleanSlug(uri.getSchemeSpecificPart());
      }
      String host = uri.getHost() == null ? "" : uri.getHost();
      String path = uri.getPath() == null ? "" : uri.getPath();
      return "ext-" + cleanSlug(host + "-" + path);
    } catch (IllegalArgumentException ignored) {
      return "ext-" + cleanSlug(base);
    }
  }

  public static String conceptIri(String canonicalUrl, String code) {
    String prefix = canonicalUrl.endsWith("/") || canonicalUrl.endsWith("#") ? canonicalUrl : canonicalUrl + "#";
    return prefix + encodeCode(code);
  }

  public static String encodeCode(String code) {
    return URLEncoder.encode(code.trim(), StandardCharsets.UTF_8)
        .replace("+", "%20")
        .replace("%2D", "-")
        .replace("%2E", ".")
        .replace("%5F", "_")
        .replace("%7E", "~");
  }

  private static @Nullable String normalizeReleaseDate(@Nullable String rawDate) {
    if (rawDate == null || rawDate.isBlank()) {
      return null;
    }
    String trimmed = rawDate.trim();
    return trimmed.length() >= 10 && trimmed.substring(0, 10).matches("\\d{4}-\\d{2}-\\d{2}")
        ? trimmed.substring(0, 10) : trimmed;
  }

  private static String cleanSlug(String raw) {
    String stripped = raw.replaceAll("^/+|/+$", "");
    String replaced = NON_SLUG.matcher(stripped).replaceAll("-");
    String collapsed = MULTI_DASH.matcher(replaced).replaceAll("-").replaceAll("^-+|-+$", "");
    return collapsed.toLowerCase(Locale.ROOT);
  }

  private static @Nullable String text(@Nullable JsonNode node, String field) {
    if (node == null || !node.isObject()) {
      return null;
    }
    JsonNode child = node.get(field);
    if (child == null || !child.isTextual()) {
      return null;
    }
    String value = child.asText().trim();
    return value.isEmpty() ? null : value;
  }

  private static String firstNonBlank(@Nullable String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return "unknown";
  }
}
