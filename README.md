# CEDAR Offline Domain Adapters (`cedar-adapters`)

[![CI](https://github.com/metadatacenter/cedar-adapters/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/metadatacenter/cedar-adapters/actions/workflows/ci.yml)

Standalone, offline-only umbrella repository hosting domain-specific adapters that translate external
standards (HL7 FHIR, EPA CompTox, NCI caDSR) into standards-agnostic CEDAR artifacts and
**`CEDAR-VOCAB-JSON` v1** vocabulary files. It also exports CEDAR templates to the Unified Biomedical
Knowledge Graph (UBKG).

CEDAR core (`cedar-terminology-server`, `cedar-artifact-library`, `cedar-model-typescript-library`,
and the CEDAR UIs) has **zero compile-time or runtime dependency** on this repository.

## Architecture

```
Upstream Domain Sources           cedar-adapters (offline)                CEDAR Core (standards-agnostic)
───────────────────────           ────────────────────────                ───────────────────────────────
HL7 FHIR CodeSystems / .tgz  ──▶  fhir/   (cedar-adapters-fhir)    ──┐
                                                                     ├──▶ CEDAR-VOCAB-JSON v1 ──▶ IngestJob --source neutral-file
EPA SRS / CompTox API        ──▶  comptox/(cedar-adapters-comptox) ──┘

HL7 FHIR R4/R5 ValueSets     ◀─▶  fhir/ (Java + fhir/ts/)          ◀─▶   CEDAR ValueConstraintArtifact (model 1.7.0)
NCI caDSR CDEs & Forms       ──▶  cadsr/  (cedar-adapters-cadsr)   ──▶   CEDAR Templates / Fields / Categories
UBKG node and edge files     ◀──  ubkg/   (cedar-adapters-ubkg)    ◀──   CEDAR Templates
```

## Modules

| Directory | Artifact / Package | Purpose |
| --- | --- | --- |
| [`common/`](common/) | `org.metadatacenter:cedar-adapters-common` | `CEDAR-VOCAB-JSON` v1 model, validator, deterministic writer/reader, and `RawArchiveWriter` (SHA-256 provenance). |
| [`fhir/`](fhir/) | `org.metadatacenter:cedar-adapters-fhir` | Bidirectional FHIR R4/R5 ValueSet ↔ CEDAR Value Constraint exchange (Java), FHIR CodeSystem / `.tgz` package → `CEDAR-VOCAB-JSON` v1 converter, versioned `registry.json`, shared golden corpus under [`fhir/contracts/`](fhir/contracts/), and TypeScript exchange package under [`fhir/ts/`](fhir/ts/). |
| [`comptox/`](comptox/) | `org.metadatacenter:cedar-adapters-comptox` | Offline EPA SRS &amp; CompTox CTX API v1.2.0 fetcher/archiver for audited EPA PFAS lists (`EPA-PFAS`, `EPAPFASCAT`, `PFASTRIV2`, `PFOAPFOSCERCLAV1`, `PFASDEV5`) and Exposure/Bioactivity vocabularies (`CPDAT-PUC`, `CPDAT-LPT`, `MMDB-MEDIA`, `CPDAT-FUNC-USE`, `TOXCAST-ASSAYS`), copyright/licensing guardrails, default-`drop` Beilstein synonym filter, and converter to `CEDAR-VOCAB-JSON` v1 (`membership` and `subsumption`). |
| [`cadsr/`](cadsr/) | `org.metadatacenter:cedar-adapters-cadsr` | NCI caDSR CDE, Form, and Category translation and import tools. |
| [`ubkg/`](ubkg/) | `org.metadatacenter:cedar-adapters-ubkg` | CEDAR template → UBKG node and edge file converter. |

## Neutral Terminology Ingest Format (`CEDAR-VOCAB-JSON` v1)

Every vocabulary adapter emits a validated `CEDAR-VOCAB-JSON` v1 JSON document ingested by
`cedar-terminology-server-ingest`:

```bash
java -cp cedar-terminology-server-ingest.jar org.metadatacenter.terms.ingest.IngestJob \
  /path/to/catalog.sqlite /path/to/snapshots \
  --source neutral-file /path/to/vocab.json [--source-system <name>]
```

Key fields of `CEDAR-VOCAB-JSON` v1:
- **Envelope:** `format` (`"CEDAR-VOCAB-JSON"`), `schemaVersion` (`1`), `acronym`, `ontologyIri`, `title`,
  `relationType` (`"subsumption"` | `"membership"`), optional `sourceSystem`, `backend`, `version`,
  `releasedAt`, `hashAllNames`, `codeCaseSensitive`, `viewingRestriction`, `license`.
- **Metadata (excluded from content-hash identity):** `presentation` (`sourceSystem`, `authorityLabel`,
  `links`, `resourceLinks`), `provenance` (`adapter`, `adapterVersion`, `retrievedAt`, `sourceUrl`,
  `rawArchiveSha256`, `upstreamFormat`, `metadata`).
- **Graph:** `classes[]` (`iri`, `prefLabel`, `obsolete`, `replacedBy`, `labels[]`, `synonyms[]`,
  `definitions[]`, `notations[]`), `edges[]` (`child`, `parent`, `relationType`, `predicate`),
  optional `roots[]`.

## Building & Testing

### Java (JDK 21)

```bash
./mvnw clean verify -Pnullaway
```

### TypeScript FHIR ValueSet Exchange (Node 22)

```bash
cd fhir/ts
npm ci
npm test
npm run build
```

## CLI Examples

### FHIR CodeSystem → `CEDAR-VOCAB-JSON` v1

```bash
./mvnw -pl fhir exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.fhir.codesystem.FhirAdapterCli \
  -Dexec.args="codesystem --input CodeSystem-v3-RoleClass.json --output tho-v3-roleclass.vocab.json"
```

### CompTox / EPA Archive → `CEDAR-VOCAB-JSON` v1

```bash
./mvnw -pl comptox exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.comptox.ComptoxAdapterCli \
  -Dexec.args="list"

./mvnw -pl comptox exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.comptox.ComptoxAdapterCli \
  -Dexec.args="convert --input epapfascat-archive.json --output epapfascat.vocab.json"
```

Conversion defaults to `--beilstein drop` (pass `--beilstein keep` to opt in). See [`comptox/README.md`](comptox/README.md) for all 10 supported vocabularies and license guardrails.

### NCI caDSR Tools

See [`cadsr/README.md`](cadsr/README.md) for `cedar-cadsr-updater`, `cedar-cadsr-direct-import`,
and `cedar-cadsr-form-translate` execution examples.

### CEDAR Templates → UBKG

```bash
./mvnw -pl ubkg compile exec:java@templates2ubkg \
  -Dexec.args="-d /path/to/templates -un nodes.tsv -ue edges.tsv"
```

See [`ubkg/README.md`](ubkg/README.md) for the contents of the two files and the other ways to select templates.
