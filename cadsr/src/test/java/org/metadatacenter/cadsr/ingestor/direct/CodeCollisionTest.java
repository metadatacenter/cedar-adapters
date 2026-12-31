package org.metadatacenter.cadsr.ingestor.direct;

import org.junit.jupiter.api.Test;
import org.metadatacenter.cadsr.ingestor.direct.mapping.CodeIris;
import org.metadatacenter.cadsr.ingestor.direct.mapping.DomainMapper;
import org.metadatacenter.cadsr.ingestor.direct.mapping.RuleComparator;
import org.metadatacenter.cadsr.ingestor.direct.mapping.ImportOptions;
import org.metadatacenter.cadsr.ingestor.direct.model.DomainKey;
import org.metadatacenter.cadsr.ingestor.direct.model.DomainMapping;
import org.metadatacenter.cadsr.ingestor.direct.plan.ImportPlan;
import org.metadatacenter.cadsr.ingestor.direct.plan.Inventory;
import org.metadatacenter.cadsr.ingestor.direct.plan.Planner;
import org.metadatacenter.cadsr.ingestor.direct.source.CadsrXmlReader;
import org.metadatacenter.cadsr.ingestor.direct.state.Ledger;

import org.jspecify.annotations.Nullable;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.metadatacenter.cadsr.ingestor.direct.DomainMapperTest.*;

class CodeCollisionTest {
  private static final String VD = "8510001";

  private static Synthetic.Domain start() {
    return Synthetic.enumerated(VD, "1");
  }

  private static Synthetic.Domain retired(String date) {
    return start().pv("01", "Old", "311", "1", "C11", date);
  }

  private static DomainMapping fromXml(String xml) {
    var source = CadsrXmlReader.readXml("file.xml", Synthetic.export(xml));
    return new DomainMapper(ImportOptions.defaults()).map(Checks.present(source.cdes().get(0).valueDomain(),
        "the value domain of the exported data element"));
  }

  private static void blocked(String decision, DomainMapping m) {
    assertEquals("ambiguous-code", m.reasonCode());
    assertTrue(m.hasCodeCollisions());
    assertEquals(decision, source(m).at("/codeCollisions/0/decision").asText());
    assertTrue(m.entries().isEmpty());
    assertNull(m.rules());
  }

  @Test void conflictingMeaningsStayDistinctAndOrdinaryIdentitiesStayStable() {
    var m = map(start().pv("01", "Difficult", "312").pv("01", "Unable", "311").pv("1", "One", "313"));
    assertEquals(List.of("01", "01", "1"), codes(m));
    String namespace = ImportOptions.DEFAULT_CODE_NAMESPACE;
    var first = m.entries().get(0);
    assertEquals(namespace + VD + "/meanings/311/code=01", first.iri());
    assertEquals("Unable", first.label());
    assertEquals("Description of Unable", first.meaningDescription());
    assertEquals(List.of("C9311"), first.concepts());
    assertEquals("Difficult", m.entries().get(1).label());
    assertNotEquals(first.iri(), m.entries().get(1).iri());
    assertEquals(CodeIris.iri(namespace, VD, "313", "1"), m.entries().get(2).iri());
    for (var answer : m.entries().subList(0, 2)) {
      assertTrue(answer.legacyValueIds().isEmpty());
      assertEquals("01", CodeIris.code(namespace, VD, answer.iri()));
    }
    assertEquals("separate-meanings", source(m).at("/codeCollisions/0/projection").asText());
    var reverse = map(start().pv("01", "Unable", "311").pv("01", "Difficult", "312").pv("1", "One", "313"));
    assertEquals(m.ruleDigest(), reverse.ruleDigest());
    var legacy = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
    var list = legacy.putArray("classes");
    list.addObject().put("uri", "urn:old:01").put("prefLabel", "01");
    list.addObject().put("uri", "urn:old:1").put("prefLabel", "1");
    assertEquals(RuleComparator.Verdict.UNVERIFIABLE, RuleComparator.compare(legacy, m).verdict());
  }

  @Test void distinguishIdenticalDisplaysAndPreserveOriginalEvidence() {
    var m = map(start().pv("Y", "YES", "311", "1", null, null)
        .pv("Y", "Yes", "312", "2", "C11", null));
    assertEquals("YES [caDSR VM 311 v1]", m.entries().get(0).label());
    assertEquals("Yes [caDSR VM 312 v2]", m.entries().get(1).label());
    assertEquals("Yes", source(m).at("/codeCollisions/0/rows/1/label").asText());
    assertNotEquals(m.entries().get(0).iri(), m.entries().get(1).iri());
    blocked("repeated-meaning-id", map(start().pv("Y", "YES", "311", "1", null, null)
        .pv("Y", "Yes", "311", "2", "C11", null)));
  }

