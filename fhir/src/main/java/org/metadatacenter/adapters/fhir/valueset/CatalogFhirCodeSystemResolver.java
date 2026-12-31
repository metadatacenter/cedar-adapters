package org.metadatacenter.adapters.fhir.valueset;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.metadatacenter.terms.codesystem.CodeSystemRegistry;
import org.metadatacenter.terms.store.CatalogStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Resolves both exchange directions against a local, read-only CEDAR catalog and its
 * adjoining snapshots. One resolver owns one catalog for the duration of an import.
 */
public final class CatalogFhirCodeSystemResolver implements FhirCodeSystemResolver, AutoCloseable
{
  private static final ObjectMapper JSON = new ObjectMapper();
  private final CatalogStore catalog;
  private final CodeSystemRegistry registry;

  public CatalogFhirCodeSystemResolver(Path path) throws IOException
  {
    if (!Files.isRegularFile(path)) {
      throw new IOException("Missing terminology catalog: " + path);
    }
    try {
      catalog = CatalogStore.openForRead(path.toAbsolutePath().toString());
      registry = CodeSystemRegistry.withCatalog(catalog);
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
      // Use the registry's per-item methods so the exchange has no transport batch limit.
      if (request.fhirToCedar() != null) {
        for (var query : request.fhirToCedar()) {
          var item = new CodeSystemRegistry.FhirToCedarRequest(
              query.system(), query.version(), query.code(), query.codeMapping());
          forward.add(JSON.convertValue(registry.fhirToCedar(item), FhirToCedarAnswer.class));
        }
      }
      if (request.cedarToFhir() != null) {
        for (var query : request.cedarToFhir()) {
          var item = new CodeSystemRegistry.CedarToFhirRequest(query.sourceSystem(), query.sourceAcronym(),
              query.sourceIri(), query.versionId(), query.termIri(), query.codeMapping(), null);
          reverse.add(JSON.convertValue(registry.cedarToFhir(item), CedarToFhirAnswer.class));
        }
      }
    } catch (SQLException e) {
      throw new IllegalStateException("CodeSystem lookup failed in the local terminology catalog", e);
    }
    return new BatchResponse(registry.registryVersion(), List.copyOf(forward), List.copyOf(reverse));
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
