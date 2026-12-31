package org.metadatacenter.adapters.fhir.codesystem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metadatacenter.adapters.common.NeutralVocabularyDocument;
import org.metadatacenter.adapters.common.NeutralVocabularyFormat;
import org.metadatacenter.adapters.common.NeutralVocabularyReader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class FhirCodeSystemToNeutralTest {

  @TempDir Path dir;

  private static NeutralVocabularyDocument hierarchy(String meaning, String properties) throws IOException {
    String source = """
        {
          "resourceType":"CodeSystem", "url":"https://example.org/cs", "content":"complete",
          "hierarchyMeaning":"%s",
          "property":[
            {"code":"subsumedBy","uri":"http://hl7.org/fhir/concept-properties#parent","type":"code"},
            {"code":"narrower","uri":"http://hl7.org/fhir/concept-properties#child","type":"code"},
            {"code":"parent","uri":"https://example.org/unrelated","type":"code"}
          ],
          "concept":[
            {"code":"one","concept":[{"code":"A/B","property":[%s]}]},
            {"code":"two","property":[{"code":"narrower","valueCode":"A/B"}]},
            {"code":"three"}
          ]
        }
        """.formatted(meaning, properties);
    return FhirCodeSystemToNeutralConverter.convert(source.getBytes(StandardCharsets.UTF_8),
        FhirCodeSystemToNeutralConverter.Options.defaults()).orElseThrow().document();
  }

  @Test
  void combinesDeclaredAndNestedParentsWithoutDuplicatingEdges() throws Exception {
    var doc = hierarchy("is-a", """
        {"code":"subsumedBy","valueCode":"one"},
        {"code":"subsumedBy","valueCode":"three"},
        {"code":"parent","valueCode":"unknown"}
        """);
    assertEquals(3, doc.edges().size());
    assertTrue(doc.edges().stream().allMatch(e -> e.child().equals("https://example.org/cs#A%2FB")));
    assertEquals(java.util.List.of("https://example.org/cs#one", "https://example.org/cs#three",
        "https://example.org/cs#two"), doc.edges().stream().map(e -> e.parent()).sorted().toList());
  }

  @Test
  void doesNotTreatPartOfPropertiesAsSubsumption() throws Exception {
    var doc = hierarchy("part-of", """
        {"code":"subsumedBy","valueCode":"three"}
        """);
    assertTrue(doc.edges().stream().noneMatch(e -> e.parent().endsWith("#two") || e.parent().endsWith("#three")));
  }

  @Test
  void rejectsMalformedAndDanglingHierarchyProperties() {
    assertThrows(IOException.class, () -> hierarchy("is-a", """
        {"code":"subsumedBy","valueString":"one"}
        """));
    assertThrows(IllegalArgumentException.class, () -> hierarchy("is-a", """
        {"code":"subsumedBy","valueCode":"missing"}
        """));
  }

  @Test
  void parsesCanonicalUrlsAndLooksUpRegistryEntries() {
    FhirCanonical.Parsed parsed = FhirCanonical.splitUrl("http://hl7.org/fhir/administrative-gender|4.0.1");
    assertEquals("http://hl7.org/fhir/administrative-gender", parsed.system());
    assertEquals("4.0.1", parsed.version());
    assertTrue(parsed.inlineVersion());

    assertInstanceOf(FhirCanonical.Invalid.class, FhirCanonical.parse("#relative", null));
    assertInstanceOf(FhirCanonical.Invalid.class, FhirCanonical.parse("http://example.org/cs|1.0", "2.0"));

    FhirCodeSystemRegistry registry = FhirCodeSystemRegistry.defaultRegistry();
    assertFalse(registry.entries().isEmpty());
    var loinc = registry.lookupBySystemUri("http://loinc.org").orElseThrow();
    assertEquals("LOINC", loinc.sourceAcronym());
    var ncitByOid = registry.lookupBySystemUri("urn:oid:2.16.840.1.113883.3.26.1.1").orElseThrow();
    assertEquals("NCIT", ncitByOid.sourceAcronym());
  }

  @Test
  void convertsRealFhirRoleClassFixtureViaCliToValidNeutralVocabulary() throws Exception {
    byte[] fixtureBytes;
    try (InputStream in = Objects.requireNonNull(
        getClass().getResourceAsStream("/fixtures/fhir-r4-v3-RoleClass.json"))) {
      fixtureBytes = in.readAllBytes();
    }
    Path input = dir.resolve("CodeSystem-v3-RoleClass.json");
    Files.write(input, fixtureBytes);
    Path output = dir.resolve("tho-v3-roleclass.vocab.json");

    FhirAdapterCli.main(new String[]{
        "codesystem", "--input", input.toString(), "--output", output.toString()
    });

    NeutralVocabularyDocument doc = NeutralVocabularyReader.read(output);
    assertEquals(NeutralVocabularyFormat.FORMAT, doc.format());
    assertEquals(NeutralVocabularyFormat.SCHEMA_VERSION, doc.schemaVersion());
    assertEquals(NeutralVocabularyFormat.RELATION_SUBSUMPTION, doc.relationType());
    assertEquals("fhir", doc.sourceSystem());
    assertEquals("tho-v3-roleclass", doc.acronym());
    assertEquals("http://terminology.hl7.org/CodeSystem/v3-RoleClass", doc.ontologyIri());
    assertTrue(doc.classes().size() > 50, "Expected rich RoleClass hierarchy, got " + doc.classes().size());
    assertTrue(doc.edges().size() > 50, "Expected subsumption edges, got " + doc.edges().size());
    assertEquals(Boolean.TRUE, doc.codeCaseSensitive());
    assertNotNull(doc.provenance());
    assertEquals(64, Objects.requireNonNull(doc.provenance().rawArchiveSha256()).length());
  }

  @Test
  void convertsFhirNpmTgzPackageIntoNeutralVocabularyFiles() throws Exception {
    String pkgJson = "{\"name\":\"hl7.fhir.test\",\"version\":\"1.0.0\"}";
    String csComplete = """
        {
          "resourceType": "CodeSystem",
          "url": "http://example.org/fhir/CodeSystem/demo-status|1.0.0",
          "title": "Demo Status",
          "content": "complete",
          "caseSensitive": true,
          "concept": [
            {
              "code": "active",
              "display": "Active",
              "definition": "Currently in use.",
              "concept": [
                {
                  "code": "active-verified",
                  "display": "Active Verified",
                  "designation": [
                    { "language": "fr", "use": { "code": "display" }, "value": "Actif verifie" },
                    { "language": "en", "value": "Verified" }
                  ]
                }
              ]
            },
            {
              "code": "retired-code",
              "display": "Retired Code",
              "property": [
                { "code": "status", "valueCode": "retired" },
                { "code": "replacedBy", "valueCode": "active" }
              ]
            }
          ]
        }
        """;
    String csExample = """
        {
          "resourceType": "CodeSystem",
          "url": "http://example.org/fhir/CodeSystem/example-only",
          "content": "example",
          "concept": [{ "code": "x", "display": "X" }]
        }
        """;

    Path tgz = dir.resolve("test-package.tgz");
    writeTgz(tgz,
        "package/package.json", pkgJson.getBytes(StandardCharsets.UTF_8),
        "package/CodeSystem-demo-status.json", csComplete.getBytes(StandardCharsets.UTF_8),
        "package/CodeSystem-example-only.json", csExample.getBytes(StandardCharsets.UTF_8));

    Path outDir = dir.resolve("out");
    FhirPackageToNeutralConverter.Report report = new FhirPackageToNeutralConverter(false).convertPackage(tgz, outDir);
    assertEquals("hl7.fhir.test", report.packageName());
    assertEquals("1.0.0", report.packageVersion());
    assertEquals(2, report.scannedCodeSystems());
    assertEquals(1, report.converted());
    assertEquals(1, report.skipped());
    assertEquals(0, report.failed());
    assertEquals(1, report.writtenFiles().size());

    NeutralVocabularyDocument doc = NeutralVocabularyReader.read(report.writtenFiles().get(0));
    assertEquals(3, doc.classes().size());
    assertEquals(1, doc.edges().size());
    assertEquals("1.0.0", doc.version());
    var retired = doc.classes().stream().filter(c -> c.iri().endsWith("#retired-code")).findFirst().orElseThrow();
    assertTrue(retired.obsolete());
    assertEquals("http://example.org/fhir/CodeSystem/demo-status#active", retired.replacedBy());
  }

  private static void writeTgz(Path path, Object... nameAndBytes) throws Exception {
    ByteArrayOutputStream tar = new ByteArrayOutputStream();
    for (int i = 0; i < nameAndBytes.length; i += 2) {
      String name = (String) nameAndBytes[i];
      byte[] data = (byte[]) nameAndBytes[i + 1];
      byte[] header = new byte[512];
      byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
      System.arraycopy(nameBytes, 0, header, 0, nameBytes.length);
      writeOctal(header, 100, 8, 0644);
      writeOctal(header, 124, 12, data.length);
      header[156] = '0';
      System.arraycopy("ustar".getBytes(StandardCharsets.US_ASCII), 0, header, 257, 5);
      for (int c = 148; c < 156; c++) header[c] = ' ';
      int sum = 0;
      for (byte b : header) sum += (b & 0xff);
      writeOctal(header, 148, 8, sum);
      tar.write(header);
      tar.write(data);
      int pad = (512 - (data.length % 512)) % 512;
      if (pad > 0) tar.write(new byte[pad]);
    }
    tar.write(new byte[1024]);
    try (GZIPOutputStream gz = new GZIPOutputStream(Files.newOutputStream(path))) {
      gz.write(tar.toByteArray());
    }
  }

  private static void writeOctal(byte[] buf, int offset, int length, long value) {
    String oct = Long.toOctalString(value);
    int pad = length - 1 - oct.length();
    for (int i = 0; i < pad; i++) buf[offset + i] = '0';
    for (int i = 0; i < oct.length(); i++) buf[offset + pad + i] = (byte) oct.charAt(i);
    buf[offset + length - 1] = 0;
  }
}
