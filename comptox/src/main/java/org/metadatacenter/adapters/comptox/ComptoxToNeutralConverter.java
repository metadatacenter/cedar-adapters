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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Converts an archived EPA SRS / CompTox chemical list JSON file into a standards-agnostic
 * {@code CEDAR-VOCAB-JSON} v1 {@link NeutralVocabularyDocument} with {@code membership} edges.
 *
 * <p>Supports both the EPA Method 533 / 537.1 archive shape ({@code format: "EPA-PFAS-JSON"}) and
 * general archived CompTox chemical lists sharing the same {@code chemicals} + {@code sets}
 * structure. Enforces {@link ComptoxLicensePolicy} and {@link BeilsteinSynonymFilter}, and records
 * the raw archive's SHA-256 digest in {@code provenance}.
 */
public final class ComptoxToNeutralConverter {

  public static final String ADAPTER_NAME = "cedar-adapters-comptox";
  public static final String ADAPTER_VERSION = "1.0.0";
  public static final String DEFAULT_SOURCE_SYSTEM = "epa";
  public static final String DEFAULT_BACKEND = "comptox-adapter";

  private static final ObjectMapper JSON = new ObjectMapper();

  public record Options(
      BeilsteinSynonymFilter.Mode beilsteinMode,
      String sourceSystem,
      @Nullable String acronymOverride,
      @Nullable String licenseOverride,
      boolean requireCompleteMembership) {

    public static Options defaults() {
      return new Options(
          BeilsteinSynonymFilter.Mode.KEEP,
          DEFAULT_SOURCE_SYSTEM,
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
    if ((!ComptoxArchiveFetcher.ARCHIVE_FORMAT.equals(format) && !"COMPTOX-LIST-JSON".equals(format))
        || schemaVersion != 1) {
      throw new IOException("Unrecognized CompTox archive format '" + format + "' schemaVersion=" + schemaVersion);
    }
    String collectionIri = ComptoxArchiveFetcher.text(archive, "collectionIri");
    if (!NeutralVocabularyFormat.isValidIri(collectionIri)) {
      throw new IOException("CompTox archive missing valid collectionIri");
    }
    String licenseCandidate = options.licenseOverride() != null && !options.licenseOverride().isBlank()
        ? options.licenseOverride()
        : (archive.has("license") ? ComptoxArchiveFetcher.text(archive, "license") : "US-Gov-Public-Domain");
    String license = ComptoxLicensePolicy.requireAllowed(licenseCandidate);

    String acronym = options.acronymOverride() != null && !options.acronymOverride().isBlank()
        ? options.acronymOverride().trim()
        : (!ComptoxArchiveFetcher.text(archive, "acronym").isEmpty()
            ? ComptoxArchiveFetcher.text(archive, "acronym")
            : ComptoxArchiveFetcher.DEFAULT_ACRONYM);
    String title = !ComptoxArchiveFetcher.text(archive, "title").isEmpty()
        ? ComptoxArchiveFetcher.text(archive, "title")
        : "EPA PFAS drinking-water methods";
    String retrievedAt = ComptoxArchiveFetcher.text(archive, "retrievedAt");

    ComptoxArchiveFetcher.requireArray(archive.path("chemicals"), "CompTox archive chemicals");
    ComptoxArchiveFetcher.requireArray(archive.path("sets"), "CompTox archive sets");

    BeilsteinSynonymFilter synonymFilter = new BeilsteinSynonymFilter(options.beilsteinMode());
    Set<String> chemicalIds = new HashSet<>();
    Map<String, NeutralVocabularyConcept> conceptByIri = new LinkedHashMap<>();

    // Also inspect raw responses if present to identify beilstein-only synonyms on legacy archives
    // that did not store an explicit beilsteinNames array.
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
      Set<String> selectedNames = synonymFilter.select(openNames, explicitBeilstein);

      NeutralVocabularyConcept.Builder cb = NeutralVocabularyConcept.builder(iri, label);
      cb.addNotation(id, NeutralVocabularyFormat.DEFAULT_NOTATION_PROPERTY);
      if (!cas.isEmpty()) {
        cb.addNotation(cas, NeutralVocabularyFormat.DEFAULT_NOTATION_PROPERTY);
      }
      for (String synonym : selectedNames) {
        cb.addSynonym(synonym, "", NeutralVocabularyFormat.DEFAULT_SYNONYM_PROPERTY);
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
      conceptByIri.put(iri, NeutralVocabularyConcept.builder(iri, label).build());

      // Preserve explicit landingPage (including null for derived union sets so UI never invents a broken URL).
      if (set.has("landingPage")) {
        String lp = set.get("landingPage").isTextual() ? set.get("landingPage").asText().trim() : null;
        resourceLinks.put(iri, new NeutralVocabularyPresentation.LinkPattern(lp, null));
      } else if (iri.startsWith(ComptoxArchiveFetcher.SRS_LIST_PAGE_PREFIX)) {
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
        .putMetadata("beilsteinPolicy", options.beilsteinMode().name().toLowerCase());
    if (!retrievedAt.isEmpty()) {
      provBuilder.retrievedAt(retrievedAt);
    }
    if (rawArchiveSha256 != null && !rawArchiveSha256.isBlank()) {
      provBuilder.rawArchiveSha256(rawArchiveSha256);
    }

    NeutralVocabularyDocument.Builder docBuilder = NeutralVocabularyDocument.builder(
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
        .addRoots(new ArrayList<>(setIris));

    NeutralVocabularyDocument doc = docBuilder.build();
    NeutralVocabularyValidator.validate(doc);
    return doc;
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
