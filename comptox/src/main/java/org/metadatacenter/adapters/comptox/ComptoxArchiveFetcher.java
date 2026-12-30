package org.metadatacenter.adapters.comptox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.adapters.common.RawArchiveWriter;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Fetches EPA SRS substance lists and resolves them to CompTox substance identities, archiving
 * both the normalized chemical collection AND every raw upstream API response with a SHA-256
 * digest so downstream neutral-format conversion runs completely offline.
 *
 * <p>Preserves all upstream integrity invariants from the original EPA PFAS collector:
 * <ul>
 *   <li>Never echoes or archives the {@code x-api-key} credential.</li>
 *   <li>Verifies SRS list identity and exact member count against list metadata.</li>
 *   <li>Rejects ambiguous CASRN → DTXSID mappings or SRS/CompTox identity conflicts.</li>
 *   <li>Separates open ({@code valid}/{@code good}) synonyms from {@code beilstein} synonyms so
 *       conversion can enforce {@link BeilsteinSynonymFilter.Mode#DROP} or {@link BeilsteinSynonymFilter.Mode#KEEP}
 *       without re-fetching.</li>
 * </ul>
 */
public final class ComptoxArchiveFetcher {

  public static final String ARCHIVE_FORMAT = "EPA-PFAS-JSON";
  public static final int ARCHIVE_SCHEMA_VERSION = 1;
  public static final String DEFAULT_ACRONYM = "EPA-PFAS";
  public static final String DEFAULT_COLLECTION_IRI = "https://metadatacenter.org/terminology/value-sets/epa-pfas";
  public static final String DEFAULT_COMBINED_IRI = DEFAULT_COLLECTION_IRI + "/drinking-water-533-537-1";
  public static final String CHEMICAL_IRI_PREFIX = "https://comptox.epa.gov/dashboard/chemical/details/";
  public static final String SRS_LIST_PAGE_PREFIX =
      "https://cdxapps.epa.gov/oms-substance-registry-services/substance-list-details/";

  public static final URI DEFAULT_SRS_BASE = URI.create("https://cdxapps.epa.gov/oms-substance-registry-services/");
  public static final URI DEFAULT_CTX_BASE = URI.create("https://comptox.epa.gov/ctx-api/");

  public record MethodList(int id, String acronym, String label) {}

  public static final List<MethodList> DEFAULT_PFAS_METHODS = List.of(
      new MethodList(477, "PFAS Method 533", "PFAS — EPA Method 533"),
      new MethodList(475, "PFAS Method 537.1", "PFAS — EPA Method 537.1"));

  private static final ObjectMapper JSON = new ObjectMapper();

  private final String apiKey;
  private final URI srsBase;
  private final URI ctxBase;
  private final HttpClient http;

  public ComptoxArchiveFetcher(String apiKey) {
    this(apiKey, DEFAULT_SRS_BASE, DEFAULT_CTX_BASE);
  }

  public ComptoxArchiveFetcher(String apiKey, URI srsBase, URI ctxBase) {
    if (apiKey == null || apiKey.isBlank()) {
      throw new IllegalArgumentException("CEDAR_COMP_TOX_API_KEY is required for CompTox fetching");
    }
    this.apiKey = apiKey;
    this.srsBase = srsBase;
    this.ctxBase = ctxBase;
    this.http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }

  /** Fetches the default EPA Method 533 + 537.1 PFAS collection and archives it to {@code outputFile}. */
  public RawArchiveWriter.ArchivedPayload fetchDefaultPfas(Path outputFile)
      throws IOException, InterruptedException {
    return fetchLists(
        DEFAULT_COLLECTION_IRI,
        "EPA PFAS drinking-water methods",
        DEFAULT_PFAS_METHODS,
        DEFAULT_COMBINED_IRI,
        "PFAS — Drinking water, combined methods 533 and 537.1",
        outputFile);
  }

  /** Fetches arbitrary EPA SRS method lists and resolves them via CompTox CTX API. */
  public RawArchiveWriter.ArchivedPayload fetchLists(
      String collectionIri,
      String title,
      List<MethodList> methods,
      @Nullable String combinedIri,
      @Nullable String combinedLabel,
      Path outputFile) throws IOException, InterruptedException {
    if (methods.isEmpty()) {
      throw new IllegalArgumentException("At least one EPA SRS method list is required");
    }
    ObjectNode archive = JSON.createObjectNode();
    archive.put("format", ARCHIVE_FORMAT)
        .put("schemaVersion", ARCHIVE_SCHEMA_VERSION)
        .put("collectionIri", collectionIri)
        .put("title", title)
        .put("license", "US-Gov-Public-Domain")
        .put("retrievedAt", Instant.now().toString());
    ArrayNode responses = archive.putArray("responses");
    ArrayNode sets = archive.putArray("sets");

    Map<String, List<JsonNode>> srsByCas = new TreeMap<>();
    Map<String, Set<String>> membership = new LinkedHashMap<>();

    for (MethodList method : methods) {
      JsonNode metadata = get(srsBase.resolve("api/substance-lists/" + method.id()), false, null, responses);
      if (!method.acronym().equals(text(metadata, "subsListAcronym"))) {
        throw new IOException("SRS list identity does not match " + method.acronym());
      }
      JsonNode substances = get(
          srsBase.resolve("rest-api/substances/list_acronym/" + encode(method.acronym())),
          false, null, responses);
      requireArray(substances, "SRS " + method.acronym());
      int expected = metadata.path("synonymCount").asInt(-1);
      if (expected <= 0 || substances.size() != expected) {
        throw new IOException("Incomplete SRS " + method.acronym() + ": expected " + expected
            + " records, received " + substances.size());
      }
      Set<String> members = new TreeSet<>();
      for (JsonNode substance : substances) {
        String cas = text(substance, "currentCasNumber");
        if (!cas.matches("[0-9]{2,7}-[0-9]{2}-[0-9]")) {
          throw new IOException("SRS member has no current CAS number");
        }
        if (!members.add(cas)) {
          throw new IOException("Duplicate CAS in SRS " + method.acronym() + ": " + cas);
        }
        srsByCas.computeIfAbsent(cas, ignored -> new ArrayList<>()).add(substance);
      }
      String iri = SRS_LIST_PAGE_PREFIX + method.id();
      sets.addObject()
          .put("iri", iri)
          .put("label", method.label())
          .put("sourceList", method.acronym())
          .put("landingPage", iri);
      membership.put(iri, members);
    }

    Map<String, String> dtxsidByCas = new TreeMap<>();
    for (String cas : srsByCas.keySet()) {
      JsonNode matches = get(ctxBase.resolve("chemical/search/equal/" + encode(cas)), true, null, responses);
      requireArray(matches, "CompTox CAS lookup");
      Set<String> ids = new TreeSet<>();
      for (JsonNode match : matches) {
        if (cas.equals(text(match, "casrn"))) {
          ids.add(dtxsid(match));
        }
      }
      if (ids.size() != 1) {
        throw new IOException("CAS " + cas + " has " + ids.size() + " exact CompTox identities");
      }
      String id = ids.iterator().next();
      for (JsonNode record : srsByCas.getOrDefault(cas, List.of())) {
        String crossReference = text(record, "dtxsid");
        if (!crossReference.isEmpty() && !crossReference.equals(id)) {
          throw new IOException("SRS and CompTox disagree on the DTXSID for CAS " + cas);
        }
      }
      dtxsidByCas.put(cas, id);
    }
    if (new HashSet<>(dtxsidByCas.values()).size() != dtxsidByCas.size()) {
      throw new IOException("Different current CAS numbers resolve to the same CompTox substance");
    }

    List<String> ids = dtxsidByCas.values().stream().sorted().toList();
    Map<String, JsonNode> details = byDtxsid(
        get(ctxBase.resolve("chemical/detail/search/by-dtxsid/"), true, ids, responses), ids, "details", true);
    Map<String, JsonNode> synonyms = byDtxsid(
        get(ctxBase.resolve("chemical/synonym/search/by-dtxsid/"), true, ids, responses), ids, "synonyms", false);

    ArrayNode chemicals = archive.putArray("chemicals");
    for (Map.Entry<String, String> entry : dtxsidByCas.entrySet()) {
      String cas = entry.getKey();
      String id = entry.getValue();
      JsonNode detail = details.get(id);
      String label = text(detail, "preferredName");
      if (!cas.equals(text(detail, "casrn")) || label.isEmpty()) {
        throw new IOException("CompTox details do not identify CAS " + cas);
      }
      Set<String> openNames = new TreeSet<>(List.of(cas, id, label));
      for (JsonNode record : srsByCas.getOrDefault(cas, List.of())) {
        addName(openNames, text(record, "epaName"));
        addName(openNames, text(record, "systematicName"));
        for (JsonNode synonym : record.path("synonyms")) {
          if (!"false".equalsIgnoreCase(synonym.path("activeStatus").asText())) {
            addName(openNames, text(synonym, "synonymName"));
          }
        }
      }
      Set<String> beilsteinNames = new TreeSet<>();
      JsonNode synonym = synonyms.get(id);
      if (synonym != null) {
        // Keep EPA's preferred-quality groups; never index deleted or low-quality "other" names.
        for (String group : List.of("valid", "good")) {
          for (JsonNode name : synonym.path(group)) {
            addName(openNames, name.asText());
          }
        }
        for (JsonNode name : synonym.path("beilstein")) {
          addName(beilsteinNames, name.asText());
        }
      }
      Set<String> allNames = new TreeSet<>(openNames);
      allNames.addAll(beilsteinNames);

      ObjectNode chemical = chemicals.addObject()
          .put("dtxsid", id)
          .put("casrn", cas)
          .put("label", label);
      ArrayNode namesArr = chemical.putArray("names");
      allNames.forEach(namesArr::add);
      if (!beilsteinNames.isEmpty()) {
        ArrayNode bArr = chemical.putArray("beilsteinNames");
        beilsteinNames.forEach(bArr::add);
      }
    }

    for (JsonNode set : sets) {
      ArrayNode members = ((ObjectNode) set).putArray("members");
      membership.getOrDefault(set.path("iri").asText(), Set.of()).stream()
          .map(dtxsidByCas::get)
          .sorted()
          .forEach(members::add);
    }

    if (combinedIri != null && !combinedIri.isBlank() && combinedLabel != null && !combinedLabel.isBlank()) {
      ObjectNode combined = sets.addObject()
          .put("iri", combinedIri)
          .put("label", combinedLabel)
          .put("derivation", "Union of the EPA SRS method lists by exact DTXSID; salts are not substituted");
      combined.putNull("landingPage");
      ArrayNode members = combined.putArray("members");
      ids.forEach(members::add);
    }

    byte[] prettyBytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(archive);
    return RawArchiveWriter.writeBytes(prettyBytes, outputFile);
  }

  private JsonNode get(URI uri, boolean authenticated, @Nullable Object payload, ArrayNode responses)
      throws IOException, InterruptedException {
    HttpRequest.Builder request = HttpRequest.newBuilder(uri)
        .timeout(Duration.ofSeconds(60))
        .header("Accept", "application/json");
    if (authenticated) {
      request.header("x-api-key", apiKey);
    }
    if (payload != null) {
      request.header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(payload)));
    }
    HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() != 200) {
      // Never include upstream bodies or headers: a proxy may echo the credential.
      throw new IOException("EPA " + uri.getPath() + " returned HTTP " + response.statusCode());
    }
    JsonNode parsed;
    try {
      parsed = JSON.readTree(response.body());
    } catch (IOException badJson) {
      throw new IOException("EPA returned invalid JSON at " + uri.getPath());
    }
    if (parsed == null) {
      throw new IOException("EPA returned an empty body at " + uri.getPath());
    }
    ObjectNode evidence = responses.addObject()
        .put("url", uri.toString())
        .put("method", payload == null ? "GET" : "POST")
        .put("body", response.body());
    if (payload != null) {
      evidence.set("requestBody", JSON.valueToTree(payload));
    }
    return parsed;
  }

  private static Map<String, JsonNode> byDtxsid(JsonNode records, List<String> ids, String kind, boolean complete)
      throws IOException {
    requireArray(records, "CompTox " + kind);
    Map<String, JsonNode> result = new TreeMap<>();
    for (JsonNode record : records) {
      String id = dtxsid(record);
      if (!ids.contains(id) || result.put(id, record) != null) {
        throw new IOException("Unexpected CompTox " + kind + " identity");
      }
    }
    if (complete && result.size() != ids.size()) {
      throw new IOException("Incomplete CompTox " + kind);
    }
    return result;
  }

  public static String dtxsid(JsonNode node) throws IOException {
    String id = text(node, "dtxsid");
    if (!id.matches("DTXSID[0-9]+")) {
      throw new IOException("Invalid CompTox substance identifier: " + id);
    }
    return id;
  }

  public static String text(@Nullable JsonNode node, String key) {
    return node != null && node.path(key).isTextual() ? node.path(key).asText().trim() : "";
  }

  public static void requireArray(JsonNode node, String context) throws IOException {
    if (node == null || !node.isArray()) {
      throw new IOException(context + " must return an array");
    }
  }

  private static void addName(Set<String> names, String name) {
    if (!name.isBlank()) {
      names.add(name.trim());
    }
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
  }
}
