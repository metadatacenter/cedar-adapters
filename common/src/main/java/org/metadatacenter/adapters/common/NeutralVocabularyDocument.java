package org.metadatacenter.adapters.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Root document model for {@code CEDAR-VOCAB-JSON} v1.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NeutralVocabularyDocument(
    String format,
    int schemaVersion,
    @Nullable String sourceSystem,
    @Nullable String backend,
    String acronym,
    String ontologyIri,
    String title,
    @Nullable String version,
    @Nullable String releasedAt,
    String relationType,
    boolean hashAllNames,
    @Nullable Boolean codeCaseSensitive,
    @Nullable String viewingRestriction,
    @Nullable String license,
    @Nullable NeutralVocabularyPresentation presentation,
    @Nullable NeutralVocabularyProvenance provenance,
    List<NeutralVocabularyConcept> classes,
    List<NeutralVocabularyEdge> edges,
    List<String> roots) {

  public NeutralVocabularyDocument {
    classes = classes == null ? List.of() : List.copyOf(classes);
    edges = edges == null ? List.of() : List.copyOf(edges);
    roots = roots == null ? List.of() : List.copyOf(roots);
  }

  public static Builder builder(String acronym, String ontologyIri, String title, String relationType) {
    return new Builder(acronym, ontologyIri, title, relationType);
  }

  public static final class Builder {
    private @Nullable String sourceSystem = NeutralVocabularyFormat.DEFAULT_SOURCE_SYSTEM;
    private @Nullable String backend = NeutralVocabularyFormat.DEFAULT_BACKEND;
    private final String acronym;
    private final String ontologyIri;
    private final String title;
    private @Nullable String version;
    private @Nullable String releasedAt;
    private final String relationType;
    private boolean hashAllNames;
    private @Nullable Boolean codeCaseSensitive;
    private @Nullable String viewingRestriction = NeutralVocabularyFormat.DEFAULT_VIEWING_RESTRICTION;
    private @Nullable String license;
    private @Nullable NeutralVocabularyPresentation presentation;
    private @Nullable NeutralVocabularyProvenance provenance;
    private final List<NeutralVocabularyConcept> classes = new ArrayList<>();
    private final List<NeutralVocabularyEdge> edges = new ArrayList<>();
    private final List<String> roots = new ArrayList<>();

    private Builder(String acronym, String ontologyIri, String title, String relationType) {
      this.acronym = acronym;
      this.ontologyIri = ontologyIri;
      this.title = title;
      this.relationType = relationType;
    }

    public Builder sourceSystem(@Nullable String sourceSystem) {
      this.sourceSystem = sourceSystem;
      return this;
    }

    public Builder backend(@Nullable String backend) {
      this.backend = backend;
      return this;
    }

    public Builder version(@Nullable String version) {
      this.version = version;
      return this;
    }

    public Builder releasedAt(@Nullable String releasedAt) {
      this.releasedAt = releasedAt;
      return this;
    }

    public Builder hashAllNames(boolean hashAllNames) {
      this.hashAllNames = hashAllNames;
      return this;
    }

    public Builder codeCaseSensitive(@Nullable Boolean codeCaseSensitive) {
      this.codeCaseSensitive = codeCaseSensitive;
      return this;
    }

    public Builder viewingRestriction(@Nullable String viewingRestriction) {
      this.viewingRestriction = viewingRestriction;
      return this;
    }

    public Builder license(@Nullable String license) {
      this.license = license;
      return this;
    }

    public Builder presentation(@Nullable NeutralVocabularyPresentation presentation) {
      this.presentation = presentation;
      return this;
    }

    public Builder provenance(@Nullable NeutralVocabularyProvenance provenance) {
      this.provenance = provenance;
      return this;
    }

    public Builder addConcept(NeutralVocabularyConcept concept) {
      this.classes.add(concept);
      return this;
    }

    public Builder addConcepts(List<NeutralVocabularyConcept> concepts) {
      this.classes.addAll(concepts);
      return this;
    }

    public Builder addEdge(NeutralVocabularyEdge edge) {
      this.edges.add(edge);
      return this;
    }

    public Builder addEdges(List<NeutralVocabularyEdge> edges) {
      this.edges.addAll(edges);
      return this;
    }

    public Builder addRoot(String rootIri) {
      this.roots.add(rootIri);
      return this;
    }

    public Builder addRoots(List<String> rootIris) {
      this.roots.addAll(rootIris);
      return this;
    }

    public NeutralVocabularyDocument build() {
      return new NeutralVocabularyDocument(
          NeutralVocabularyFormat.FORMAT,
          NeutralVocabularyFormat.SCHEMA_VERSION,
          sourceSystem,
          backend,
          acronym,
          ontologyIri,
          title,
          version,
          releasedAt,
          relationType,
          hashAllNames,
          codeCaseSensitive,
          viewingRestriction,
          license,
          presentation,
          provenance,
          classes,
          edges,
          roots);
    }
  }
}
