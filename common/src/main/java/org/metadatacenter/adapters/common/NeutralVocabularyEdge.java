package org.metadatacenter.adapters.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.jspecify.annotations.Nullable;

/**
 * A directed edge in a {@code CEDAR-VOCAB-JSON} v1 vocabulary connecting {@code child} to
 * {@code parent} with relation semantics {@code subsumption} or {@code membership}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NeutralVocabularyEdge(
    String child,
    String parent,
    @Nullable String relationType,
    @Nullable String predicate) {

  public NeutralVocabularyEdge(String child, String parent, String relationType) {
    this(child, parent, relationType, NeutralVocabularyFormat.defaultPredicateFor(relationType));
  }
}
