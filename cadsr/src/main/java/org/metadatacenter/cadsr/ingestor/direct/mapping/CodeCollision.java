package org.metadatacenter.cadsr.ingestor.direct.mapping;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.cadsr.ingestor.direct.model.CodedEntry;
import org.metadatacenter.cadsr.ingestor.direct.source.SourcePermissibleValue;
import org.metadatacenter.cadsr.ingestor.direct.source.SourceValueDomain;

import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * A single submitted code with several value meaning identities in one source revision. The decision is about
 * what a new field can display. It never establishes which meaning was intended by an earlier response.
 */
record CodeCollision(String decision, List<SourcePermissibleValue> rows, List<Choice> choices) {
  private static final Comparator<SourcePermissibleValue> BY_ID = Comparator
      .comparing((SourcePermissibleValue r) -> new BigInteger(Objects.requireNonNull(r.valueMeaningId())))
      .thenComparing(r -> Objects.requireNonNull(r.valueMeaningId()));

  // The caller already partitioned the revision by exact code. An incomplete mapping
  // supplies no evidence for grouping, even when two labels have the same spelling.
  private record Display(String label, @Nullable String concepts, @Nullable String origin,
                         @Nullable String order, @Nullable String unmatchedId) {
    static Display of(SourcePermissibleValue row) {
      return new Display(Objects.requireNonNull(row.meaning()).toLowerCase(Locale.ROOT), row.concepts(),
          row.conceptOrigin(), row.conceptDisplayOrder(), completeMapping(row) ? null : row.valueMeaningId());
    }
  }

  record Choice(SourcePermissibleValue representative, String label, List<SourcePermissibleValue> members) {
    static Choice of(List<SourcePermissibleValue> members) {
      SourcePermissibleValue representative = members.stream().min(BY_ID).orElseThrow();
      String label = members.stream().map(r -> Objects.requireNonNull(r.meaning()))
          .min(Comparator.comparing((String s) -> !s.equals(representative.code())).thenComparing(Comparator.naturalOrder()))
          .orElseThrow();
      return new Choice(representative, label, List.copyOf(members));
    }
  }

  private static final DateTimeFormatter LEGACY_DATE = DateTimeFormatter.ofPattern("M/d/uuuu H:m:s", Locale.ROOT)
      .withResolverStyle(ResolverStyle.STRICT);

  /** Return null for an ordinary code, including repeated copies of the same meaning. */
  static @Nullable CodeCollision inspect(List<SourcePermissibleValue> rows) {
    if (rows.stream().allMatch(r -> Objects.equals(r.valueMeaningId(), rows.get(0).valueMeaningId())
        && Objects.equals(r.valueMeaningVersion(), rows.get(0).valueMeaningVersion()))) return null;
    if (rows.stream().anyMatch(r -> !CodeIris.validMeaningId(r.valueMeaningId()) || !present(r.valueMeaningVersion()))) {
      return new CodeCollision("missing-meaning-identity", rows, List.of());
    }
    if (rows.stream().anyMatch(r -> !validInterval(r))) {
      return new CodeCollision("invalid-dates", rows, List.of());
    }
    List<SourcePermissibleValue> current = rows.stream().filter(r -> !r.isRetired()).toList();
    if (current.isEmpty()) return new CodeCollision("no-current-meaning", rows, List.of());
    if (current.stream().anyMatch(r -> !present(r.meaning()))) {
      return new CodeCollision("missing-current-label", rows, List.of());
    }
    // A second version of one ID cannot distinguish two choices in a version-free IRI.
    if (current.stream().map(SourcePermissibleValue::valueMeaningId).distinct().count() != current.size()) {
      return new CodeCollision("repeated-meaning-id", rows, List.of());
    }
    var groups = new LinkedHashMap<Display, List<SourcePermissibleValue>>();
    for (var row : current) groups.computeIfAbsent(Display.of(row), k -> new ArrayList<>()).add(row);
    // Keep the existing lexical display order. Only representative selection uses numeric order.
    List<Choice> choices = groups.values().stream().map(Choice::of)
        .sorted(Comparator.comparing(c -> Objects.requireNonNull(c.representative().valueMeaningId()))).toList();
    if (choices.size() == 1) {
      return new CodeCollision(current.size() == 1 ? "sole-current" : "shared-display", rows, choices);
    }
    // Preserve the existing refusal for a disputed code that also has retired candidates.
    String reason = groups.keySet().stream().map(Display::label).distinct().count() > 1
        ? "different-current-labels" : "different-or-missing-concepts";
    return new CodeCollision(reason, rows, current.size() == rows.size() ? choices : List.of());
  }

  boolean blocked() {
    return choices.isEmpty();
  }

