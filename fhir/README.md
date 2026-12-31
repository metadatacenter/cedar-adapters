# CEDAR FHIR Adapter (`cedar-adapters-fhir`)

Offline HL7 FHIR R4/R5 adapter providing:

1. **Bidirectional FHIR ValueSet ↔ CEDAR Value Constraint exchange** (Java + TypeScript):
   - Java: `org.metadatacenter.adapters.fhir.valueset` (`FhirValueSetImporter`, `FhirValueSetExporter`, `FhirValueSetDirectoryImporter`, `CatalogFhirCodeSystemResolver`, `FixtureFhirCodeSystemResolver`).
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

### Plan a ValueSet import from a local catalog

From the `cedar-adapters` root, build with JDK 21. Use the catalog that serves the
target deployment. Keep the snapshot files at the paths recorded in that catalog.
The adapter opens it read-only, uses the exact release for versioned requests and
resolves unversioned requests against the catalog's current selection. It needs
neither a running terminology service nor live verification.

```bash
./mvnw -pl fhir -am install
./mvnw -pl fhir exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.fhir.valueset.FhirValueSetDirectoryImporter \
  -Dexec.args="--offline --catalog /data/terms/catalog.sqlite \
    --source /data/packages/hl7.terminology.tgz --fhir-version fhir-r5 \
    --work-dir /data/plan/tho --refs-file /data/plan/published-refs.json"
```

Use the FHIR release and SHA-256 in [the package manifest](contracts/packages.json).
For multiple packages, give each its own work directory and target folder. Share the
reference file within one deployment and import dependencies before their consumers.
An offline plan can only resolve references already present in the file. A versioned
reference uses that FHIR business version, which may differ from the CEDAR version.
An unversioned reference prefers the single release of that ValueSet in the input.
If several are present, split the inputs by package or specify a version. For a target
outside the input the shared file supplies the default. A missing requested version
stays unresolved until that release is available.
Pass `--exclude-system` once per excluded URI, including aliases. The eight-package
CEDAR rehearsal used the following exclusions.

```text
--exclude-system http://snomed.info/sct
--exclude-system urn:oid:2.16.840.1.113883.6.96
--exclude-system http://www.ama-assn.org/go/cpt
--exclude-system urn:oid:2.16.840.1.113883.6.12
```

Review `summary.json` and `plan.json`. For a connected check, switch to `--dry-run`,
add `--resource-url` and `--folder-id`, and supply `CEDAR_API_KEY` through the
environment. Only `--apply` creates artifacts. Add `--publish` for publication and
`--category-id` for each desired category. The importer skips an existing canonical
URL in the target folder. A skip does not establish that its stored pins match the
new catalog. Compare complete expansions when changing releases or hierarchies.

The directory importer accepts exactly one of `--catalog` and the test option
`--fixture-resolver`. It no longer takes `--terminology-url` or `--verify-unheld-live`.

### Building and checking the catalog reader

The adapter supplies its curated FHIR canonical URIs and aliases to the generic
terminology registry. It owns reverse conversion and publisher version formatting.
The catalog supplies release identities, notations and code mappings. The FHIR
identities for ICD-10, ICD-10-CM, CVX and NDC can differ from generic identifiers.

The artifact model, terminology core and store share one `cedar.version` in the
adapter parent POM. In a CEDAR workspace, use `cedarcli build java-clients --repo cedar-adapters`
to build against the checked-out platform version. For a standalone checkout, run
`./mvnw -U clean verify -Pnullaway` at the adapter root to resolve the published dependencies.

Check canonical and alias lookups in both directions, including
requests for unavailable releases and mappings. Replay the same packages with a
copy of the reference file and the same local catalog. Compare the generated rules,
diagnostics and mapping lists. An absent mapping must leave the list empty.
Export the eligible rules with their source pins and verify the returned codes,
canonical identifiers, versions and mapping extensions.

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
