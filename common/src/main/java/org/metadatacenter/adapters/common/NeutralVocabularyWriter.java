package org.metadatacenter.adapters.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Deterministically validates and serializes {@link NeutralVocabularyDocument} instances to
 * {@code CEDAR-VOCAB-JSON} v1.
 */
public final class NeutralVocabularyWriter {

  private static final ObjectMapper JSON = new ObjectMapper()
      .enable(SerializationFeature.INDENT_OUTPUT);

  private NeutralVocabularyWriter() {}

  /** Canonicalizes ordering of classes, edges, auxiliary literals, and roots for deterministic output. */
  public static NeutralVocabularyDocument canonicalize(NeutralVocabularyDocument document) {
    NeutralVocabularyValidator.validate(document);

    List<NeutralVocabularyConcept> sortedClasses = document.classes().stream()
        .map(c -> new NeutralVocabularyConcept(
            c.iri(),
            c.prefLabel(),
            c.obsolete(),
            c.replacedBy(),
            sortLocalized(c.labels()),
            sortLocalized(c.synonyms()),
            sortLocalized(c.definitions()),
            sortNotations(c.notations())))
        .sorted(Comparator.comparing(NeutralVocabularyConcept::iri))
        .toList();

    List<NeutralVocabularyEdge> sortedEdges = document.edges().stream()
        .sorted(Comparator.comparing(NeutralVocabularyEdge::child)
            .thenComparing(NeutralVocabularyEdge::parent))
        .toList();

    List<String> sortedRoots = document.roots().stream()
        .sorted(Comparator.naturalOrder())
        .toList();

    return new NeutralVocabularyDocument(
        document.format(),
        document.schemaVersion(),
        document.sourceSystem(),
        document.backend(),
        document.acronym(),
        document.ontologyIri(),
        document.title(),
        document.version(),
        document.releasedAt(),
        document.relationType(),
        document.hashAllNames(),
        document.codeCaseSensitive(),
        document.viewingRestriction(),
        document.license(),
        document.presentation(),
        document.provenance(),
        sortedClasses,
        sortedEdges,
        sortedRoots);
  }

  public static String toJson(NeutralVocabularyDocument document) throws IOException {
    return JSON.writeValueAsString(canonicalize(document));
  }

  public static byte[] toJsonBytes(NeutralVocabularyDocument document) throws IOException {
    return JSON.writeValueAsBytes(canonicalize(document));
  }

  public static Path write(NeutralVocabularyDocument document, Path outputFile) throws IOException {
    Objects.requireNonNull(outputFile, "outputFile");
    NeutralVocabularyDocument canonical = canonicalize(document);
    Path parent = outputFile.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    JSON.writeValue(outputFile.toFile(), canonical);
    return outputFile;
  }

  private static List<NeutralVocabularyConcept.LocalizedText> sortLocalized(
      List<NeutralVocabularyConcept.LocalizedText> items) {
    return items.stream()
        .distinct()
        .sorted(Comparator.comparing((NeutralVocabularyConcept.LocalizedText t) -> nullSafe(t.property()))
            .thenComparing(t -> nullSafe(t.lang()))
            .thenComparing(NeutralVocabularyConcept.LocalizedText::value))
        .toList();
  }

  private static List<NeutralVocabularyConcept.Notation> sortNotations(
      List<NeutralVocabularyConcept.Notation> items) {
    return items.stream()
        .distinct()
        .sorted(Comparator.comparing((NeutralVocabularyConcept.Notation n) -> nullSafe(n.property()))
            .thenComparing(NeutralVocabularyConcept.Notation::value))
        .toList();
  }

  private static String nullSafe(@Nullable String s) {
    return s == null ? "" : s;
  }
}
