package org.metadatacenter.adapters.comptox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Offline fixture tests covering all expanded CompTox EPA PFAS chemical lists, Exposure &amp;
 * Bioactivity vocabularies, copyright/licensing guardrails, and default Beilstein filtering.
 */
class ComptoxVocabulariesTest {

  private static final String KEY = "test-ctx-key-never-archived";
  private static final ObjectMapper JSON = new ObjectMapper();

  @TempDir Path dir;
  private HttpServer server;
  private ComptoxArchiveFetcher fetcher;
  private final AtomicInteger requestCount = new AtomicInteger();

  @BeforeEach
  void startMockCtxServer() throws Exception {
    requestCount.set(0);
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/ctx/", exchange -> {
      requestCount.incrementAndGet();
      String key = exchange.getRequestHeaders().getFirst("x-api-key");
      assertEquals(KEY, key, "Every CTX request must carry x-api-key");
      String path = exchange.getRequestURI().getPath();
      String body = route(path, new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, bytes.length);
      exchange.getResponseBody().write(bytes);
      exchange.close();
    });
    server.start();
    String base = "http://127.0.0.1:" + server.getAddress().getPort();
    fetcher = new ComptoxArchiveFetcher(KEY, URI.create(base + "/srs/"), URI.create(base + "/ctx/"));
  }

  @AfterEach
  void stopMockCtxServer() {
    server.stop(0);
  }

  private String route(String path, String requestBody) throws java.io.IOException {
    if (path.endsWith("/chemical/list/search/by-name/EPAPFASCAT")) {
      return """
          {"listName":"EPAPFASCAT","label":"EPA PFAS Categories","type":"federal",
           "updatedAt":"2021-06-15","shortDescription":"112 EPA PFAS structural categories"}
          """;
    }
    if (path.endsWith("/chemical/list/chemicals/search/by-listname/EPAPFASCAT")) {
      return "[\"DTXSID401015355\",\"DTXSID701015354\"]";
    }
    if (path.endsWith("/chemical/list/search/by-name/PFASTRIV2")) {
      return """
          {"listName":"PFASTRIV2","label":"EPA TRI PFAS List V2","type":"federal",
           "updatedAt":"2026-01-10","shortDescription":"Toxics Release Inventory PFAS chemicals"}
          """;
    }
    if (path.endsWith("/chemical/list/chemicals/search/by-listname/PFASTRIV2")) {
      return "[\"DTXSID8031865\",\"DTXSID3031864\"]";
    }
    if (path.endsWith("/chemical/list/search/by-name/PFOAPFOSCERCLAV1")) {
      return """
          {"listName":"PFOAPFOSCERCLAV1","label":"CERCLA PFOA/PFOS List V1","type":"federal",
           "updatedAt":"2025-11-01","shortDescription":"CERCLA hazardous substances PFOA and PFOS"}
          """;
    }
    if (path.endsWith("/chemical/list/chemicals/search/by-listname/PFOAPFOSCERCLAV1")) {
      return "[\"DTXSID8031865\"]";
    }
    if (path.endsWith("/chemical/list/search/by-name/PFASDEV5")) {
      return """
          {"listName":"PFASDEV5","label":"EPA PFAS Development List V5","type":"federal",
           "updatedAt":"2026-02-01","shortDescription":"PFAS UVCBs and polymers"}
          """;
    }
    if (path.endsWith("/chemical/list/chemicals/search/by-listname/PFASDEV5")) {
      return "[\"DTXSID8031865\",\"DTXSID909999999\"]";
    }
    if (path.endsWith("/chemical/detail/search/by-dtxsid/")) {
      JsonNode ids = JSON.readTree(requestBody);
      List<String> rows = new java.util.ArrayList<>();
      for (JsonNode idNode : ids) {
        String id = idNode.asText();
        rows.add(switch (id) {
          case "DTXSID401015355" -> """
              {"dtxsid":"DTXSID401015355","casrn":"NOCAS_1015355",
               "preferredName":"C4+ Perfluoronated chemicals","isMarkush":true,"relatedSubstanceCount":9}
              """;
          case "DTXSID701015354" -> """
              {"dtxsid":"DTXSID701015354","casrn":"NOCAS_1015354",
               "preferredName":"Perfluoroalkyl carboxylic acids","isMarkush":null,"relatedSubstanceCount":14}
              """;
          case "DTXSID8031865" -> """
              {"dtxsid":"DTXSID8031865","casrn":"335-67-1","preferredName":"Perfluorooctanoic acid"}
              """;
          case "DTXSID3031864" -> """
              {"dtxsid":"DTXSID3031864","casrn":"1763-23-1","preferredName":"Perfluorooctanesulfonic acid"}
              """;
          case "DTXSID909999999" -> """
              {"dtxsid":"DTXSID909999999","casrn":"NOCAS_9999999","preferredName":"Fluoroelastomer UVCB"}
              """;
          default -> throw new IllegalArgumentException("Unexpected DTXSID: " + id);
        });
      }
      return "[" + String.join(",", rows) + "]";
    }
    if (path.endsWith("/chemical/synonym/search/by-dtxsid/")) {
      JsonNode ids = JSON.readTree(requestBody);
      List<String> rows = new java.util.ArrayList<>();
      for (JsonNode idNode : ids) {
        String id = idNode.asText();
        if ("DTXSID8031865".equals(id)) {
          rows.add("""
              {"dtxsid":"DTXSID8031865",
               "valid":["PFOA","BRN 1719555","Beilstein Handbook Reference: 4-02-00-00790"],
               "good":["Pentadecafluorooctanoic acid"],
               "beilstein":["Beilstein Exclusive PFOA"]}
              """);
        } else {
          rows.add("{\"dtxsid\":\"" + id + "\",\"valid\":[],\"good\":[],\"beilstein\":[]}");
        }
      }
      return "[" + String.join(",", rows) + "]";
    }
    if (path.endsWith("/exposure/product-data/puc")) {
      return """
          [
            {"id":1,"kindName":"Formulation","genCat":"Personal care","prodFam":"Hair care","prodType":"Shampoo",
             "definition":"Liquid hair cleansing formulations"},
            {"id":2,"kindName":"Formulation","genCat":"Personal care","prodFam":"Hair care","prodType":"Conditioner",
             "definition":"Hair conditioning formulations"},
            {"id":3,"kindName":"Formulation","genCat":"Personal care","prodFam":"Skin care","prodType":"",
             "definition":"General skin care formulations"},
            {"id":4,"kindName":"Article","genCat":"Home maintenance","prodFam":"Building materials","prodType":"Carpet",
             "definition":"Floor covering articles"}
          ]
          """;
    }
    if (path.endsWith("/exposure/list-presence/tags")) {
      return """
          [
            {"id":10,"kindName":"General use","tagName":"food_contact",
             "tagDefinition":"Chemical reported in food contact materials"},
            {"id":11,"kindName":"General use","tagName":"industrial",
             "tagDefinition":"Chemical reported in industrial processes"},
            {"id":20,"kindName":"Media","tagName":"drinking_water",
             "tagDefinition":"Chemical detected in drinking water"}
          ]
          """;
    }
    if (path.endsWith("/exposure/mmdb/medium-categories")) {
      return """
          [
            {"id":1,"harmonizedMedium":"surface water","harmonizedMediumDesc":"Lakes, rivers, and streams"},
            {"id":2,"harmonizedMedium":"indoor dust","harmonizedMediumDesc":"Settled dust collected indoors"}
          ]
          """;
    }
    if (path.endsWith("/exposure/functional-use/category")) {
      return """
          [
            {"id":1,"title":"Surfactant","description":"Reduces surface tension between phases"},
            {"id":2,"title":"Flame retardant","description":"Inhibits or delays ignition and combustion"}
          ]
          """;
    }
    if (path.endsWith("/bioactivity/assay/")) {
      return """
          [
            {"aeid":63,"assayComponentEndpointName":"ATG_PPARg_TRANS_up",
             "assayComponentName":"ATG_PPARg_TRANS",
             "assayComponentEndpointDesc":"Peroxisome proliferator-activated receptor gamma transcriptional activity",
             "assaySourceName":"ATG","intendedTargetFamily":"nuclear receptor",
             "intendedTargetGeneSymbol":"PPARG","assayFunctionType":"enzymatic activity",
             "organism":"human","tissue":"liver"},
            {"aeid":759,"assayComponentEndpointName":"TOX21_ERa_BLA_Agonist_ratio",
             "assayComponentName":"TOX21_ERa_BLA_Agonist",
             "assayComponentEndpointDesc":"Estrogen receptor alpha agonist beta-lactamase assay",
             "assaySourceName":"TOX21","intendedTargetFamily":"nuclear receptor",
             "intendedTargetGeneSymbol":"ESR1","organism":"human","tissue":"kidney"}
          ]
          """;
    }
    throw new IllegalArgumentException("Unhandled mock CTX route: " + path);
  }

  // ---- EPA PFAS Chemical Lists ----------------------------------------------------------------

  @Test
  void fetchesArchivesAndConvertsEpaPfasCatWithChildDeferralProvenance() throws Exception {
    Path archive = dir.resolve("epapfascat-archive.json");
    RawArchiveWriter.ArchivedPayload archived = fetcher.fetchVocabulary(ComptoxVocabulary.EPAPFASCAT, archive);
    assertFalse(Files.readString(archive).contains(KEY));

    NeutralVocabularyDocument doc = ComptoxToNeutralConverter.convert(
        archive, ComptoxToNeutralConverter.Options.defaults());

    assertEquals("EPAPFASCAT", doc.acronym());
    assertEquals(NeutralVocabularyFormat.RELATION_MEMBERSHIP, doc.relationType());
    assertEquals("US-Gov-Public-Domain", doc.license());
    assertEquals(3, doc.classes().size()); // 2 categories + 1 list root
    assertEquals(2, doc.edges().size());
    assertEquals(List.of("https://comptox.epa.gov/dashboard/chemical-lists/EPAPFASCAT"), doc.roots());

    var prov = Objects.requireNonNull(doc.provenance());
    assertEquals(archived.sha256(), prov.rawArchiveSha256());
    assertTrue(prov.metadata().get("childChemicalStatus").contains("#10"));
    assertTrue(prov.metadata().get("childChemicalStatus").contains("#104"));

    NeutralVocabularyConcept cat = concept(doc, "https://comptox.epa.gov/dashboard/chemical/details/DTXSID401015355");
    assertEquals("C4+ Perfluoronated chemicals", cat.prefLabel());
    assertTrue(cat.notations().stream().anyMatch(n -> "DTXSID401015355".equals(n.value())));
    assertTrue(cat.definitions().stream().anyMatch(d -> d.value().contains("isMarkush=true")
        && d.value().contains("relatedSubstanceCount=9") && d.value().contains("#104")));
    // NOCAS_* must not pollute synonyms as a synthetic CASRN search term
    assertFalse(cat.synonyms().stream().anyMatch(s -> s.value().startsWith("NOCAS_")));
  }

  @Test
  void fetchesArchivesAndConvertsPfasTriV2CerclaAndPfasDev5WithDefaultBeilsteinDrop() throws Exception {
    for (ComptoxVocabulary vocab : List.of(
        ComptoxVocabulary.PFASTRIV2, ComptoxVocabulary.PFOAPFOSCERCLAV1, ComptoxVocabulary.PFASDEV5)) {
      Path archive = dir.resolve(vocab.cliId() + "-archive.json");
      RawArchiveWriter.ArchivedPayload archived = fetcher.fetchVocabulary(vocab, archive);

      NeutralVocabularyDocument doc = ComptoxToNeutralConverter.convert(
          archive, ComptoxToNeutralConverter.Options.defaults());

      assertEquals(vocab.acronym(), doc.acronym());
      assertEquals(NeutralVocabularyFormat.RELATION_MEMBERSHIP, doc.relationType());
      assertEquals("US-Gov-Public-Domain", doc.license());
      assertEquals(archived.sha256(), Objects.requireNonNull(doc.provenance()).rawArchiveSha256());
      assertEquals("drop", doc.provenance().metadata().get("beilsteinPolicy"));

      NeutralVocabularyConcept pfoa = concept(doc, "https://comptox.epa.gov/dashboard/chemical/details/DTXSID8031865");
      assertEquals("Perfluorooctanoic acid", pfoa.prefLabel());
      // Primary IRI is DTXSID CompTox IRI; notations carry DTXSID and CASRN; CASRN is secondary search synonym
      Set<String> notations = pfoa.notations().stream().map(NeutralVocabularyConcept.Notation::value).collect(Collectors.toSet());
      assertTrue(notations.contains("DTXSID8031865"));
      assertTrue(notations.contains("335-67-1"));
      Set<String> synonyms = pfoa.synonyms().stream().map(NeutralVocabularyConcept.LocalizedText::value).collect(Collectors.toSet());
      assertTrue(synonyms.contains("335-67-1"));
      assertTrue(synonyms.contains("PFOA"));
      assertTrue(synonyms.contains("Pentadecafluorooctanoic acid"));
      assertFalse(synonyms.contains("Beilstein Exclusive PFOA"));
      assertFalse(synonyms.contains("BRN 1719555"));
      assertFalse(synonyms.contains("Beilstein Handbook Reference: 4-02-00-00790"));
    }
  }

  // ---- Exposure & Bioactivity Vocabularies ----------------------------------------------------

  @Test
  void fetchesArchivesAndConvertsCpdatPucAsFourLevelSubsumptionHierarchy() throws Exception {
    Path archive = dir.resolve("cpdat-puc-archive.json");
    RawArchiveWriter.ArchivedPayload archived = fetcher.fetchVocabulary(ComptoxVocabulary.CPDAT_PUC, archive);

    Path vocabOut = dir.resolve("cpdat-puc.vocab.json");
    ComptoxAdapterCli.main(new String[]{
        "convert", "--input", archive.toString(), "--output", vocabOut.toString()
    });
    NeutralVocabularyDocument doc = NeutralVocabularyReader.read(vocabOut);

    assertEquals("CPDAT-PUC", doc.acronym());
    assertEquals(NeutralVocabularyFormat.RELATION_SUBSUMPTION, doc.relationType());
    assertEquals("US-Gov-Public-Domain", doc.license());
    assertEquals(archived.sha256(), Objects.requireNonNull(doc.provenance()).rawArchiveSha256());

    // Roots are level-1 kindName nodes: Formulation, Article
    assertEquals(Set.of(
        "https://metadatacenter.org/terminology/comptox/cpdat-puc/kind/formulation",
        "https://metadatacenter.org/terminology/comptox/cpdat-puc/kind/article"),
        Set.copyOf(doc.roots()));

    // Verify 4-level chain: Shampoo -> Hair care -> Personal care -> Formulation
    String kindIri = "https://metadatacenter.org/terminology/comptox/cpdat-puc/kind/formulation";
    String genIri = "https://metadatacenter.org/terminology/comptox/cpdat-puc/gencat/formulation/personal-care";
    String famIri = "https://metadatacenter.org/terminology/comptox/cpdat-puc/prodfam/formulation/personal-care/hair-care";
    String typeIri = "https://metadatacenter.org/terminology/comptox/cpdat-puc/prodtype/formulation/personal-care/hair-care/shampoo";

    Map<String, String> parentByChild = doc.edges().stream()
        .collect(Collectors.toMap(e -> e.child(), e -> e.parent()));
    assertEquals(famIri, parentByChild.get(typeIri));
    assertEquals(genIri, parentByChild.get(famIri));
    assertEquals(kindIri, parentByChild.get(genIri));
    assertNull(parentByChild.get(kindIri));

    NeutralVocabularyConcept shampoo = concept(doc, typeIri);
    assertEquals("Shampoo", shampoo.prefLabel());
    assertTrue(shampoo.notations().stream().anyMatch(n -> "PUC:1".equals(n.value())));
    assertTrue(shampoo.definitions().stream().anyMatch(d -> d.value().contains("Liquid hair cleansing")));
  }

  @Test
  void fetchesArchivesAndConvertsCpdatLptAsTwoLevelSubsumptionHierarchy() throws Exception {
    Path archive = dir.resolve("cpdat-lpt-archive.json");
    fetcher.fetchVocabulary(ComptoxVocabulary.CPDAT_LPT, archive);

    NeutralVocabularyDocument doc = ComptoxToNeutralConverter.convert(
        archive, ComptoxToNeutralConverter.Options.defaults());

    assertEquals("CPDAT-LPT", doc.acronym());
    assertEquals(NeutralVocabularyFormat.RELATION_SUBSUMPTION, doc.relationType());
    assertEquals(Set.of(
        "https://metadatacenter.org/terminology/comptox/cpdat-list-presence-tags/kind/general-use",
        "https://metadatacenter.org/terminology/comptox/cpdat-list-presence-tags/kind/media"),
        Set.copyOf(doc.roots()));
    assertEquals(5, doc.classes().size()); // 2 kinds + 3 tags
    assertEquals(3, doc.edges().size());
    NeutralVocabularyConcept tag = concept(doc,
        "https://metadatacenter.org/terminology/comptox/cpdat-list-presence-tags/tag/10");
    assertEquals("food_contact", tag.prefLabel());
    assertTrue(tag.notations().stream().anyMatch(n -> "LPT:10".equals(n.value())));
  }

  @Test
  void fetchesArchivesAndConvertsMmdbHarmonizedMedia() throws Exception {
    Path archive = dir.resolve("mmdb-media-archive.json");
    fetcher.fetchVocabulary(ComptoxVocabulary.MMDB_MEDIA, archive);

    NeutralVocabularyDocument doc = ComptoxToNeutralConverter.convert(
        archive, ComptoxToNeutralConverter.Options.defaults());

    assertEquals("MMDB-MEDIA", doc.acronym());
    assertEquals(NeutralVocabularyFormat.RELATION_MEMBERSHIP, doc.relationType());
    assertEquals(3, doc.classes().size()); // root + 2 media
    assertEquals(2, doc.edges().size());
    NeutralVocabularyConcept sw = concept(doc,
        "https://metadatacenter.org/terminology/comptox/mmdb-harmonized-media/surface-water");
    assertEquals("surface water", sw.prefLabel());
    assertTrue(sw.definitions().stream().anyMatch(d -> d.value().contains("Lakes, rivers")));
  }

  @Test
  void fetchesArchivesAndConvertsOecdFunctionalUseCategoriesWithRequiredAttribution() throws Exception {
    Path archive = dir.resolve("cpdat-func-use-archive.json");
    fetcher.fetchVocabulary(ComptoxVocabulary.CPDAT_FUNC_USE, archive);

    NeutralVocabularyDocument doc = ComptoxToNeutralConverter.convert(
        archive, ComptoxToNeutralConverter.Options.defaults());

    assertEquals("CPDAT-FUNC-USE", doc.acronym());
    assertEquals(NeutralVocabularyFormat.RELATION_MEMBERSHIP, doc.relationType());
    assertEquals("OECD-Attribution", doc.license());
    String attribution = Objects.requireNonNull(doc.provenance()).metadata().get("attribution");
    assertNotNull(attribution);
    assertTrue(attribution.contains("OECD"), attribution);
    assertEquals(3, doc.classes().size());
    assertEquals(2, doc.edges().size());
  }

  @Test
  void fetchesArchivesAndConvertsToxCastAssayAnnotations() throws Exception {
    Path archive = dir.resolve("toxcast-assays-archive.json");
    fetcher.fetchVocabulary(ComptoxVocabulary.TOXCAST_ASSAYS, archive);

    NeutralVocabularyDocument doc = ComptoxToNeutralConverter.convert(
        archive, ComptoxToNeutralConverter.Options.defaults());

    assertEquals("TOXCAST-ASSAYS", doc.acronym());
    assertEquals(NeutralVocabularyFormat.RELATION_MEMBERSHIP, doc.relationType());
    assertEquals(3, doc.classes().size()); // root + 2 assays
    assertEquals(2, doc.edges().size());
    NeutralVocabularyConcept assay = concept(doc, "https://comptox.epa.gov/dashboard/assay-endpoints/63");
    assertEquals("ATG_PPARg_TRANS_up", assay.prefLabel());
    assertTrue(assay.notations().stream().anyMatch(n -> "AEID:63".equals(n.value())));
    assertTrue(assay.synonyms().stream().anyMatch(s -> "PPARG".equals(s.value())));
    assertTrue(assay.definitions().stream().anyMatch(d -> d.value().contains("source=ATG")
        && d.value().contains("organism=human")));
  }

  // ---- Copyright & Licensing Guardrails -------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {
      "DRUGBANK", "DRUGBANKV2", "T3DB", "LIPIDMAPSv2", "COSMOSDB", "SWISSLIPIDS2022",
      "WIKIANTISEPTICS", "WIKIFLAVORS", "drugbank", "wikiantiseptics"
  })
  void rejectsProhibitedThirdPartyAndWikipediaListsBeforeContactingCtx(String forbiddenList) {
    assertTrue(ComptoxLicensePolicy.isRejectedList(forbiddenList));
    IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
        () -> fetcher.fetchCtxChemicalList(forbiddenList, dir.resolve(forbiddenList + ".json")));
    assertTrue(ex.getMessage().contains("Refusing prohibited CompTox list"), ex.getMessage());
    assertEquals(0, requestCount.get(), "Prohibited list must never trigger an upstream HTTP request");
  }

  @Test
  void neverTrustsCtxTypeFederalAloneForWikipediaOrUnauditedLists() {
    IllegalArgumentException wiki = assertThrows(IllegalArgumentException.class,
        () -> ComptoxLicensePolicy.requireAuditedSource("WIKIANTISEPTICS", "federal"));
    assertTrue(wiki.getMessage().contains("CC BY-SA"), wiki.getMessage());

    IllegalArgumentException unaudited = assertThrows(IllegalArgumentException.class,
        () -> ComptoxLicensePolicy.requireAuditedSource("UNAUDITED_FEDERAL_LIST", "federal"));
    assertTrue(unaudited.getMessage().contains("not trusted alone"), unaudited.getMessage());

    // Offline conversion also refuses hand-crafted archives for prohibited lists claiming type=federal
    ObjectNode poisonedArchive = JSON.createObjectNode()
        .put("format", ComptoxArchiveFetcher.CTX_LIST_ARCHIVE_FORMAT)
        .put("schemaVersion", 1)
        .put("listName", "WIKIANTISEPTICS")
        .put("ctxType", "federal")
        .put("collectionIri", "https://comptox.epa.gov/dashboard/chemical-lists/WIKIANTISEPTICS")
        .put("title", "Wikipedia Antiseptics")
        .put("license", "US-Gov-Public-Domain");
    poisonedArchive.putArray("chemicals");
    poisonedArchive.putArray("sets");
    assertThrows(IllegalArgumentException.class,
        () -> ComptoxToNeutralConverter.convert(poisonedArchive, null, ComptoxToNeutralConverter.Options.defaults()));
  }

  @Test
  void requiresAttributionForCcByAndOecdLicensesAndAdmitsAuditedNormanLists() {
    assertThrows(IllegalArgumentException.class,
        () -> ComptoxLicensePolicy.requireAllowedWithAttribution("CC-BY-4.0", ""));
    assertThrows(IllegalArgumentException.class,
        () -> ComptoxLicensePolicy.requireAllowedWithAttribution("OECD-Attribution", null));
    assertEquals("CC-BY-4.0",
        ComptoxLicensePolicy.requireAllowedWithAttribution("CC-BY-4.0", "NORMAN Network"));
    var norman = ComptoxLicensePolicy.requireAuditedSource("NORMANSUSDAT", "other");
    assertEquals("CC-BY-4.0", norman.license());
    assertTrue(norman.attribution().contains("NORMAN"));
  }

  @Test
  void cliListPrintsAllSupportedVocabularies() throws Exception {
    ComptoxAdapterCli.main(new String[]{"list"});
    assertEquals(10, ComptoxVocabulary.values().length);
  }

  private static NeutralVocabularyConcept concept(NeutralVocabularyDocument doc, String iri) {
    return doc.classes().stream().filter(c -> iri.equals(c.iri())).findFirst()
        .orElseThrow(() -> new AssertionError("Missing concept " + iri));
  }
}
