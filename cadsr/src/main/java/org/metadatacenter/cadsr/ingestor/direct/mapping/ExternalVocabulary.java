package org.metadatacenter.cadsr.ingestor.direct.mapping;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.cadsr.ingestor.direct.model.DomainKey;
import org.metadatacenter.cadsr.ingestor.direct.source.SourcePermissibleValue;
import org.metadatacenter.cadsr.ingestor.direct.source.SourceValueDomain;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reviewed caDSR reference rows and their CEDAR branches. Never infer a vocabulary from a URL or a field name. */
record ExternalVocabulary(Vocabulary vocabulary, String maxLength, List<Branch> branches,
                          Map<String, Meaning> fallbacks) {
  private static final JsonNodeFactory F = JsonNodeFactory.instance;

  record Vocabulary(String acronym, String name, String versionId, @Nullable String declaredVersion,
                    @Nullable String effectiveDate) {
    ObjectNode version() {
      ObjectNode pin = F.objectNode().put("id", versionId);
      if (declaredVersion != null) pin.put("declaredVersion", declaredVersion);
      if (effectiveDate != null) pin.put("effectiveDate", effectiveDate);
      return pin;
    }
  }

  record Meaning(String id, String label, String concepts) {
    boolean matches(SourcePermissibleValue row) {
      return id.equals(row.valueMeaningId()) && "1".equals(row.valueMeaningVersion())
          && label.equals(row.meaning()) && concepts.equals(row.concepts()) && !row.isRetired();
    }
  }

  record Branch(String link, Meaning meaning, String iri, String label, String operator) {}

  private static final Vocabulary NCIT = new Vocabulary("NCIT", "NCI Thesaurus",
      "b8d0c740da33ea43983d9d3e8787136d21fe784659e94ad8eef40514564f6afb", "26.11e", "2026-12-02");
  private static final Vocabulary HGNC = new Vocabulary("HGNC", "HUGO Gene Nomenclature",
      "e7426f881819a5409d5b273de9387e8a3b58a153491e35005d671b121371ee11", "dev", "2026-11-23");
  private static final Vocabulary TAXON = new Vocabulary("NCBITAXON", "NCBI organismal classification",
      "0075bf9505ffab5467144b98f37694fcf17873a30ce0cc48b02b7546ea709fc7", null, null);

  private static final Map<String, Meaning> NCIT_CHOICES = Map.of(
      "Unknown", new Meaning("5682953", "Unknown", "C17998"),
      "Not Reported", new Meaning("5612322", "Not Reported", "C43234"),
      "Not Otherwise Specified", new Meaning("2853071", "Not Otherwise Specified", "C19594"));

  private static Branch ncit(String code, String label, String meaningId) {
    return new Branch("https://evsexplore.semantics.cancer.gov/evsexplore/hierarchy/ncit/" + code,
        new Meaning(meaningId, "NCI Thesaurus " + label, code + ", C43816"),
        "http://ncicb.nci.nih.gov/xml/owl/EVS/Thesaurus.owl#" + code, label, "descendant-of");
  }

  private static final Map<DomainKey, ExternalVocabulary> REVIEWED = Map.of(
      new DomainKey("14905524", "1"), new ExternalVocabulary(NCIT, "100", List.of(
          ncit("C2991", "Disease or Disorder", "14913198")), NCIT_CHOICES),
      new DomainKey("14912947", "1"), new ExternalVocabulary(NCIT, "200", List.of(
          ncit("C1909", "Pharmacologic Substance", "14912951"),
          ncit("C1913", "Drug or Chemical by Structure", "14905526")), NCIT_CHOICES),
      new DomainKey("12136510", "1"), new ExternalVocabulary(TAXON, "50", List.of(
          new Branch("https://www.ncbi.nlm.nih.gov/taxonomy", new Meaning("14753627", "NCBI Taxonomy", "C205300"),
              "http://purl.obolibrary.org/obo/NCBITaxon_1", "root", "is-a")), Map.of()),
      new DomainKey("12461466", "1"), new ExternalVocabulary(HGNC, "25", List.of(
          new Branch("https://www.genenames.org/", new Meaning("12126009", "HUGO Gene Nomenclature Database", "C207059"),
              "http://ontology.scibite.com/ontology/hgnc/SHGNC_00001", "all genes", "descendant-of")), Map.of()));

  static @Nullable ExternalVocabulary reviewed(DomainKey key) {
    return REVIEWED.get(key);
  }

  /** A changed, additional, duplicate or missing row requires review of the whole domain. */
  boolean matches(SourceValueDomain domain) {
    if (!"Enumerated by Reference".equals(domain.valueDomainType()) || !"CHARACTER".equals(domain.datatype())
        || !maxLength.equals(domain.maximumLength()) || domain.minimumLength() != null
        || domain.unitOfMeasure() != null || domain.displayFormat() != null || domain.decimalPlace() != null
        || domain.minimumValue() != null || domain.maximumValue() != null) return false;
    Set<String> seen = new HashSet<>();
    for (SourcePermissibleValue row : domain.permissibleValues()) {
      String code = row.code();
      if (code == null || !seen.add(code)) return false;
      Meaning expected = fallbacks.get(code);
      if (expected == null) {
        expected = branches.stream().filter(b -> b.link().equals(code)).map(Branch::meaning).findFirst().orElse(null);
      }
      if (expected == null || !expected.matches(row)) return false;
    }
    return seen.size() == branches.size() + fallbacks.size();
  }

  void addBranches(ArrayNode values) {
    for (Branch branch : branches) {
      values.addObject().put("type", "branch").put("sourceSystem", "bioportal")
          .put("sourceAcronym", vocabulary.acronym()).put("sourceName", vocabulary.name())
          .put("termBaseIri", branch.iri()).put("termBaseLabel", branch.label()).put("termMaxDepth", 0)
          .put("operator", branch.operator()).set("version", vocabulary.version());
    }
  }

  /** Keep reference links and export widths in the crosswalk, outside the list of answer IRIs. */
  ObjectNode evidence() {
    ObjectNode source = F.objectNode().put("datatype", "CHARACTER").put("maximumLength", maxLength);
    ArrayNode refs = source.putArray("references");
    for (Branch branch : branches) {
      refs.addObject().put("link", branch.link()).put("valueMeaningId", branch.meaning().id())
          .put("termBaseIri", branch.iri());
    }
    return source;
  }
}