  @Nullable String label() {
    return choices.size() == 1 ? choices.get(0).label() : null;
  }

  /** Use the representative for identity and keep every source record in the crosswalk. */
  List<CodedEntry> entries(String namespace, String domainPublicId) {
    var counts = new HashMap<String, Integer>();
    for (var choice : choices) counts.merge(choice.label().toLowerCase(Locale.ROOT), 1, Integer::sum);
    return choices.stream().map(choice -> {
      var row = choice.representative();
      String code = Objects.requireNonNull(row.code());
      String id = Objects.requireNonNull(row.valueMeaningId());
      String version = Objects.requireNonNull(row.valueMeaningVersion());
      String label = choice.label();
      if (counts.getOrDefault(label.toLowerCase(Locale.ROOT), 0) > 1) {
        label += " [caDSR VM " + id + " v" + version + "]";
      }
      boolean single = choice.members().size() == 1;
      return new CodedEntry(code, CodeIris.iri(namespace, domainPublicId, id, code), label,
          single ? row.meaningDescription() : null, id, version, DomainMapper.splitConcepts(row.concepts()),
          row.concepts(), row.conceptOrigin(), single ? row.beginDate() : null, null,
          single ? row.alternateDefinitions() : List.of(), List.of(), row.sourceOrder(), true);
    }).toList();
  }

  ObjectNode evidence(SourceValueDomain domain) {
    ObjectNode result = JsonNodeFactory.instance.objectNode();
    result.put("code", rows.get(0).code());
    result.put("decision", decision);
    result.put("label", label());
    ArrayNode groups = result.putArray("choices");
    for (Choice choice : choices) {
      ObjectNode group = groups.addObject();
      group.put("representativeId", choice.representative().valueMeaningId());
      ArrayNode ids = group.putArray("meaningIds");
      choice.members().stream().sorted(BY_ID).forEach(row -> ids.add(row.valueMeaningId()));
    }
    ArrayNode values = result.putArray("rows");
    for (SourcePermissibleValue row : rows) {
      ObjectNode v = values.addObject();
      v.put("sourceOrder", row.sourceOrder());
      v.put("valueMeaningId", row.valueMeaningId());
      v.put("valueMeaningVersion", row.valueMeaningVersion());
      v.put("label", row.meaning());
      v.put("meaningDescription", row.meaningDescription());
      v.put("conceptsRaw", row.concepts());
      v.put("conceptOrigin", row.conceptOrigin());
      v.put("conceptDisplayOrder", row.conceptDisplayOrder());
      v.put("beginDate", row.beginDate());
      v.put("endDate", row.endDate());
      v.put("retired", row.isRetired());
      v.put("legacyValueId", LegacyAnswerIds.legacyValueId(domain, row));
      row.alternateDefinitions().forEach(v.putArray("alternateDefinitions")::add);
    }
    return result;
  }

  private static boolean present(@Nullable String s) {
    return s != null && !s.isBlank() && s.indexOf('\uFFFD') < 0;
  }

  private static boolean completeMapping(SourcePermissibleValue row) {
    String rawConcepts = row.concepts();
    String rawOrigin = row.conceptOrigin();
    if (rawConcepts == null || rawOrigin == null || !present(rawConcepts) || !present(rawOrigin)) return false;
    String[] concepts = rawConcepts.split("[,:]", -1);
    String[] systems = rawOrigin.split(",", -1);
    if (concepts.length != systems.length) return false;
    // A compound mapping needs one explicit position per component, with no duplicates or gaps.
    if (row.conceptDisplayOrder() == null) return concepts.length == 1;
    String[] positions = row.conceptDisplayOrder().split(",", -1);
    if (positions.length != concepts.length) return false;
    var remaining = new java.util.HashSet<String>();
    for (int i = 0; i < positions.length; i++) remaining.add(String.valueOf(i));
    for (String token : positions) {
      if (!remaining.remove(token.strip())) return false;
    }
    for (int i = 0; i < concepts.length; i++) {
      if (concepts[i].isBlank() || systems[i].isBlank()) return false;
    }
    return true;
  }

  private static boolean validInterval(SourcePermissibleValue row) {
    try {
      LocalDateTime begin = row.beginDate() == null ? null : date(row.beginDate());
      LocalDateTime end = row.endDate() == null ? null : date(row.endDate());
      return begin == null || end == null || !end.isBefore(begin);
    } catch (DateTimeParseException invalid) {
      return false;
    }
  }

  private static LocalDateTime date(String value) {
    return value.contains("/") ? LocalDateTime.parse(value, LEGACY_DATE) : LocalDate.parse(value).atStartOfDay();
  }
}
