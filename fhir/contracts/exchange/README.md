# FHIR R4/R5 ValueSet Exchange Contract

Cross-language test vectors consumed by both `cedar-adapters-fhir` (Java, `fhir/`) and
`@org.metadatacenter/cedar-adapters-fhir` (TypeScript, `fhir/ts/`) to guarantee symmetric FHIR R4 (`4.0.1`)
and R5 (`5.0.0`) ValueSet import, export, fidelity classification, and pin-precision
reporting.

- [`resolver-fixtures.json`](resolver-fixtures.json) — deterministic offline code-system
  and ValueSet-reference catalog (exact notation sources, derived-mapping sources with
  reused publisher versions `ICD10CM` `2026` and `LOINC` `2.81`, no-publisher-version
  `iso-21089-lifecycle`, identical-content R4/R5 `account-status`, Genomics `HP`/`SO`
  aliases, SNOMED editions, and synthetic VSAC OID references).
- [`cases.json`](cases.json) — 20 golden vectors covering exact round-trips,
  `codeMapping`-assisted round-trips, explicit pin-precision loss, R4 vs. R5 operator
  boundaries (`descendent-leaf`), guarded `is-not-a` normalization, synthetic VSAC-shaped
  ValueSets, duplicate concepts, `concept =` and `concept in` filters and refusal cases.

## Keeping both suites in sync

Both the Java suite (`fhir/`) and the TypeScript suite (`fhir/ts/`) read this directory directly
at `fhir/contracts/exchange` inside `cedar-adapters`. Both suites require the case IDs and SHA-256
digests in [manifest.json](manifest.json). The hashes cover the exact UTF-8 bytes of both input
files, including line endings.

1. Edit `cases.json` or `resolver-fixtures.json` here. Review the case IDs and expected results,
   then update `caseIds` in `manifest.json` for intentional additions. Preserve the existing cases.
2. Run `shasum -a 256 cases.json resolver-fixtures.json` in this directory and update
   the corresponding digests in `manifest.json`.
3. Run both suites from `cedar-adapters`:
   - Java 21 — `./mvnw -pl fhir -Dtest=FhirValueSetExchangeTest test`
   - TypeScript (Node 22) — `cd fhir/ts && npm test -- --runInBand FhirValueSetExchange`
