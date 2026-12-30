package org.metadatacenter.adapters.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Adapter-owned public link templates attached to a neutral vocabulary (excluded from snapshot
 * content identity).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NeutralVocabularyPresentation(
    @Nullable String sourceSystem,
    @Nullable String authorityLabel,
    Map<String, LinkPattern> links,
    Map<String, LinkPattern> resourceLinks) {

  public NeutralVocabularyPresentation {
    links = links == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(links));
    resourceLinks = resourceLinks == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(resourceLinks));
  }

  public record LinkPattern(@Nullable String landingPage, @Nullable String icon) {}
}
