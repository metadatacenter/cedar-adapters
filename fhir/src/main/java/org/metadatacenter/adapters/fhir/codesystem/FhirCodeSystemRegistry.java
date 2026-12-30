package org.metadatacenter.adapters.fhir.codesystem;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Offline, versioned FHIR CodeSystem registry mapping canonical FHIR system URIs and OID/URI
 * aliases to CEDAR {@code (sourceSystem, sourceAcronym, sourceIri, iriPrefix)} coordinates.
 */
public final class FhirCodeSystemRegistry {

  public static final String RESOURCE_PATH = "/org/metadatacenter/adapters/fhir/codesystem/registry.json";
  private static final ObjectMapper JSON = new ObjectMapper();

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Entry(
      String canonicalSystem,
      List<String> aliases,
      String name,
      String authority,
      String sourceSystem,
      String sourceAcronym,
      @Nullable String sourceIri,
      String iriPrefix,
      String codeStyle,
      String versionStyle) {

    public Entry {
      aliases = aliases == null ? List.of() : List.copyOf(aliases);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  private record RegistryFile(String registryVersion, List<Entry> entries) {}

  private static final FhirCodeSystemRegistry DEFAULT = loadDefault();

  private final String registryVersion;
  private final List<Entry> entries;
  private final Map<String, Entry> bySystemUri;
  private final Map<String, Entry> bySourceKey;

  private FhirCodeSystemRegistry(String registryVersion, List<Entry> entries) {
    this.registryVersion = registryVersion;
    this.entries = List.copyOf(entries);
    Map<String, Entry> sysMap = new LinkedHashMap<>();
    Map<String, Entry> keyMap = new LinkedHashMap<>();
    for (Entry entry : entries) {
      sysMap.put(normalizeUri(entry.canonicalSystem()), entry);
      for (String alias : entry.aliases()) {
        sysMap.put(normalizeUri(alias), entry);
      }
      keyMap.put(sourceKey(entry.sourceSystem(), entry.sourceAcronym()), entry);
    }
    this.bySystemUri = Collections.unmodifiableMap(sysMap);
    this.bySourceKey = Collections.unmodifiableMap(keyMap);
  }

  public static FhirCodeSystemRegistry defaultRegistry() {
    return DEFAULT;
  }

  public String registryVersion() {
    return registryVersion;
  }

  public List<Entry> entries() {
    return entries;
  }

  public Optional<Entry> lookupBySystemUri(@Nullable String systemUri) {
    if (systemUri == null || systemUri.isBlank()) {
      return Optional.empty();
    }
    return Optional.ofNullable(bySystemUri.get(normalizeUri(systemUri)));
  }

  public Optional<Entry> lookupBySource(String sourceSystem, String sourceAcronym) {
    return Optional.ofNullable(bySourceKey.get(sourceKey(sourceSystem, sourceAcronym)));
  }

  private static String normalizeUri(String uri) {
    return FhirCanonical.splitUrl(uri).system().trim().toLowerCase(Locale.ROOT);
  }

  private static String sourceKey(String sourceSystem, String sourceAcronym) {
    return sourceSystem.trim().toLowerCase(Locale.ROOT) + ":" + sourceAcronym.trim();
  }

  private static FhirCodeSystemRegistry loadDefault() {
    try (InputStream in = FhirCodeSystemRegistry.class.getResourceAsStream(RESOURCE_PATH)) {
      if (in == null) {
        throw new IllegalStateException("Missing classpath resource " + RESOURCE_PATH);
      }
      RegistryFile file = JSON.readValue(in, RegistryFile.class);
      return new FhirCodeSystemRegistry(file.registryVersion(), file.entries());
    } catch (IOException e) {
      throw new IllegalStateException("Failed to load " + RESOURCE_PATH, e);
    }
  }
}
