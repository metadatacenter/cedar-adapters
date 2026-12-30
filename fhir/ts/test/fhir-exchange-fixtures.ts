import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import type { FixtureResolverDocument } from '../src';

const defaultCorpusDir = resolve(__dirname, '../../contracts/exchange');

function checkedIds(ids: unknown, file: string): Set<string> {
  if (!Array.isArray(ids)) throw new Error(`${file}: expected a list of FHIR case IDs`);
  const seen = new Set<string>();
  for (const id of ids) {
    if (typeof id !== 'string' || !id.trim()) throw new Error(`${file}: missing or blank case ID`);
    if (seen.has(id)) throw new Error(`${file}: duplicate case ID ${id}`);
    seen.add(id);
  }
  return seen;
}

export function loadFhirExchange(corpusDir = defaultCorpusDir) {
  const read = (name: string) => readFileSync(join(corpusDir, name));

  const manifest = JSON.parse(read('manifest.json').toString('utf8'));
  const expected = checkedIds(manifest?.caseIds, 'manifest.json');
  if (expected.size < 20) throw new Error('manifest.json: expected at least 20 reviewed FHIR cases');
  const caseBytes = read('cases.json');
  const cases = JSON.parse(caseBytes.toString('utf8')) as Array<Record<string, unknown>>;
  if (!Array.isArray(cases)) throw new Error('cases.json: expected an array');
  const actual = checkedIds(cases.map(c => c?.id), 'cases.json');
  const missing = [...expected].filter(id => !actual.has(id));
  const unexpected = [...actual].filter(id => !expected.has(id));
  if (missing.length || unexpected.length) {
    throw new Error(`cases.json: missing IDs [${missing.join(', ')}], unexpected IDs [${unexpected.join(', ')}]`);
  }

  const resolverBytes = read('resolver-fixtures.json');
  for (const [name, bytes] of [['cases.json', caseBytes], ['resolver-fixtures.json', resolverBytes]] as const) {
    if (createHash('sha256').update(bytes).digest('hex') !== manifest.sha256?.[name]) {
      throw new Error(`${name}: SHA-256 differs from the reviewed FHIR exchange manifest`);
    }
  }
  const fixtureDoc = JSON.parse(resolverBytes.toString('utf8')) as FixtureResolverDocument;
  return { cases, fixtureDoc };
}
