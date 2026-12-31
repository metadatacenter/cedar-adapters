package org.metadatacenter.cadsr.ingestor.direct;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.metadatacenter.cadsr.ingestor.direct.mapping.Canonical;
import org.metadatacenter.cadsr.ingestor.direct.mapping.ImportOptions;
import org.metadatacenter.cadsr.ingestor.direct.mapping.RuleComparator;
import org.metadatacenter.cadsr.ingestor.direct.plan.ImportPlan.FieldAction;
import org.metadatacenter.cadsr.ingestor.direct.state.Ledger;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.metadatacenter.cadsr.ingestor.direct.ApplierTest.*;
import static org.metadatacenter.cadsr.ingestor.direct.DomainMapperTest.map;

class ExternalVocabularyTest {
  private static final String EXTERNAL = "Enumerated by Reference";
  private static final String TAXON = "https://www.ncbi.nlm.nih.gov/taxonomy";
  private static final String NCIT = "https://evsexplore.semantics.cancer.gov/evsexplore/hierarchy/ncit/";

  private static Synthetic.Domain taxon(String version) {
    return new Synthetic.Domain("12136510", version, EXTERNAL, "CHARACTER").lengths(null, "50")
        .pv(TAXON, "NCBI Taxonomy", "14753627", "1", "C205300", null);
  }

  private static Synthetic.Domain disease() {
    return new Synthetic.Domain("14905524", "1", EXTERNAL, "CHARACTER").lengths(null, "100")
        .pv("Unknown", "Unknown", "5682953", "1", "C17998", null)
        .pv("Not Reported", "Not Reported", "5612322", "1", "C43234", null)
        .pv("Not Otherwise Specified", "Not Otherwise Specified", "2853071", "1", "C19594", null);
  }

  private static Synthetic.Domain completeDisease() {
    return disease().pv(NCIT + "C2991", "NCI Thesaurus Disease or Disorder", "14913198", "1", "C2991, C43816", null);
  }

  @Test void allowOnlyReviewedRowsAndRevisions() {
    assertEquals("external-enumeration-unresolved", map(taxon("2")).reasonCode());
    assertEquals("external-enumeration-unresolved",
        map(new Synthetic.Domain("11365369", "1", EXTERNAL, "CHARACTER")).reasonCode());
    for (var changed : List.of(disease(), taxon("1").lengths(null, "51"), taxon("1").unit("min"),
        taxon("1").pv(TAXON, "NCBI Taxonomy", "14753627", "1", "C205300", null),
        completeDisease().pv("extra", "Extra", "123"),
        disease().pv(NCIT + "C2991", "NCI Thesaurus Disease or Disorder", "14913198", "1", "C2991, C43816", "2020"),
        disease().pv(NCIT + "C2991", "NCI Thesaurus Disease or Disorder", "14913198", "2", "C2991, C43816", null),
        disease().pv(NCIT + "C1913", "NCI Thesaurus Disease or Disorder", "14913198", "1", "C2991, C43816", null))) {
      var refused = map(changed);
      assertEquals("external-enumeration-changed", refused.reasonCode());
      assertNull(refused.rules());
      assertTrue(refused.entries().isEmpty());
    }
  }

  @Test void digestIncludesBranchIdentityAndRelease() {
    var mapped = map(taxon("1"));
    assertTrue(mapped.entries().isEmpty());
    var rules = mapped.mappedRules();
    assertEquals("is-a", rules.at("/values/0/operator").asText());
    assertEquals("NCBITAXON", rules.at("/values/0/sourceAcronym").asText());
    for (String key : List.of("sourceSystem", "termBaseIri", "operator", "termMaxDepth", "version")) {
      ObjectNode edit = rules.deepCopy();
      ((ObjectNode) edit.at("/values/0")).remove(key);
      assertNotEquals(mapped.mappedDigest(), Canonical.ruleDigest(edit), key);
    }
    ObjectNode edit = rules.deepCopy();
    ((ObjectNode) edit.at("/values/0/version")).put("id", "a".repeat(64));
    assertNotEquals(mapped.mappedDigest(), Canonical.ruleDigest(edit));
  }

