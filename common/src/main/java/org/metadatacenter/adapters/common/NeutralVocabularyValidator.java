package org.metadatacenter.adapters.common;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Validates {@link NeutralVocabularyDocument} instances against the exact
 * {@code CEDAR-VOCAB-JSON} v1 schema expected by {@code cedar-terminology-server-ingest}.
 */
public final class NeutralVocabularyValidator {

  private NeutralVocabularyValidator() {}

  public static void validate(@Nullable NeutralVocabularyDocument document) {
    List<String> errors = validateErrors(document);
    if (!errors.isEmpty()) {
      throw new IllegalArgumentException(
          "Invalid " + NeutralVocabularyFormat.FORMAT + " v" + NeutralVocabularyFormat.SCHEMA_VERSION
              + " document: " + String.join("; ", errors));
    }
  }

  public static List<String> validateErrors(@Nullable NeutralVocabularyDocument doc) {
    List<String> errors = new ArrayList<>();
    if (doc == null) {
      errors.add("document must not be null");
      return errors;
    }
    if (!NeutralVocabularyFormat.FORMAT.equals(doc.format())) {
      errors.add("format must equal '" + NeutralVocabularyFormat.FORMAT + "'");
    }
    if (doc.schemaVersion() != NeutralVocabularyFormat.SCHEMA_VERSION) {
      errors.add("schemaVersion must equal " + NeutralVocabularyFormat.SCHEMA_VERSION);
    }
    if (!NeutralVocabularyFormat.isValidIri(doc.ontologyIri())) {
      errors.add("ontologyIri must be a valid absolute IRI");
    }
    if (isBlank(doc.title())) {
      errors.add("title is required and must be non-blank");
    }
    if (isBlank(doc.acronym()) || !NeutralVocabularyFormat.ACRONYM_PATTERN.matcher(doc.acronym()).matches()) {
      errors.add("acronym is required and must match " + NeutralVocabularyFormat.ACRONYM_PATTERN.pattern());
    }
    if (isBlank(doc.relationType()) || !NeutralVocabularyFormat.VALID_RELATION_TYPES.contains(doc.relationType())) {
      errors.add("relationType must be one of " + NeutralVocabularyFormat.VALID_RELATION_TYPES);
    }

    Set<String> classIris = new HashSet<>();
    if (doc.classes().isEmpty()) {
      errors.add("classes must be non-empty");
    } else {
      for (int i = 0; i < doc.classes().size(); i++) {
        NeutralVocabularyConcept concept = doc.classes().get(i);
        String prefix = "classes[" + i + "]";
        if (concept == null) {
          errors.add(prefix + " must not be null");
          continue;
        }
        if (!NeutralVocabularyFormat.isValidIri(concept.iri())) {
          errors.add(prefix + ".iri must be a valid absolute IRI");
        } else if (!classIris.add(concept.iri())) {
          errors.add(prefix + ".iri duplicates concept IRI: " + concept.iri());
        }
        if (isBlank(concept.prefLabel())) {
          errors.add(prefix + ".prefLabel is required and must be non-blank");
        }
        if (concept.replacedBy() != null && !NeutralVocabularyFormat.isValidIri(concept.replacedBy())) {
          errors.add(prefix + ".replacedBy must be a valid absolute IRI when present");
        }
        validateLocalized(concept.labels(), prefix + ".labels", errors);
        validateLocalized(concept.synonyms(), prefix + ".synonyms", errors);
        validateLocalized(concept.definitions(), prefix + ".definitions", errors);
        for (int n = 0; n < concept.notations().size(); n++) {
          NeutralVocabularyConcept.Notation notation = concept.notations().get(n);
          if (notation == null || isBlank(notation.value())) {
            errors.add(prefix + ".notations[" + n + "].value is required and must be non-blank");
          } else if (notation.property() != null && notation.property().isBlank()) {
            errors.add(prefix + ".notations[" + n + "].property must be non-blank when present");
          }
        }
      }
    }

    Set<String> seenEdges = new HashSet<>();
    for (int i = 0; i < doc.edges().size(); i++) {
      NeutralVocabularyEdge edge = doc.edges().get(i);
      String prefix = "edges[" + i + "]";
      if (edge == null) {
        errors.add(prefix + " must not be null");
        continue;
      }
      if (!NeutralVocabularyFormat.isValidIri(edge.child())) {
        errors.add(prefix + ".child must be a valid absolute IRI");
      } else if (!classIris.isEmpty() && !classIris.contains(edge.child())) {
        errors.add(prefix + ".child references unknown class IRI: " + edge.child());
      }
      if (!NeutralVocabularyFormat.isValidIri(edge.parent())) {
        errors.add(prefix + ".parent must be a valid absolute IRI");
      } else if (!classIris.isEmpty() && !classIris.contains(edge.parent())) {
        errors.add(prefix + ".parent references unknown class IRI: " + edge.parent());
      }
      if (edge.child() != null && edge.parent() != null) {
        if (edge.child().equals(edge.parent())) {
          errors.add(prefix + " must not be a self-loop on " + edge.child());
        } else if (!seenEdges.add(edge.child() + "\u0000" + edge.parent())) {
          errors.add(prefix + " duplicates edge (" + edge.child() + " -> " + edge.parent() + ")");
        }
      }
      if (edge.relationType() != null && !NeutralVocabularyFormat.VALID_RELATION_TYPES.contains(edge.relationType())) {
        errors.add(prefix + ".relationType must be one of " + NeutralVocabularyFormat.VALID_RELATION_TYPES);
      }
      if (edge.predicate() != null && edge.predicate().isBlank()) {
        errors.add(prefix + ".predicate must be non-blank when present");
      }
    }

    Set<String> seenRoots = new HashSet<>();
    for (int i = 0; i < doc.roots().size(); i++) {
      String root = doc.roots().get(i);
      if (!NeutralVocabularyFormat.isValidIri(root)) {
        errors.add("roots[" + i + "] must be a valid absolute IRI");
      } else if (!classIris.isEmpty() && !classIris.contains(root)) {
        errors.add("roots[" + i + "] references unknown class IRI: " + root);
      } else if (!seenRoots.add(root)) {
        errors.add("roots[" + i + "] duplicates root IRI: " + root);
      }
    }

    return errors;
  }

  private static void validateLocalized(List<NeutralVocabularyConcept.LocalizedText> entries,
                                        String path, List<String> errors) {
    for (int i = 0; i < entries.size(); i++) {
      NeutralVocabularyConcept.LocalizedText item = entries.get(i);
      if (item == null || isBlank(item.value())) {
        errors.add(path + "[" + i + "].value is required and must be non-blank");
      } else if (item.property() != null && item.property().isBlank()) {
        errors.add(path + "[" + i + "].property must be non-blank when present");
      }
    }
  }

  private static boolean isBlank(@Nullable String value) {
    return value == null || value.isBlank();
  }
}
