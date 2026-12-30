package org.metadatacenter.adapters.comptox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metadatacenter.adapters.common.NeutralVocabularyConcept;
import org.metadatacenter.adapters.common.NeutralVocabularyDocument;
import org.metadatacenter.adapters.common.NeutralVocabularyFormat;
import org.metadatacenter.adapters.common.NeutralVocabularyReader;
import org.metadatacenter.adapters.common.RawArchiveWriter;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class ComptoxAdapterTest {

  private static final String PFOA = "DTXSID8031865";
  private static final String PFOS = "DTXSID3031864";
  private static final String KEY = "test-credential-never-archived";
  private static final ObjectMapper JSON = new ObjectMapper();

  @TempDir Path dir;
  private HttpServer server;
  private ComptoxArchiveFetcher fetcher;
  private final List<String> headerViolations = new ArrayList<>();
  private String failure = "";

  @BeforeEach
  void startServer() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      String path = exchange.getRequestURI().getPath();
      String key = exchange.getRequestHeaders().getFirst("x-api-key");
      if (path.startsWith("/ctx/") ? !KEY.equals(key) : key != null) {
        headerViolations.add(path);
      }
      if (path.contains("by-dtxsid")) {
        if (!"POST".equals(exchange.getRequestMethod())) {
          headerViolations.add("not POST");
        }
        JsonNode ids = JSON.readTree(exchange.getRequestBody());
        if (ids.size() != 2) {
          headerViolations.add("incomplete batch");
        }
      }
      int status = "http".equals(failure) && path.startsWith("/ctx/") ? 403 : 200;
      String body = status == 403 ? KEY : response(path);
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(status, bytes.length);
      exchange.getResponseBody().write(bytes);
      exchange.close();
    });
    server.start();
    String base = "http://127.0.0.1:" + server.getAddress().getPort();
    fetcher = new ComptoxArchiveFetcher(KEY, URI.create(base + "/srs/"), URI.create(base + "/ctx/"));
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  private String response(String path) {
    if (path.endsWith("/477")) return "{\"subsListAcronym\":\"PFAS Method 533\",\"synonymCount\":2}";
    if (path.endsWith("/475")) return "{\"subsListAcronym\":\"PFAS Method 537.1\",\"synonymCount\":1}";
    String pfoa = "{\"currentCasNumber\":\"335-67-1\",\"epaName\":\"PFOA EPA name\",\"dtxsid\":\""
        + ("identity".equals(failure) ? PFOS : "") + "\",\"synonyms\":["
        + "{\"synonymName\":\"SRS alias\",\"activeStatus\":true},"
        + "{\"synonymName\":\"BRN 1719555\",\"activeStatus\":true},"
        + "{\"synonymName\":\"Beilstein Handbook Reference: 4-02-00-00790\",\"activeStatus\":true},"
        + "{\"synonymName\":\"withdrawn name\",\"activeStatus\":false}]}";
    if (path.endsWith("PFAS Method 533")) {
      return "[" + pfoa
          + ("truncated".equals(failure) ? "" : ",{\"currentCasNumber\":\"1763-23-1\",\"dtxsid\":\"" + PFOS + "\"}")
          + "]";
    }
    if (path.endsWith("PFAS Method 537.1")) return "[" + pfoa + "]";
    if (path.contains("/chemical/search/equal/")) {
      boolean acid = path.endsWith("335-67-1");
      String cas = acid ? "335-67-1" : "1763-23-1";
      String id = acid ? PFOA : PFOS;
      return "[{\"casrn\":\"" + cas + "\",\"dtxsid\":\"" + id + "\"}"
          + ("ambiguous".equals(failure) ? ",{\"casrn\":\"" + cas + "\",\"dtxsid\":\"DTXSID9999999\"}" : "") + "]";
    }
    if (path.contains("/chemical/detail/")) {
      return "[{\"dtxsid\":\"" + PFOA + "\",\"casrn\":\"335-67-1\",\"preferredName\":\"Perfluorooctanoic acid\"}"
          + ("details".equals(failure) ? "" : ",{\"dtxsid\":\"" + PFOS + "\",\"casrn\":\"1763-23-1\",\"preferredName\":\"Perfluorooctanesulfonic acid\"}")
          + "]";
    }
    return "[{\"dtxsid\":\"" + PFOA + "\",\"beilstein\":[\"PFOA Beilstein Only\",\"BRN1719555\"],\"good\":[\"PFOA\"],"
        + "\"deleted\":[\"deleted name\"],\"other\":[\"untrusted name\"]}]";
  }

  @Test
  void defaultsToDroppingBeilsteinSynonymsAndSupportsExplicitKeepOptIn() throws Exception {
    Path archivePath = dir.resolve("epa-pfas-archive.json");
    RawArchiveWriter.ArchivedPayload archived = fetcher.fetchDefaultPfas(archivePath);
    assertTrue(headerViolations.isEmpty(), headerViolations.toString());
    String raw = Files.readString(archivePath);
    assertFalse(raw.contains(KEY), "API key must never enter archive");

    // Default policy is DROP: drops beilstein bucket, BRN *, and Beilstein Handbook refs
    NeutralVocabularyDocument defaultDoc = ComptoxToNeutralConverter.convert(
        archivePath, ComptoxToNeutralConverter.Options.defaults());
    assertEquals(NeutralVocabularyFormat.FORMAT, defaultDoc.format());
    assertEquals(NeutralVocabularyFormat.RELATION_MEMBERSHIP, defaultDoc.relationType());
    assertTrue(defaultDoc.hashAllNames());
    assertEquals("epa", defaultDoc.sourceSystem());
    assertEquals("EPA-PFAS", defaultDoc.acronym());
    assertEquals(5, defaultDoc.classes().size()); // 2 chemicals + 3 sets
    assertEquals(5, defaultDoc.edges().size());   // 2 + 1 + 2 membership edges
    assertEquals(archived.sha256(), Objects.requireNonNull(defaultDoc.provenance()).rawArchiveSha256());
    assertEquals("drop", Objects.requireNonNull(defaultDoc.provenance()).metadata().get("beilsteinPolicy"));

    // Presentation preserves two SRS list pages and null combined landing page
    var pres = Objects.requireNonNull(defaultDoc.presentation());
    assertEquals("epa", pres.sourceSystem());
    assertEquals(ComptoxArchiveFetcher.SRS_LIST_PAGE_PREFIX + "477",
        Objects.requireNonNull(pres.resourceLinks().get(ComptoxArchiveFetcher.SRS_LIST_PAGE_PREFIX + "477")).landingPage());
    assertNull(Objects.requireNonNull(pres.resourceLinks().get(ComptoxArchiveFetcher.DEFAULT_COMBINED_IRI)).landingPage());

    NeutralVocabularyConcept pfoaDrop = defaultDoc.classes().stream()
        .filter(c -> c.iri().endsWith(PFOA)).findFirst().orElseThrow();
    List<String> dropSynonyms = pfoaDrop.synonyms().stream().map(NeutralVocabularyConcept.LocalizedText::value).toList();
    assertFalse(dropSynonyms.contains("PFOA Beilstein Only"));
    assertFalse(dropSynonyms.contains("BRN 1719555"));
    assertFalse(dropSynonyms.contains("BRN1719555"));
    assertFalse(dropSynonyms.contains("Beilstein Handbook Reference: 4-02-00-00790"));
    assertTrue(dropSynonyms.contains("PFOA"));
    assertTrue(dropSynonyms.contains("335-67-1"));
    assertTrue(dropSynonyms.contains("SRS alias"));
    assertFalse(dropSynonyms.contains("deleted name"));
    assertFalse(dropSynonyms.contains("untrusted name"));
    assertFalse(dropSynonyms.contains("withdrawn name"));

    // CLI convert defaults to DROP without specifying --beilstein
    Path defaultCliOut = dir.resolve("epa-pfas-default.vocab.json");
    ComptoxAdapterCli.main(new String[]{
        "convert", "--input", archivePath.toString(), "--output", defaultCliOut.toString()
    });
    NeutralVocabularyDocument cliDefaultDoc = NeutralVocabularyReader.read(defaultCliOut);
    assertEquals("drop", Objects.requireNonNull(cliDefaultDoc.provenance()).metadata().get("beilsteinPolicy"));

    // CLI convert with explicit --beilstein keep retains Beilstein entries
    Path keepCliOut = dir.resolve("epa-pfas-keep.vocab.json");
    ComptoxAdapterCli.main(new String[]{
        "convert", "--input", archivePath.toString(), "--output", keepCliOut.toString(),
        "--beilstein", "keep", "--license", "US-Gov-Public-Domain"
    });
    NeutralVocabularyDocument keepDoc = NeutralVocabularyReader.read(keepCliOut);
    NeutralVocabularyConcept pfoaKeep = keepDoc.classes().stream()
        .filter(c -> c.iri().endsWith(PFOA)).findFirst().orElseThrow();
    List<String> keepSynonyms = pfoaKeep.synonyms().stream().map(NeutralVocabularyConcept.LocalizedText::value).toList();
    assertTrue(keepSynonyms.contains("PFOA Beilstein Only"));
    assertTrue(keepSynonyms.contains("BRN 1719555"));
    assertTrue(keepSynonyms.contains("Beilstein Handbook Reference: 4-02-00-00790"));
    assertTrue(keepSynonyms.contains("PFOA"));
    assertEquals("keep", Objects.requireNonNull(keepDoc.provenance()).metadata().get("beilsteinPolicy"));
  }

  @Test
  void rejectsIncompleteAmbiguousConflictingAndUnauthorizedResponses() {
    for (String problem : List.of("truncated", "ambiguous", "identity", "details", "http")) {
      failure = problem;
      Exception error = assertThrows(Exception.class,
          () -> fetcher.fetchDefaultPfas(dir.resolve(problem + ".json")), problem);
      assertFalse(error.toString().contains(KEY));
    }
  }

  @Test
  void enforcesLicenseAllowlist() throws Exception {
    Path archivePath = dir.resolve("licensed-archive.json");
    fetcher.fetchDefaultPfas(archivePath);
    ComptoxToNeutralConverter.Options badLicense = new ComptoxToNeutralConverter.Options(
        BeilsteinSynonymFilter.Mode.DROP, "epa", null, "PROPRIETARY-RESTRICTED", true);
    assertThrows(IllegalArgumentException.class,
        () -> ComptoxToNeutralConverter.convert(archivePath, badLicense));
    assertTrue(ComptoxLicensePolicy.isAllowed("CC0-1.0"));
    assertTrue(ComptoxLicensePolicy.isAllowed("OECD-Attribution"));
    assertFalse(ComptoxLicensePolicy.isAllowed("Proprietary"));
    assertFalse(ComptoxLicensePolicy.isAllowed("CC-BY-SA-4.0"));
  }
}
