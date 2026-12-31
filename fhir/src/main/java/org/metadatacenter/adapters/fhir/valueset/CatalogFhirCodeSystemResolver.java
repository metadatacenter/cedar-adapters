package org.metadatacenter.adapters.fhir.valueset;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.adapters.fhir.codesystem.FhirCanonical;
import org.metadatacenter.adapters.fhir.codesystem.FhirCodeSystemRegistry;
import org.metadatacenter.terms.codesystem.CodeMapping;
import org.metadatacenter.terms.codesystem.CodeResolver;
import org.metadatacenter.terms.codesystem.CodeSystemEntry;
import org.metadatacenter.terms.codesystem.CodeSystemRegistry;
import org.metadatacenter.terms.codesystem.CodeSystemVersionResolver;
import org.metadatacenter.terms.store.CatalogStore;
import org.metadatacenter.terms.store.SnapshotStore;
import org.metadatacenter.terms.store.SourceKey;
import org.metadatacenter.terms.store.UnversionedSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Bidirectional FHIR exchange against one read-only CEDAR catalog and its adjoining snapshots. */
public final class CatalogFhirCodeSystemResolver implements FhirCodeSystemResolver, AutoCloseable
{
  // An absent mapping must stay absent when binding optional JsonNode fields in an exchange answer.
  private static final ObjectMapper JSON = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);
  private final CatalogStore catalog;
  private final CodeSystemRegistry registry;

  public CatalogFhirCodeSystemResolver(Path path) throws IOException
  {
    if (!Files.isRegularFile(path)) {
      throw new IOException("Missing terminology catalog: " + path);
    }
    var fhir = FhirCodeSystemRegistry.defaultRegistry();
    var entries = fhir.entries().stream().map(e -> new CodeSystemEntry(e.canonicalSystem(), e.aliases(),
        e.name(), e.authority(), e.sourceSystem(), e.sourceAcronym(), e.sourceIri(), e.iriPrefix(), e.codeStyle(),
        e.versionStyle(), CodeSystemEntry.TIER_CURATED)).toList();
    try {
      catalog = CatalogStore.openForRead(path.toAbsolutePath().toString());
      registry = CodeSystemRegistry.withCatalog(catalog, fhir.registryVersion(), entries, "fhir");
    } catch (SQLException e) {
      throw new IOException("Cannot open terminology catalog: " + path, e);
    }
  }

  @Override
  public BatchResponse resolveBatch(BatchRequest request)
  {
    if (Boolean.TRUE.equals(request.verifyUnheldLive())) {
      throw new IllegalArgumentException("Live verification is unavailable with a local catalog.");
    }
    List<FhirToCedarAnswer> forward = new ArrayList<>();
    List<CedarToFhirAnswer> reverse = new ArrayList<>();
    try {
      if (request.fhirToCedar() != null) {
        for (var query : request.fhirToCedar()) forward.add(importCode(query));
      }
      if (request.cedarToFhir() != null) {
        for (var query : request.cedarToFhir()) reverse.add(exportCode(query));
      }
    } catch (SQLException e) {
      throw new IllegalStateException("CodeSystem lookup failed in the local terminology catalog", e);
    }
    return new BatchResponse(registry.registryVersion(), List.copyOf(forward), List.copyOf(reverse));
  }

  private FhirToCedarAnswer importCode(FhirToCedarQuery query) throws SQLException
  {
    CodeMapping.Requested mapping;
    try {
      mapping = CodeMapping.Requested.read(query.codeMapping());
    } catch (IllegalArgumentException e) {
      return new FhirToCedarAnswer("invalid", query.system(), query.version(), query.code(), null, null, null,
          null, false, null, null, null, null, null, null, null, null, "invalidCodeMapping", e.getMessage(),
          null, null, null);
    }
    return JSON.convertValue(registry.resolveSystemCode(query.system(), query.version(), query.code(), mapping),
        FhirToCedarAnswer.class);
  }

  private CedarToFhirAnswer exportCode(CedarToFhirQuery query) throws SQLException
  {
    String system = SourceKey.normalizeSystem(query.sourceSystem());
    String acronym = nonBlank(query.sourceAcronym());
    String iri = nonBlank(query.sourceIri());
    String term = nonBlank(query.termIri());
    String pin = query.versionId();
    if (acronym == null && iri == null) {
      return failure("invalid", system, null, null, "missingSource", "Supply sourceAcronym or sourceIri.");
    }
    if (UnversionedSource.current(system)) {
      return failure("unavailable", system, acronym, iri, "unversioned",
          "An unversioned vocabulary cannot verify a code mapping.");
    }
    if (pin != null && (pin.isBlank() || !pin.equals(pin.strip()))) {
      return failure("invalid", system, acronym, iri, "invalidVersion", "A release ID cannot be blank or padded.");
    }
    CodeMapping.Requested requested;
    try {
      requested = CodeMapping.Requested.read(query.codeMapping());
    } catch (IllegalArgumentException e) {
      return failure("invalid", system, acronym, iri, "invalidCodeMapping", String.valueOf(e.getMessage()));
    }
    if (requested != null && (pin == null || term == null)) {
      return failure("invalid", system, acronym, iri, "invalidCodeMapping",
          "Specify both versionId and termIri with codeMapping.");
    }
    var lookup = registry.lookupSource(query.sourceSystem(), acronym, iri, pin);
    if (lookup.ambiguousSources() != null) {
      return failure("ambiguous", system, null, iri, "ambiguousSourceIri",
          "Multiple sources match " + iri + " (" + String.join(", ", lookup.ambiguousSources()) + ").");
    }
    CodeSystemEntry entry = lookup.entry();
    if (entry == null) {
      return failure("unmapped", system, acronym, iri, "unknownSource",
          "No FHIR mapping for " + (acronym == null ? iri : SourceKey.of(system, acronym).format()) + ".");
    }
    var key = entry.sourceKey();
    var snapshot = pin == null ? catalog.resolveLatest(key.sourceSystem(), key.acronym())
        : catalog.resolveVersion(key.sourceSystem(), key.acronym(), pin);
    if (pin != null && snapshot.isEmpty()) {
      return new CedarToFhirAnswer("unheld", key.sourceSystem(), key.acronym(), iri == null ? entry.sourceIri() : iri,
          iri != null && CodeSystemEntry.TIER_CATALOG.equals(entry.tier()) ? iri : entry.canonicalSystem(),
          null, null, null, entry.tier(), null, "versionNotHeld",
          "Release '" + pin + "' of " + key.format() + " is not held locally.", null);
    }

    // A catalog source can change canonical URI between releases. Use the selected release's identity.
    var held = snapshot.orElse(null);
    String frozen = held == null ? null : catalog.snapshotIdentity(key.sourceSystem(), key.acronym(), held.versionId())
        .map(CatalogStore.SnapshotIdentity::iri).filter(v -> !v.isBlank()).orElse(null);
    if (frozen != null && CodeSystemEntry.TIER_CATALOG.equals(entry.tier())) {
      entry = CodeSystemEntry.fromCatalog(frozen, key.sourceSystem(), key.acronym(), entry.name());
    }
    if (iri != null && !matchesSource(entry, frozen, iri)) {
      return failure("invalid", key.sourceSystem(), key.acronym(), iri, "sourceIdentityConflict",
          "Supplied sourceIri '" + iri + "' does not match " + key.format() + " for this release.");
    }
    String sourceIri = frozen == null ? entry.sourceIri() : frozen;
    String canonical = entry.canonicalSystem();
    if (!(FhirCanonical.parse(canonical, null) instanceof FhirCanonical.Parsed parsed)
        || parsed.inlineVersion() || !canonical.equals(parsed.system())) {
      return failure("invalid", key.sourceSystem(), key.acronym(), sourceIri, "invalidSystemUri",
          "The held source does not have a valid CodeSystem URI.");
    }
    String version = held == null ? null : publisherVersion(entry.versionStyle(), held.declaredVersion());
    if (term == null) {
      return new CedarToFhirAnswer("resolved", key.sourceSystem(), key.acronym(), sourceIri, canonical, version,
          null, null, entry.tier(), null, null, null, null);
    }
    return exportTerm(entry, sourceIri, version, held, term, requested);
  }

  private static CedarToFhirAnswer exportTerm(CodeSystemEntry entry, @Nullable String sourceIri,
      @Nullable String version, CatalogStore.@Nullable SnapshotInfo held, String term,
      CodeMapping.@Nullable Requested requested) throws SQLException
  {
    String code = null;
    String display = null;
    Boolean declared = null;
    CodeMapping mapping = null;
    if (held == null) {
      if (entry.acceptsTerm(term)) {
        code = entry.iriToCode(term);
        declared = false;
      }
    } else {
      // Never derive an unverified code if the catalog names a release but its file is unavailable.
      String file = held.filePath();
      if (file == null || !Files.isRegularFile(Path.of(file)) || !Files.isReadable(Path.of(file))) {
        return new CedarToFhirAnswer("unavailable", entry.sourceSystem(), entry.sourceAcronym(), sourceIri,
            entry.canonicalSystem(), version, null, null, entry.tier(), null, "snapshotUnavailable",
            "Release " + held.versionId() + " of " + entry.sourceKey().format() + " could not be opened.", null);
      }
      try (var store = SnapshotStore.openForRead(file)) {
        mapping = CodeResolver.selectMapping(store, held.versionId(), entry, requested);
        if (mapping == null) {
          return new CedarToFhirAnswer("unavailable", entry.sourceSystem(), entry.sourceAcronym(), sourceIri,
              entry.canonicalSystem(), version, null, null, entry.tier(), null, "codeMappingUnavailable",
              "The mapping is not held for this source and release.", null);
        }
        var concept = store.get(term);
        if (concept.isPresent() && entry.acceptsTerm(term)) {
          display = concept.get().prefLabel();
          String served = CodeResolver.codeFor(store, mapping, entry, term);
          if (served != null && !served.isBlank() && entry.acceptsCode(served)) {
            code = served;
            declared = CodeResolver.notations(store, mapping, term).stream().anyMatch(n -> n.value().equals(served));
          }
        }
      }
    }
    if (code == null) {
      return new CedarToFhirAnswer("unmapped", entry.sourceSystem(), entry.sourceAcronym(), sourceIri,
          entry.canonicalSystem(), version, null, display, entry.tier(), null, "noVerifiedCode",
          "No unique code resolves back to the requested term.", null);
    }
    return new CedarToFhirAnswer("resolved", entry.sourceSystem(), entry.sourceAcronym(), sourceIri,
        entry.canonicalSystem(), version, code, display, entry.tier(), declared, null, null,
        mapping == null ? null : JSON.valueToTree(mapping));
  }

  private static boolean matchesSource(CodeSystemEntry entry, @Nullable String frozen, String supplied)
  {
    if (frozen != null && frozen.equals(supplied)) return true;
    return (frozen == null || knownUri(entry, frozen)) && knownUri(entry, supplied);
  }

  private static boolean knownUri(CodeSystemEntry entry, String iri)
  {
    return iri.equals(entry.canonicalSystem()) || iri.equals(entry.sourceIri()) || entry.aliases().contains(iri);
  }

  static @Nullable String publisherVersion(String style, @Nullable String declared)
  {
    String value = nonBlank(declared);
    if (value == null) return null;
    if (CodeSystemEntry.VERSION_STYLE_LOINC.equals(style)) return CodeSystemVersionResolver.normalizeLoincVersion(value);
    if (CodeSystemEntry.VERSION_STYLE_OBO_DATE.equals(style)) {
      String date = CodeSystemVersionResolver.extractIsoDate(value);
      if (date != null) return date;
    }
    return value;
  }

  private static @Nullable String nonBlank(@Nullable String value)
  {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static CedarToFhirAnswer failure(String status, String system, @Nullable String acronym,
      @Nullable String iri, String reason, String detail)
  {
    return new CedarToFhirAnswer(status, system, acronym, iri, null, null, null, null, null, null, reason, detail, null);
  }

  @Override
  public void close() throws IOException
  {
    try {
      catalog.close();
    } catch (SQLException e) {
      throw new IOException("Cannot close terminology catalog", e);
    }
  }
}
