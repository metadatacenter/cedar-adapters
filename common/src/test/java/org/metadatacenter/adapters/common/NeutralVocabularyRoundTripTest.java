package org.metadatacenter.adapters.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NeutralVocabularyRoundTripTest {

  @TempDir Path dir;

  private NeutralVocabularyDocument sampleDocument() {
    String base = "https://example.org/vocabs/sample";
    return NeutralVocabularyDocument.builder("SAMPLE", base, "Sample Vocabulary", NeutralVocabularyFormat.RELATION_SUBSUMPTION)
        .sourceSystem("example")
        .backend("example-adapter")
        .version("1.2.3")
        .releasedAt("2026-06-01")
        .hashAllNames(false)
        .codeCaseSensitive(true)
        .viewingRestriction("public")
        .license("CC0-1.0")
        .presentation(new NeutralVocabularyPresentation(
            "example",
            "Example Org",
            Map.of("class", new NeutralVocabularyPresentation.LinkPattern("{termIriRaw}", null)),
            Map.of()))
        .provenance(NeutralVocabularyProvenance.builder()
            .adapter("example-adapter")
            .adapterVersion("1.0.0")
            .retrievedAt("2026-12-30T17:00:00Z")
            .sourceUrl(base + "/download.json")
            .rawArchiveSha256("a".repeat(64))
            .upstreamFormat("EXAMPLE-JSON")
            .putMetadata("note", "fixture")
            .build())
        .addConcept(NeutralVocabularyConcept.builder(base + "#B", "Bravo")
            .addLabel("Bravo FR", "fr", "rdfs:label")
            .addSynonym("Beta", "en", "skos:altLabel")
            .addDefinition("Second concept", "en", "skos:definition")
            .addNotation("B", "skos:notation")
            .build())
        .addConcept(NeutralVocabularyConcept.builder(base + "#A", "Alpha")
            .addNotation("A")
            .build())
        .addConcept(NeutralVocabularyConcept.builder(base + "#Old", "Old Alpha")
            .obsolete(true)
            .replacedBy(base + "#A")
            .build())
        .addEdge(new NeutralVocabularyEdge(base + "#B", base + "#A", NeutralVocabularyFormat.RELATION_SUBSUMPTION))
        .addEdge(new NeutralVocabularyEdge(base + "#Old", base + "#A", NeutralVocabularyFormat.RELATION_SUBSUMPTION))
        .addRoot(base + "#A")
        .build();
  }

  @Test
  void writesCanonicallyAndRoundTripsDeterministically() throws Exception {
    NeutralVocabularyDocument doc = sampleDocument();
    Path out = dir.resolve("sample.vocab.json");
    NeutralVocabularyWriter.write(doc, out);

    NeutralVocabularyDocument reread = NeutralVocabularyReader.read(out);
    assertEquals(NeutralVocabularyFormat.FORMAT, reread.format());
    assertEquals(NeutralVocabularyFormat.SCHEMA_VERSION, reread.schemaVersion());
    assertEquals("SAMPLE", reread.acronym());
    assertEquals("example", reread.sourceSystem());
    assertEquals("1.2.3", reread.version());
    assertEquals(Boolean.TRUE, reread.codeCaseSensitive());
    assertEquals(3, reread.classes().size());
    // Concepts must be canonically sorted by IRI
    assertEquals(List.of(
            "https://example.org/vocabs/sample#A",
            "https://example.org/vocabs/sample#B",
            "https://example.org/vocabs/sample#Old"),
        reread.classes().stream().map(NeutralVocabularyConcept::iri).toList());

    // Serializing again yields identical bytes
    String first = Files.readString(out);
    String second = NeutralVocabularyWriter.toJson(reread);
    assertEquals(first, second);
    assertEquals(reread, NeutralVocabularyReader.read(second));
    assertEquals(reread, NeutralVocabularyReader.read(NeutralVocabularyWriter.toJsonBytes(reread)));
  }

  @Test
  void validatorCatchesSchemaViolations() {
    String base = "https://example.org/vocabs/bad";
    NeutralVocabularyDocument invalid = new NeutralVocabularyDocument(
        "WRONG", 2, null, null, "bad acronym!", "not-a-uri", "", null, null,
        "invalid-rel", false, null, null, null, null, null,
        List.of(),
        List.of(new NeutralVocabularyEdge("bad-child", "bad-parent", "bad-rel", "")),
        List.of("bad-root"));
    List<String> errors = NeutralVocabularyValidator.validateErrors(invalid);
    assertTrue(errors.size() >= 8, errors.toString());
    assertThrows(IllegalArgumentException.class, () -> NeutralVocabularyValidator.validate(invalid));

    // Self-loop and duplicate edge
    NeutralVocabularyDocument dupAndLoop = NeutralVocabularyDocument.builder("DUP", base, "Dup", NeutralVocabularyFormat.RELATION_MEMBERSHIP)
        .addConcept(NeutralVocabularyConcept.builder(base + "#A", "A").build())
        .addConcept(NeutralVocabularyConcept.builder(base + "#B", "B").build())
        .addEdge(new NeutralVocabularyEdge(base + "#A", base + "#A", NeutralVocabularyFormat.RELATION_MEMBERSHIP))
        .addEdge(new NeutralVocabularyEdge(base + "#B", base + "#A", NeutralVocabularyFormat.RELATION_MEMBERSHIP))
        .addEdge(new NeutralVocabularyEdge(base + "#B", base + "#A", NeutralVocabularyFormat.RELATION_MEMBERSHIP))
        .addRoot(base + "#Missing")
        .build();
    List<String> edgeErrors = NeutralVocabularyValidator.validateErrors(dupAndLoop);
    assertTrue(edgeErrors.stream().anyMatch(e -> e.contains("self-loop")), edgeErrors.toString());
    assertTrue(edgeErrors.stream().anyMatch(e -> e.contains("duplicates edge")), edgeErrors.toString());
    assertTrue(edgeErrors.stream().anyMatch(e -> e.contains("unknown class IRI")), edgeErrors.toString());
  }

  @Test
  void rawArchiveWriterProducesStableSha256() throws Exception {
    byte[] data = "{\"hello\":\"world\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    RawArchiveWriter.ArchivedPayload archived = RawArchiveWriter.writeContentAddressed(data, dir.resolve("raw"), "json");
    assertTrue(Files.isRegularFile(archived.file()));
    assertEquals(data.length, archived.byteSize());
    assertEquals(64, archived.sha256().length());
    assertEquals(archived.sha256(), RawArchiveWriter.sha256Hex(archived.file()));
    assertTrue(archived.file().getFileName().toString().endsWith(".json"));
  }
}
