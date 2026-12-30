# CEDAR CompTox / EPA Adapter (`cedar-adapters-comptox`)

Offline adapter for fetching EPA Substance Registry Services (SRS) method lists, resolving them to
CompTox substance identities (DTXSID / CASRN), archiving raw API payloads with SHA-256 provenance,
and converting archived chemical collections into standards-agnostic **`CEDAR-VOCAB-JSON` v1** files
with `membership` edges for `cedar-terminology-server-ingest`.

## Features

- **Raw payload archiving:** captures every SRS and CompTox API response alongside a SHA-256 digest
  without ever writing `CEDAR_COMP_TOX_API_KEY` to disk or error messages.
- **License allowlist enforcement (`ComptoxLicensePolicy`):** refuses to emit vocabularies under
  non-allowlisted / proprietary licenses.
- **Configurable Beilstein synonym filtering (`BeilsteinSynonymFilter`):** choose `--beilstein drop`
  (strict public-domain redistribution) or `--beilstein keep`.
- **Neutral output:** emits validated `CEDAR-VOCAB-JSON` v1 with `relationType: "membership"`,
  `hashAllNames: true`, DTXSID/CASRN notations, and SRS resource link presentation metadata.

## CLI Usage

### 1. Fetch and archive raw EPA PFAS method lists (533 & 537.1)

```bash
export CEDAR_COMP_TOX_API_KEY="<your-epa-ctx-api-key>"
./mvnw -pl comptox exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.comptox.ComptoxAdapterCli \
  -Dexec.args="fetch --output-archive /tmp/epa-pfas-archive.json"
```

### 2. Convert an archived chemical collection to `CEDAR-VOCAB-JSON` v1 (offline)

```bash
./mvnw -pl comptox exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.comptox.ComptoxAdapterCli \
  -Dexec.args="convert --input /tmp/epa-pfas-archive.json --output /tmp/epa-pfas.vocab.json --beilstein drop"
```

### 3. Ingest into CEDAR Terminology Server

```bash
java -cp cedar-terminology-server-ingest.jar org.metadatacenter.terms.ingest.IngestJob \
  /path/to/catalog.sqlite /path/to/snapshots \
  --source neutral-file /tmp/epa-pfas.vocab.json --source-system epa
```
