# CEDAR UBKG Adapter (`cedar-adapters-ubkg`)

The Unified Biomedical Knowledge Graph (UBKG) loads its content from pairs of tab-separated files,
one listing nodes and the other listing the edges between them. This adapter converts CEDAR templates
to such a pair, so that a knowledge graph can link datasets to the templates and fields that describe
them.

## What the Files Hold

Each template and each of its top-level fields becomes a node. A template node carries the template's
version as its definition, with `:draft` appended when the template is unpublished. A field node carries
the field's description. Nested elements are omitted.

The edges connect those nodes:

| Predicate | Subject | Object |
| --- | --- | --- |
| `http://www.w3.org/1999/02/22-rdf-syntax-ns#type` | Template, field or datatype | CEDAR template type, CEDAR field type or `xsd:anySimpleType` |
| `has_field` | Template | Field |
| `has_datatype` | Field | XML Schema datatype of its values |
| `has_valueset` | Controlled term field | Root term of each ontology branch it accepts |
| `used_for_dataset_type` | Template | Default term of its `dataset_type` field |

A template needs an identifier, a version and a status, and each field needs an identifier. The
adapter stops at the first artifact that lacks one.

## Converting Templates

`Templates2Ubkg` reads one template file with `-f`, or every `.json` file in a directory with `-d`:

```bash
./mvnw -pl ubkg compile exec:java@templates2ubkg \
  -Dexec.args="-d /path/to/templates -un nodes.tsv -ue edges.tsv"
```

It can also read a stored template from a CEDAR resource server. Pass the template's IRI with `-i`,
the server's template address with `-r` and an API key with `-k`:

```bash
./mvnw -pl ubkg compile exec:java@templates2ubkg \
  -Dexec.args="-i <template IRI> -r https://resource.metadatacenter.org/templates/ -k <API key> -un nodes.tsv -ue edges.tsv"
```
