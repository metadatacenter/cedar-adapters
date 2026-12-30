# CEDAR CompTox / EPA Adapter (`cedar-adapters-comptox`)

Offline adapter for fetching audited EPA Substance Registry Services (SRS) and CompTox CTX API
v1.2.0 chemical lists and exposure/bioactivity vocabularies, archiving raw API payloads with
SHA-256 provenance, and converting archived collections into standards-agnostic
**`CEDAR-VOCAB-JSON` v1** files for `cedar-terminology-server-ingest`.

## Supported Vocabularies

| CLI ID | Acronym | Relation | License | Scope |
| --- | --- | --- | --- | --- |
| `epa-pfas` | `EPA-PFAS` | `membership` | `US-Gov-Public-Domain` | EPA drinking-water methods 533 & 537.1 (SRS + CTX) |
| `epapfascat` | `EPAPFASCAT` | `membership` | `US-Gov-Public-Domain` | 112 EPA PFAS category DTXSIDs (per-category child sets deferred pending `USEPA/ccte-api-chemical#10` & `#104`) |
| `pfastriv2` | `PFASTRIV2` | `membership` | `US-Gov-Public-Domain` | EPA Toxics Release Inventory PFAS list (189) |
| `pfoapfoscerclav1` | `PFOAPFOSCERCLAV1` | `membership` | `US-Gov-Public-Domain` | EPA CERCLA Hazardous Substances PFOA/PFOS list (98) |
| `pfasdev5` | `PFASDEV5` | `membership` | `US-Gov-Public-Domain` | EPA PFAS UVCBs / polymers development list (2,701) |
| `cpdat-puc` | `CPDAT-PUC` | `subsumption` | `US-Gov-Public-Domain` | CPDat Product Use Categories (4-level hierarchy: `kindName → genCat → prodFam → prodType`) |
| `cpdat-lpt` | `CPDAT-LPT` | `subsumption` | `US-Gov-Public-Domain` | CPDat List Presence Tags (2-level hierarchy: `kindName → tagName`) |
| `mmdb-media` | `MMDB-MEDIA` | `membership` | `US-Gov-Public-Domain` | MMDB Harmonized Media |
| `cpdat-func-use` | `CPDAT-FUNC-USE` | `membership` | `OECD-Attribution` | Harmonized Functional Use Categories (OECD-derived, with recorded attribution in `provenance`) |
| `toxcast-assays` | `TOXCAST-ASSAYS` | `membership` | `US-Gov-Public-Domain` | ToxCast / InvitroDB assay annotations (keyed by canonical AEID IRI) |

## Guardrails & Policies

- **Default Beilstein synonym policy = `drop` (`BeilsteinSynonymFilter`):** drops CompTox's
  `beilstein` synonym bucket as well as any `BRN *` registry numbers and `Beilstein Handbook`
  references across all converters and `ComptoxAdapterCli`. Pass `--beilstein keep` explicitly to
  opt in to retaining them.
- **Copyright & licensing allowlist (`ComptoxLicensePolicy`):**
  - Permits only audited EPA/federal public-domain lists and approved open-license vocabularies
    with recorded attribution (OECD-derived Functional Uses, audited CC-BY NORMAN lists).
  - Never trusts CTX `type: "federal"` alone.
  - Explicitly refuses restricted third-party lists (`DRUGBANK`, `DRUGBANKV2`, `T3DB`,
    `LIPIDMAPSv2`, `COSMOSDB`, `SWISSLIPIDS2022`) and CC BY-SA Wikipedia lists (`WIKIANTISEPTICS`,
    `WIKIFLAVORS`) before making any upstream request or emitting neutral JSON.
- **Canonical chemical identifiers:** uses DTXSID / canonical CompTox IRI
  (`https://comptox.epa.gov/dashboard/chemical/details/<DTXSID>`) as primary IRI, with DTXSID and
  CASRN recorded as `skos:notation` (and real non-`NOCAS_*` CASRN as a secondary search synonym).
- **Raw payload archiving:** captures every upstream API response alongside a SHA-256 digest
  without ever writing `CEDAR_COMP_TOX_API_KEY` to disk or error messages.

## CLI Usage

### 1. List supported vocabularies

```bash
./mvnw -pl comptox exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.comptox.ComptoxAdapterCli \
  -Dexec.args="list"
```

### 2. Fetch and archive a vocabulary (requires `CEDAR_COMP_TOX_API_KEY`)

```bash
export CEDAR_COMP_TOX_API_KEY="<your-epa-ctx-api-key>"
./mvnw -pl comptox exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.comptox.ComptoxAdapterCli \
  -Dexec.args="fetch --vocab epapfascat --output-archive /tmp/epapfascat-archive.json"

./mvnw -pl comptox exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.comptox.ComptoxAdapterCli \
  -Dexec.args="fetch --vocab cpdat-puc --output-archive /tmp/cpdat-puc-archive.json"
```

### 3. Convert an offline archive to `CEDAR-VOCAB-JSON` v1 (defaults to `--beilstein drop`)

```bash
./mvnw -pl comptox exec:java \
  -Dexec.mainClass=org.metadatacenter.adapters.comptox.ComptoxAdapterCli \
  -Dexec.args="convert --input /tmp/epapfascat-archive.json --output /tmp/epapfascat.vocab.json"
```

Pass `--beilstein keep` only when explicitly opting in to retain Beilstein-sourced synonyms.

### 4. Ingest into CEDAR Terminology Server

```bash
java -cp cedar-terminology-server-ingest.jar org.metadatacenter.terms.ingest.IngestJob \
  /path/to/catalog.sqlite /path/to/snapshots \
  --source neutral-file /tmp/epapfascat.vocab.json --source-system epa
```
