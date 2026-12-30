package org.metadatacenter.adapters.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Upstream extraction provenance carried inside a {@code CEDAR-VOCAB-JSON} v1 document.
 * Excluded from snapshot content identity so re-running an adapter at a later timestamp produces
 * the same content-hashed {@code version_id}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NeutralVocabularyProvenance(
    @Nullable String adapter,
    @Nullable String adapterVersion,
    @Nullable String retrievedAt,
    @Nullable String sourceUrl,
    @Nullable String rawArchiveSha256,
    @Nullable String upstreamFormat,
    Map<String, String> metadata) {

  public NeutralVocabularyProvenance {
    metadata = metadata == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    private @Nullable String adapter;
    private @Nullable String adapterVersion;
    private @Nullable String retrievedAt;
    private @Nullable String sourceUrl;
    private @Nullable String rawArchiveSha256;
    private @Nullable String upstreamFormat;
    private final Map<String, String> metadata = new LinkedHashMap<>();

    public Builder adapter(@Nullable String adapter) {
      this.adapter = adapter;
      return this;
    }

    public Builder adapterVersion(@Nullable String adapterVersion) {
      this.adapterVersion = adapterVersion;
      return this;
    }

    public Builder retrievedAt(@Nullable String retrievedAt) {
      this.retrievedAt = retrievedAt;
      return this;
    }

    public Builder sourceUrl(@Nullable String sourceUrl) {
      this.sourceUrl = sourceUrl;
      return this;
    }

    public Builder rawArchiveSha256(@Nullable String rawArchiveSha256) {
      this.rawArchiveSha256 = rawArchiveSha256;
      return this;
    }

    public Builder upstreamFormat(@Nullable String upstreamFormat) {
      this.upstreamFormat = upstreamFormat;
      return this;
    }

    public Builder putMetadata(String key, String value) {
      this.metadata.put(key, value);
      return this;
    }

    public Builder metadata(Map<String, String> metadata) {
      this.metadata.putAll(metadata);
      return this;
    }

    public NeutralVocabularyProvenance build() {
      return new NeutralVocabularyProvenance(
          adapter, adapterVersion, retrievedAt, sourceUrl, rawArchiveSha256, upstreamFormat, metadata);
    }
  }
}
