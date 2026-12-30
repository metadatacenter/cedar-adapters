import {
  BioportalTermType,
  BranchOperator,
  ControlledTermBranchBuilder,
  ControlledTermClassBuilder,
  ControlledTermOntologyBuilder,
  ControlledTermVersion,
  Iri,
} from 'cedar-model-typescript-library';

export type ControlledTermOntology = ReturnType<ControlledTermOntologyBuilder['build']>;
export type ControlledTermClass = ReturnType<ControlledTermClassBuilder['build']>;
export type ControlledTermBranch = ReturnType<ControlledTermBranchBuilder['build']>;

export function isControlledTermClass(v: unknown): v is ControlledTermClass {
  return typeof v === 'object' && v !== null && 'prefLabel' in v && 'uri' in v && 'source' in v && !('maxDepth' in v);
}

export function isControlledTermBranch(v: unknown): v is ControlledTermBranch {
  return typeof v === 'object' && v !== null && 'maxDepth' in v && 'acronym' in v && 'uri' in v;
}

export function isControlledTermOntology(v: unknown): v is ControlledTermOntology {
  return typeof v === 'object' && v !== null && 'acronym' in v && 'numTerms' in v && !('maxDepth' in v);
}

export function buildControlledTermOntology(
  acronym: string,
  name: string,
  iri: Iri | null,
  sourceSystem: string | null,
  version: ControlledTermVersion | null,
): ControlledTermOntology {
  return new ControlledTermOntologyBuilder()
    .withAcronym(acronym)
    .withName(name)
    .withIri(iri)
    .withSourceSystem(sourceSystem)
    .withVersion(version)
    .build();
}

export function buildControlledTermClass(
  label: string,
  source: string,
  type: BioportalTermType,
  prefLabel: string,
  uri: Iri,
  iri: Iri | null,
  sourceSystem: string | null,
  version: ControlledTermVersion | null,
): ControlledTermClass {
  return new ControlledTermClassBuilder()
    .withLabel(label)
    .withSource(source)
    .withType(type)
    .withPrefLabel(prefLabel)
    .withUri(uri)
    .withIri(iri)
    .withSourceSystem(sourceSystem)
    .withVersion(version)
    .build();
}

export function buildControlledTermBranch(
  source: string,
  acronym: string,
  name: string,
  maxDepth: number,
  uri: Iri,
  iri: Iri | null,
  sourceSystem: string | null,
  version: ControlledTermVersion | null,
  operator: BranchOperator | null,
): ControlledTermBranch {
  return new ControlledTermBranchBuilder()
    .withSource(source)
    .withAcronym(acronym)
    .withName(name)
    .withMaxDepth(maxDepth)
    .withUri(uri)
    .withIri(iri)
    .withSourceSystem(sourceSystem)
    .withVersion(version)
    .withOperator(operator)
    .build();
}