  @Test void groupWithinACodeAndUseTheLowestNumericIdRegardlessOfSourceOrder() {
    var forward = map(start().pv("Y", "YES", "100", "1", "C11", null)
        .pv("Y", "Yes", "9", "2", "C11", null).pv("Y", "Other", "11"));
    var reverse = map(start().pv("Y", "Other", "11").pv("Y", "Yes", "9", "2", "C11", null)
        .pv("Y", "YES", "100", "1", "C11", null));
    assertEquals(forward.ruleDigest(), reverse.ruleDigest());
    assertEquals(2, forward.entries().size());
    assertTrue(forward.entries().get(0).iri().endsWith("/meanings/11/code=Y"));
    assertTrue(forward.entries().get(1).iri().endsWith("/meanings/9/code=Y"));
    assertEquals(3, source(forward).at("/codeCollisions/0/rows").size());
    assertEquals("9", source(forward).at("/codeCollisions/0/choices/1/representativeId").asText());
    assertEquals("100", source(forward).at("/codeCollisions/0/choices/1/meaningIds/1").asText());
    assertNull(forward.entries().get(1).meaningDescription());
  }

  @Test void changingTheMeaningVersionAloneDoesNotChangeTheIri() {
    var one = map(start().pv("Y", "Yes", "311", "1", "C11", null)).entries().get(0);
    var two = map(start().pv("Y", "Yes", "311", "2", "C11", null)).entries().get(0);
    assertEquals(one.iri(), two.iri());
    assertEquals("2", two.valueMeaningVersion());
  }

  @Test void declineUnidentifiedMalformedRetiredOrDuplicatedCandidates() {
    blocked("missing-meaning-identity", map(start().pv("01", "One", "311").pv("01", "Two", null, "2", null, null)));
    blocked("missing-current-label", map(start().pv("01", "One", "311").pv("01", null, "312")));
    blocked("invalid-dates", map(retired("oops").pv("01", "One", "311").pv("01", "Two", "312")));
    blocked("different-current-labels", map(retired("2022-01-01").pv("01", "Two", "312").pv("01", "Three", "313")));
    blocked("repeated-meaning-id", map(start().pv("01", "One", "311").pv("01", "Two", "312")
        .pv("01", "Three", "312").pv("02", "Ordinary", "313")));
  }

  @Test void decodeOnlyCanonicalAnswerIdentities() {
    String ns = "https://example.org/choices";
    String iri = CodeIris.iri(ns, VD, "311", " 01/%");
    assertEquals(" 01/%", CodeIris.code(ns, VD, iri));
    for (String malformed : List.of(iri + "/extra", iri + "%xx", iri.replace("/311/", "//"),
        iri.replace("code=", "codes/"), iri.replace("/311/", "/abc/"), iri.replace("%20", " "))) {
      assertNull(CodeIris.code(ns, VD, malformed));
    }
  }

  @Test void onlyCurrentLabelProjectsButEveryRowSurvivesInTheHistory() {
    for (boolean keepRetired : List.of(true, false)) {
      var input = retired("12/31/2021 0:0:0").pv("01", "New", "312").pv("1", "One", "313");
      var m = new DomainMapper(ImportOptions.defaults().withIncludeRetiredCodes(keepRetired)).map(domain(input));
      assertEquals(List.of("01", "1"), codes(m));
      var answer = m.entries().get(0);
      assertEquals("New", answer.label());
      assertEquals("312", answer.valueMeaningId());
      assertEquals(1, answer.sourceOrder());
      assertFalse(answer.retired());
      assertTrue(answer.legacyValueIds().isEmpty());
      var collision = source(m).at("/codeCollisions/0");
      assertEquals("sole-current", collision.get("decision").asText());
      assertEquals(2, collision.get("rows").size());
      assertTrue(collision.at("/rows/0/retired").asBoolean());
      assertEquals("311", collision.at("/rows/0/valueMeaningId").asText());
      assertFalse(collision.at("/rows/1/retired").asBoolean());
      assertEquals("312", collision.at("/rows/1/valueMeaningId").asText());
      var reverse = map(start().pv("01", "New", "312").pv("01", "Old", "311", "1", "C11", "2021-12-31")
          .pv("1", "One", "313"));
      assertEquals(m.ruleDigest(), reverse.ruleDigest());
    }
  }

  @Test void sharedDisplayUsesRepresentativeIdAndKeepsBothDefinitionsInEvidence() {
    var m = map(start().pv("Yes", "YES", "311", "1", "C11", null).pv("Yes", "Yes", "312", "1", "C11", null));
    var answer = m.entries().get(0);
    assertEquals("Yes", answer.label());
    assertEquals("311", answer.valueMeaningId());
    assertEquals("1", answer.valueMeaningVersion());
    assertTrue(answer.iri().endsWith("/meanings/311/code=Yes"));
    assertEquals(2, source(m).at("/codeCollisions/0/rows").size());
    assertNull(answer.meaningDescription());
    assertTrue(answer.legacyValueIds().isEmpty());
    assertEquals("shared-display", source(m).at("/codeCollisions/0/decision").asText());
    var other = map(start().pv("Y", "yes", "312", "1", "C11", null).pv("Y", "Yes", "311", "1", "C11", null));
    assertEquals("Yes", other.entries().get(0).label());
  }

