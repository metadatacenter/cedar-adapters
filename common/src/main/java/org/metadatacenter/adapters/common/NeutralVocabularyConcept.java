package org.metadatacenter.adapters.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * One concept (class or enumerated member) in a {@code CEDAR-VOCAB-JSON} v1 document.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NeutralVocabularyConcept(
    String iri,
    String prefLabel,
    boolean obsolete,
    @Nullable String replacedBy,
    List<LocalizedText> labels,
    List<LocalizedText> synonyms,
    List<LocalizedText> definitions,
    List<Notation> notations) {

  public NeutralVocabularyConcept {
    labels = labels == null ? List.of() : List.copyOf(labels);
    synonyms = synonyms == null ? List.of() : List.copyOf(synonyms);
    definitions = definitions == null ? List.of() : List.copyOf(definitions);
    notations = notations == null ? List.of() : List.copyOf(notations);
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record LocalizedText(
      String value,
      @Nullable String lang,
      @Nullable String property) {

    public LocalizedText(String value) {
      this(value, null, null);
    }

    public LocalizedText(String value, @Nullable String lang) {
      this(value, lang, null);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Notation(
      String value,
      @Nullable String property) {

    public Notation(String value) {
      this(value, null);
    }
  }

  public static Builder builder(String iri, String prefLabel) {
    return new Builder(iri, prefLabel);
  }

  public static final class Builder {
    private final String iri;
    private final String prefLabel;
    private boolean obsolete;
    private @Nullable String replacedBy;
    private final List<LocalizedText> labels = new ArrayList<>();
    private final List<LocalizedText> synonyms = new ArrayList<>();
    private final List<LocalizedText> definitions = new ArrayList<>();
    private final List<Notation> notations = new ArrayList<>();

    private Builder(String iri, String prefLabel) {
      this.iri = iri;
      this.prefLabel = prefLabel;
    }

    public Builder obsolete(boolean obsolete) {
      this.obsolete = obsolete;
      return this;
    }

    public Builder replacedBy(@Nullable String replacedBy) {
      this.replacedBy = replacedBy;
      return this;
    }

    public Builder addLabel(String value, @Nullable String lang, @Nullable String property) {
      labels.add(new LocalizedText(value, lang, property));
      return this;
    }

    public Builder addSynonym(String value, @Nullable String lang, @Nullable String property) {
      synonyms.add(new LocalizedText(value, lang, property));
      return this;
    }

    public Builder addSynonym(String value) {
      synonyms.add(new LocalizedText(value, null, null));
      return this;
    }

    public Builder addDefinition(String value, @Nullable String lang, @Nullable String property) {
      definitions.add(new LocalizedText(value, lang, property));
      return this;
    }

    public Builder addDefinition(String value) {
      definitions.add(new LocalizedText(value, null, null));
      return this;
    }

    public Builder addNotation(String value, @Nullable String property) {
      notations.add(new Notation(value, property));
      return this;
    }

    public Builder addNotation(String value) {
      notations.add(new Notation(value, null));
      return this;
    }

    public NeutralVocabularyConcept build() {
      return new NeutralVocabularyConcept(
          iri, prefLabel, obsolete, replacedBy, labels, synonyms, definitions, notations);
    }
  }
}
