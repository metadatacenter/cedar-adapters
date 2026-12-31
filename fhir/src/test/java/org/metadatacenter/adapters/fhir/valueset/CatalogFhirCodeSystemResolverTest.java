package org.metadatacenter.adapters.fhir.valueset;

import com.fasterxml.jackson.databind.ObjectMapper;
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
  void exchangeAndCodeSystemConversionUseTheSameCanonicalUrisAndAliases() throws Exception
  {
    var json = new ObjectMapper();
    try (var adapter = getClass().getResourceAsStream(FhirCodeSystemRegistry.RESOURCE_PATH);
         var reader = getClass().getResourceAsStream("/org/metadatacenter/terms/codesystem/registry.json")) {
      assertNotNull(adapter);
      assertNotNull(reader);
      assertEquals(json.readTree(adapter), json.readTree(reader));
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