  @Test void publishMixedAndBranchOnlyDefinitionsAndProtectExistingFields() throws Exception {
    String xml = Synthetic.export(Synthetic.cde("14905532", "1").domain(completeDisease()).xml(),
        Synthetic.cde("15997557", "1").domain(completeDisease()).xml(),
        Synthetic.cde("10543100", "2").domain(taxon("1")).xml());
    var cedar = cedar();
    var ledger = Ledger.inMemory();
    var first = plan(cedar, ledger, xml);
    assertEquals(2, first.domains.size());
    var crosswalk = first.crosswalk();
    assertEquals(3, crosswalk.at("/domains/14905524v1/entries").size());
    assertEquals(0, crosswalk.at("/domains/12136510v1/entries").size());
    assertEquals(TAXON, crosswalk.at("/domains/12136510v1/externalVocabulary/references/0/link").asText());
    assertEquals(0, apply(cedar, ledger, first).failures());
    var field = fieldFor(cedar, "14905532", "1.0.0");
    assertEquals(field.at("/_valueConstraintRef/id"),
        fieldFor(cedar, "15997557", "1.0.0").at("/_valueConstraintRef/id"));
    ObjectNode rules = (ObjectNode) field.required("_valueConstraints");
    assertEquals("descendant-of", rules.at("/branches/0/operator").asText());
    assertTrue(rules.at("/branches/0/uri").asText().endsWith("#C2991"));
    var labels = new java.util.HashSet<String>();
    for (var entry : rules.required("classes")) {
      assertTrue(entry.path("uri").asText().contains("/14905524/meanings/"));
      labels.add(entry.path("label").asText());
    }
    assertEquals(Set.of("Unknown", "Not Otherwise Specified", "Not Reported"), labels);
    for (Ledger replay : List.of(ledger, Ledger.inMemory())) {
      var next = plan(cedar, replay, xml);
      assertEquals(0, next.pendingWrites());
      assertTrue(next.fields.stream().allMatch(f -> f.action == FieldAction.ALREADY_BOUND));
    }
    var mapping = map(completeDisease());
    assertEquals(RuleComparator.Verdict.SAME, RuleComparator.compare(rules, mapping).verdict());
    ObjectNode changedChoice = rules.deepCopy();
    ((ObjectNode) changedChoice.at("/classes/0")).put("type", "OntologyClass");
    assertFalse(RuleComparator.verifyProjection(changedChoice, mapping).isEmpty());
    ObjectNode changedScope = rules.deepCopy().put("includeInactive", true);
    assertFalse(RuleComparator.verifyProjection(changedScope, mapping).isEmpty());
    for (String key : List.of("uri", "operator", "version", "sourceSystem", "maxDepth")) {
      ObjectNode changed = rules.deepCopy();
      ((ObjectNode) changed.at("/branches/0")).remove(key);
      assertFalse(RuleComparator.verifyProjection(changed, mapping).isEmpty(), key);
    }
    rules.remove("branches");
    assertEquals(RuleComparator.Verdict.UNVERIFIABLE, RuleComparator.compare(rules, mapping).verdict());
    var held = field(plan(cedar, ledger, xml), "14905532", "1");
    assertEquals(FieldAction.RETAIN, held.action);
    assertEquals("external-vocabulary-review-required", held.reasonCode);
  }

  @Test void doNotRebindAnInlineFieldToAnExternalBranch() throws Exception {
    var cedar = cedar();
    cedar.seedLegacyField(FIELDS, "10543100", "2.0.0", "bibo:published", JsonNodeFactory.instance.objectNode(), "@id");
    String xml = Synthetic.export(Synthetic.cde("10543100", "2").domain(taxon("1")).xml());
    var held = field(plan(cedar, Ledger.inMemory(), xml, ImportOptions.defaults().withAllowWidening(true)), "10543100", "2");
    assertEquals(FieldAction.RETAIN, held.action);
    assertEquals("external-vocabulary-review-required", held.reasonCode);
  }
}
