package org.metadatacenter.adapters.fhir.valueset;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metadatacenter.adapters.fhir.codesystem.FhirCodeSystemRegistry;
import org.metadatacenter.adapters.fhir.valueset.FhirCodeSystemResolver.BatchRequest;
import org.metadatacenter.adapters.fhir.valueset.FhirCodeSystemResolver.CedarToFhirQuery;
import org.metadatacenter.adapters.fhir.valueset.FhirCodeSystemResolver.FhirToCedarQuery;
import org.metadatacenter.terms.store.CatalogStore;
import org.metadatacenter.terms.store.SnapshotStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CatalogFhirCodeSystemResolverTest
{
  private static final String SYSTEM = "https://example.org/fhir/CodeSystem/test";
  private static final String TERM = SYSTEM + "#a";
  private static final String PIN = "1".repeat(64);

  @TempDir Path directory;

  @Test
  void exchangeKeepsTheFhirCanonicalWhenTheGenericRegistryUsesOtherIdentifiers() throws Exception
  {
    try (var resolver = new CatalogFhirCodeSystemResolver(localCatalog())) {
      for (var pair : List.of(List.of("icd-10", "ICD10"), List.of("icd-10-cm", "ICD10CM"),
          List.of("cvx", "CVX"), List.of("ndc", "NDC"))) {
        String canonical = "http://hl7.org/fhir/sid/" + pair.getFirst();
        var answer = resolver.resolveBatch(BatchRequest.ofFhirToCedar(
            List.of(new FhirToCedarQuery(canonical, null, null)))).fhirToCedarOrEmpty().getFirst();
        assertEquals("resolvedUnheld", answer.status());
        assertEquals(pair.getLast(), answer.sourceAcronym());
        assertEquals(canonical, answer.canonicalSystem());
        assertEquals("curated", answer.tier());
      }
    }
  }

  private Path localCatalog() throws Exception
  {
    Path catalog = directory.resolve("catalog.sqlite");
    Path snapshot = directory.resolve("codes.sqlite");
    try (var store = SnapshotStore.openFile(snapshot.toString())) {
      store.initSchema();
      store.addConcept(TERM, "Alpha");
      store.addNotations(List.of(new SnapshotStore.NotationRow(TERM, "skos:notation", "a")));
      store.materialize();
    }
    try (var store = CatalogStore.openFile(catalog.toString())) {
      store.initSchema();
      store.upsertOntology(new CatalogStore.OntologyInfo("fhir", "test", "Test", SYSTEM, "FHIR"));
      store.setOntologyIri("fhir", "test", SYSTEM, null);
      store.addSnapshot(new CatalogStore.SnapshotInfo(PIN, "test", "2.0.0", "2026-05-01",
          "2026-05-01T00:00:00Z", "FHIR", "subsumption", 1, 0, snapshot.getFileName().toString(),
          "test-hash", "open", "fhir"));
      store.recordSnapshotIdentity("fhir", "test", PIN, new CatalogStore.SnapshotIdentity("Test", SYSTEM, null));
      store.setTag("fhir", "test", CatalogStore.TAG_LATEST, PIN);
    }
    return catalog;
  }

  @Test
  void everyCuratedCanonicalAndAliasRoundTripsThroughTheLocalCatalog() throws Exception
  {
    try (var resolver = new CatalogFhirCodeSystemResolver(localCatalog())) {
      var registry = FhirCodeSystemRegistry.defaultRegistry();
      for (var entry : registry.entries()) {
        var queries = new ArrayList<FhirToCedarQuery>();
        queries.add(new FhirToCedarQuery(entry.canonicalSystem(), null, null));
        for (String alias : entry.aliases()) {
          queries.add(new FhirToCedarQuery(alias, null, null));
        }
        var response = resolver.resolveBatch(BatchRequest.ofFhirToCedar(queries));
        assertEquals(registry.registryVersion(), response.registryVersion());
        assertEquals(queries.size(), response.fhirToCedarOrEmpty().size());
        for (var answer : response.fhirToCedarOrEmpty()) {
          assertEquals("resolvedUnheld", answer.status(), answer::toString);
          assertNull(answer.version());
          assertNull(answer.codeMapping());
          assertEquals(entry.canonicalSystem(), answer.canonicalSystem());
          assertEquals(entry.sourceSystem(), answer.sourceSystem());
          assertEquals(entry.sourceAcronym(), answer.sourceAcronym());
          assertEquals(entry.sourceIri(), answer.sourceIri());
        }

        var reverse = new CedarToFhirQuery(entry.sourceSystem(), entry.sourceAcronym(), entry.sourceIri(), null, null);
        var exported = resolver.resolveBatch(BatchRequest.ofCedarToFhir(List.of(reverse))).cedarToFhirOrEmpty().getFirst();
        assertEquals("resolved", exported.status(), exported::toString);
        assertEquals(entry.canonicalSystem(), exported.canonicalSystem());
        assertNull(exported.version());
      }
    }
  }

  @Test
  void exportUsesThePublishersVersionFormat()
  {
    assertEquals("2.81", CatalogFhirCodeSystemResolver.publisherVersion("loinc", "281"));
    assertEquals("2025-05-06", CatalogFhirCodeSystemResolver.publisherVersion("oboDate", "releases/2025-05-06"));
    assertEquals("v2025", CatalogFhirCodeSystemResolver.publisherVersion("oboDate", "v2025"));
    assertEquals("281", CatalogFhirCodeSystemResolver.publisherVersion("exact", "281"));
    assertNull(CatalogFhirCodeSystemResolver.publisherVersion("exact", " "));
  }

  @Test
  void exportRefusesConflictingSourcesAndMissingReleaseFiles() throws Exception
  {
    Path catalog = localCatalog();
    Files.delete(directory.resolve("codes.sqlite"));
    try (var resolver = new CatalogFhirCodeSystemResolver(catalog)) {
      var answers = resolver.resolveBatch(BatchRequest.ofCedarToFhir(List.of(
          new CedarToFhirQuery("fhir", "unknown", null, null, null),
          new CedarToFhirQuery("fhir", "test", SYSTEM + "-other", PIN, TERM),
          new CedarToFhirQuery("fhir", "test", SYSTEM, PIN, TERM)))).cedarToFhirOrEmpty();
      assertEquals("unknownSource", answers.get(0).reason());
      assertEquals("sourceIdentityConflict", answers.get(1).reason());
      assertEquals("snapshotUnavailable", answers.get(2).reason());
      answers.forEach(answer -> assertNull(answer.code()));
    }
    assertFalse(Files.exists(directory.resolve("codes.sqlite")));
  }

  @Test
  void exportHonorsTheExactReleaseAndCodeMapping() throws Exception
  {
    try (var resolver = new CatalogFhirCodeSystemResolver(localCatalog())) {
      var query = new FhirToCedarQuery(SYSTEM + "|2.0.0", null, "a");
      var answer = resolver.resolveBatch(BatchRequest.ofFhirToCedar(List.of(query))).fhirToCedarOrEmpty().getFirst();
      assertEquals("resolved", answer.status(), answer::toString);
      var mapping = answer.codeMapping();
      assertNotNull(mapping);
      assertEquals(PIN, mapping.path("release").asText());
      var exported = resolver.resolveBatch(BatchRequest.ofCedarToFhir(List.of(
          new CedarToFhirQuery("fhir", "test", SYSTEM, PIN, TERM, mapping),
          new CedarToFhirQuery("fhir", "test", SYSTEM, "2".repeat(64), TERM),
          new CedarToFhirQuery("fhir", "test", SYSTEM, PIN, TERM, TextNode.valueOf("0".repeat(64))),
          new CedarToFhirQuery("fhir", "test", SYSTEM, PIN, TERM,
              new ObjectMapper().createObjectNode().put("id", "0".repeat(64)))))).cedarToFhirOrEmpty();
      var exact = exported.getFirst();
      assertEquals("resolved", exact.status(), exact::toString);
      assertEquals("2.0.0", exact.version());
      assertEquals("a", exact.code());
      assertEquals(Boolean.TRUE, exact.codeFromNotation());
      assertEquals(mapping, exact.codeMapping());
      assertEquals("versionNotHeld", exported.get(1).reason());
      assertNull(exported.get(1).code());
      assertEquals("codeMappingUnavailable", exported.get(2).reason());
      assertNull(exported.get(2).code());
      assertEquals("invalidCodeMapping", exported.get(3).reason());
      assertNull(exported.get(3).code());
    }
  }

  @Test
  void resolvesBothDirectionsAndNeverSubstitutesLatestForAnAbsentVersion() throws Exception
  {
    var catalog = localCatalog();
    byte[] original = Files.readAllBytes(catalog);
    try (var resolver = new CatalogFhirCodeSystemResolver(catalog)) {
      var response = resolver.resolveBatch(new BatchRequest(List.of(
          new FhirToCedarQuery(SYSTEM, "2.0.0", "a"),
          new FhirToCedarQuery(SYSTEM, null, null),
          new FhirToCedarQuery(SYSTEM, "1.0.0", "a"),
          new FhirToCedarQuery(SYSTEM, null, "absent")),
          List.of(new CedarToFhirQuery("fhir", "test", SYSTEM, PIN, TERM))));
      var answers = response.fhirToCedarOrEmpty();
      assertEquals(4, answers.size());
      assertEquals("resolved", answers.getFirst().status(), answers::toString);
      assertEquals(TERM, answers.getFirst().termIri());
      assertEquals("Alpha", answers.getFirst().termLabel());
      assertEquals(PIN, answers.getFirst().version().id());
      assertEquals("fhir", answers.get(1).sourceSystem());
      assertEquals(PIN, answers.get(1).version().id());
      assertEquals("versionNotHeld", answers.get(2).reason());
      assertNull(answers.get(2).version());
      assertEquals("codeNotFoundInRelease", answers.get(3).reason());
      var reverse = response.cedarToFhirOrEmpty().getFirst();
      assertEquals(SYSTEM, reverse.canonicalSystem());
      assertEquals("a", reverse.code());
      var large = Collections.nCopies(205, new FhirToCedarQuery(SYSTEM, null, null));
      assertEquals(205, resolver.resolveBatch(BatchRequest.ofFhirToCedar(large)).fhirToCedarOrEmpty().size());
      assertThrows(IllegalArgumentException.class,
          () -> resolver.resolveBatch(BatchRequest.ofFhirToCedar(large, true)));
    }
    assertArrayEquals(original, Files.readAllBytes(catalog));
  }

  @Test
  void offlineDirectoryImportUsesTheCatalogWithoutAService() throws Exception
  {
    var catalog = localCatalog();
    var source = directory.resolve("ValueSet-test.json");
    Files.writeString(source, """
        {"resourceType":"ValueSet","id":"test","url":"https://example.org/ValueSet/test",
         "name":"Test","version":"1.0.0","status":"active",
         "compose":{"include":[{"system":"https://example.org/fhir/CodeSystem/test","version":"2.0.0"}]}}
        """);
    var config = FhirValueSetDirectoryImporter.parseArgs(new String[] {
        "--offline", "--source", source.toString(), "--catalog", catalog.toString(),
        "--work-dir", directory.resolve("output").toString() });
    var run = FhirValueSetDirectoryImporter.run(config);
    assertEquals(1, run.eligible(), run::toString);
    assertTrue(run.entries().getFirst().report().codeMappings().isEmpty(),
        "a whole system has no per-code mapping to report");
    assertEquals(0, run.createdCount());
    assertEquals(0, run.unsupportedCount());
    assertThrows(IllegalArgumentException.class, () -> FhirValueSetDirectoryImporter.parseArgs(new String[] {
        "--offline", "--source", source.toString(), "--work-dir", directory.toString(),
        "--catalog", catalog.toString(), "--fixture-resolver", "fixtures.json" }));
    assertThrows(IllegalArgumentException.class, () -> FhirValueSetDirectoryImporter.parseArgs(new String[] {
        "--offline", "--source", source.toString(), "--work-dir", directory.toString() }));
  }

  @Test
  void missingCatalogIsNeverCreated()
  {
    Path missing = directory.resolve("missing.sqlite");
    assertThrows(IOException.class, () -> new CatalogFhirCodeSystemResolver(missing));
    assertFalse(Files.exists(missing));
  }
}
