import { appendFileSync, cpSync, mkdtempSync, readFileSync, rmSync, unlinkSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { loadFhirExchange } from './fhir-exchange-fixtures';

const source = resolve(__dirname, '../../contracts/exchange');

describe('FHIR exchange fixture checks', () => {
  let local: string;

  beforeEach(() => {
    local = mkdtempSync(join(tmpdir(), 'fhir-exchange-'));
    cpSync(source, local, { recursive: true });
  });

  afterEach(() => rmSync(local, { recursive: true, force: true }));

  test('loads the reviewed corpus directly from fhir/contracts/exchange', () => {
    expect(loadFhirExchange().cases.length).toBeGreaterThanOrEqual(20);
  });

  test.each(['manifest.json', 'cases.json', 'resolver-fixtures.json'])('requires %s', name => {
    unlinkSync(join(local, name));
    expect(() => loadFhirExchange(local)).toThrow(name);
  });

  test.each(['cases.json', 'resolver-fixtures.json'])('detects a byte change in %s', name => {
    appendFileSync(join(local, name), '\n');
    expect(() => loadFhirExchange(local)).toThrow(`${name}: SHA-256`);
  });

  test('rejects an incomplete or duplicate manifest', () => {
    const file = join(local, 'manifest.json');
    const manifest = JSON.parse(readFileSync(file, 'utf8'));
    writeFileSync(file, JSON.stringify({ ...manifest, caseIds: manifest.caseIds.slice(0, 18) }));
    expect(() => loadFhirExchange(local)).toThrow('at least 20');
    manifest.caseIds.push(manifest.caseIds[0]);
    writeFileSync(file, JSON.stringify(manifest));
    expect(() => loadFhirExchange(local)).toThrow('duplicate case ID');
  });

  test('rejects a missing case, duplicate, blank or replacement even with the same number of rows', () => {
    const file = join(local, 'cases.json');
    const cases = JSON.parse(readFileSync(file, 'utf8'));
    const missing = cases[0].id;
    writeFileSync(file, JSON.stringify(cases.slice(1)));
    expect(() => loadFhirExchange(local)).toThrow(`missing IDs [${missing}]`);
    for (const [id, reason] of [[cases[1].id, 'duplicate case ID'], [' ', 'blank case ID'],
      ['impostor', `missing IDs [${missing}], unexpected IDs [impostor]`]]) {
      cases[0].id = id;
      writeFileSync(file, JSON.stringify(cases));
      expect(() => loadFhirExchange(local)).toThrow(reason);
    }
  });
});
