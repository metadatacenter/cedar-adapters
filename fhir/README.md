# CEDAR FHIR Adapter (`cedar-adapters-fhir`)

Offline HL7 FHIR R4/R5 adapter providing:

1. **Bidirectional FHIR ValueSet ↔ CEDAR Value Constraint exchange** (Java + TypeScript):
   - Java: `org.metadatacenter.adapters.fhir.valueset` (`FhirValueSetImporter`, `FhirValueSetExporter`, `FhirValueSetDirectoryImporter`, `FixtureFhirCodeSystemResolver`, `HttpFhirCodeSystemResolver`).
   - TypeScript: [`ts/`](ts/) (`@org.metadatacenter/cedar-adapters-fhir`, depending on published `cedar-model-typescript-library`).
   - Shared golden exchange contract corpus: [`contracts/exchange/`](contracts/exchange/).
2. **Offline FHIR CodeSystem / NPM `.tgz` package → `CEDAR-VOCAB-JSON` v1 conversion**:
   - `FhirCodeSystemToNeutralConverter` & `FhirPackageToNeutralConverter` convert complete HL7 FHIR CodeSystems into standards-agnostic `CEDAR-VOCAB-JSON` v1 files ready for `cedar-terminology-server-ingest`.
   - `FhirCodeSystemRegistry` ships the curated versioned `registry.json` mapping canonical FHIR URIs and OIDs to CEDAR source coordinates.

## How HL7 FHIR Maps to CEDAR

| HL7 FHIR | CEDAR |
| --- | --- |
| `ValueSet` | CEDAR `ValueConstraintArtifact` (`datatype: iri`) |
| `CodeSystem` | Neutral `CEDAR-VOCAB-JSON` v1 vocabulary (`relationType: "subsumption"`) |
| Canonical URL (`url`) | `ontologyIri` / `schema:identifier` |
| `compose.include` / `compose.exclude` | Included terms, branches, vocabularies, references, and exclusions |
| `concept.code` / `display` / `designation` | `notations` (`skos:notation`), `prefLabel`, `labels` (`rdfs:label`), `synonyms` (`skos:altLabel`) |

The CodeSystem converter combines nested concepts with explicit parent and child links for
subsumption hierarchies. It identifies these properties by their declared FHIR URI, so local
property names such as `subsumedBy` work. Multiple parents are preserved and duplicate links
collapse to one edge. A link to a missing code fails validation.

## CLI Usage

### Convert a single FHIR CodeSystem JSON to `CEDAR-VOCAB-JSON` v1

```bash
./mvnw -pl fhir exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.fhir.codesystem.FhirAdapterCli \
  -Dexec.args="codesystem --input CodeSystem-v3-RoleClass.json --output tho-v3-roleclass.vocab.json"
```

### Convert an HL7 FHIR NPM `.tgz` package to `CEDAR-VOCAB-JSON` v1 files

```bash
./mvnw -pl fhir exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.fhir.codesystem.FhirAdapterCli \
  -Dexec.args="package --input hl7.terminology.r4-7.5.0.tgz --output-dir ./neutral-vocabs"
```

### Ingest into CEDAR Terminology Server

```bash
java -cp cedar-terminology-server-ingest.jar org.metadatacenter.terms.ingest.IngestJob \
  /path/to/catalog.sqlite /path/to/snapshots \
  --source neutral-file ./tho-v3-roleclass.vocab.json --source-system fhir
```