  @Test void neverChooseByRecencyOrAssumeMissingIdentityOrDates() {
    for (String date : List.of("2019-12-01", "2021-02-29", "2021", "2/30/2024 1:0:0")) {
      blocked("invalid-dates", map(retired(date).pv("01", "New", "312")));
    }
    blocked("no-current-meaning", map(retired("2021-01-01").pv("01", "New", "312", "1", "C12", "2023-01-01")));
    blocked("missing-meaning-identity", map(retired("2021-01-01").pv("01", "New", null, "1", "C12", null)));
    blocked("missing-meaning-identity", map(retired("2021-01-01").pv("01", "New", "312", null, "C12", null)));
    blocked("missing-current-label", map(retired("2021-01-01").pv("01", null, "312")));
  }

  private static void distinct(DomainMapping mapping) {
    assertEquals(2, mapping.entries().size());
    assertNotEquals(mapping.entries().get(0).iri(), mapping.entries().get(1).iri());
    assertNotEquals(mapping.entries().get(0).label(), mapping.entries().get(1).label());
  }

  @Test void equalLabelsAloneAndPartialMappingsNeverJustifyCombiningMeanings() {

    distinct(map(start().pv("Y", "Yes", "311").pv("Y", "Yes", "312")));
    for (@Nullable String concept : new @Nullable String[]{null, "C11,C12", "C11:", "C11,C12,"}) {
      distinct(map(start().pv("Y", "Yes", "311", "1", concept, null)
          .pv("Y", "Yes", "312", "1", concept, null)));
    }
    var same = start().pv("Y", "Yes", "311", "1", "C11", null).pv("Y", "Yes", "312", "1", "C11", null);
    String xml = Synthetic.cde("7110011", "1").domain(same).xml();
    distinct(fromXml(xml.replaceFirst("NCI Thesaurus", "Other")));
    distinct(fromXml(xml.replaceFirst("<VMPUBLICID>",
        "<MEANINGCONCEPTDISPLAYORDER>1</MEANINGCONCEPTDISPLAYORDER><VMPUBLICID>")));
  }

  @Test void oneUnresolvedGroupBlocksEveryMemberAndStillReportsTheOtherGroups() {
    var m = map(start().pv("1", "Unable", "311").pv("1", "Difficult", null, "1", null, null)
        .pv("2", "Old", "313", "1", "C13", "2022-01-01").pv("2", "New", "314").pv("3", "Ordinary", "315"));
    blocked("missing-meaning-identity", m);
    assertEquals("sole-current", source(m).at("/codeCollisions/1/decision").asText());
  }

  private static ImportPlan.DomainState state(Synthetic.Domain first, Synthetic.Domain second) {
    String xml = Synthetic.export(Synthetic.cde("7110011", "1").domain(first).xml(),
        Synthetic.cde("7110012", "1").domain(second).xml());
    var plan = new Planner(ImportOptions.defaults()).plan(CadsrXmlReader.readXml("file.xml", xml),
        Inventory.offline(), Ledger.inMemory());
    return ApplierTest.domain(plan, new DomainKey(VD, "1")).state;
  }

  @Test void duplicateDomainRecordsMustAgreeOnHistoryEvenWhenThePublicRulesMatch() {
    var original = retired("2022-01-01").pv("01", "New", "312");
    assertEquals(ImportPlan.DomainState.CONFLICT, state(original, start().pv("01", "New", "312")));
    assertEquals(ImportPlan.DomainState.CONFLICT, state(original, retired("2023-01-01").pv("01", "New", "312")));
    assertEquals(ImportPlan.DomainState.MAPPED, state(original, start().pv("01", "New", "312")
        .pv("01", "Old", "311", "1", "C11", "2022-01-01")));
  }

  @Test void compoundMappingsNeedAnUnambiguousPositionAndOriginForEveryComponent() {
    String xml = Synthetic.cde("7110011", "1").domain(start().pv("A", "Result", "11", "1", "C11,C12", null)
        .pv("A", "Result", "12", "1", "C11,C12", null)).xml()
        .replace("NCI Thesaurus", "NCI Thesaurus, NCI Thesaurus");
    for (String positions : List.of("", "0", "0,0", "1,2", "0,foo")) {
      distinct(fromXml(withOrder(xml, positions)));
    }
    assertEquals(1, fromXml(withOrder(xml, "0, 1")).entries().size());
    assertEquals(1, fromXml(withOrder(xml, "1, 0")).entries().size());
    distinct(fromXml(withOrder(xml, "0, 1").replaceFirst("0, 1", "1, 0")));
  }

  private static String withOrder(String xml, String order) {
    return xml.replace("<VMPUBLICID>", "<MEANINGCONCEPTDISPLAYORDER>" + order
        + "</MEANINGCONCEPTDISPLAYORDER><VMPUBLICID>");
  }
}
