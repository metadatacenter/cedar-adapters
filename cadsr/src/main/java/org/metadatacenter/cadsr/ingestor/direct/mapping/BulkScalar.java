package org.metadatacenter.cadsr.ingestor.direct.mapping;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.cadsr.ingestor.cde.CadsrConstants;
import org.metadatacenter.cadsr.ingestor.direct.model.DomainKey;
import org.metadatacenter.cadsr.ingestor.direct.model.DomainMapping;
import org.metadatacenter.cadsr.ingestor.direct.model.Finding;
import org.metadatacenter.cadsr.ingestor.direct.source.SourceValueDomain;

import java.util.List;

/** Scalar types and explicit quantity representations in bulk XML. */
final class BulkScalar {
  static final String SAS_CHAR = "SAS Char";
  static final String FLOATING_POINT = "Floating-point";

  private BulkScalar() {
  }

  static boolean matches(SourceValueDomain domain) {
    return SAS_CHAR.equals(domain.datatype()) || FLOATING_POINT.equals(domain.datatype()) || elapsedMinutes(domain);
  }

  /** TIME with a minute unit and no clock mask represents an amount, including fractional minutes. */
  static boolean elapsedMinutes(SourceValueDomain domain) {
    return CadsrConstants.TIME.equals(domain.datatype()) && "min".equals(domain.unitOfMeasure())
        && domain.displayFormat() == null;
  }

  static @Nullable DomainMapping check(SourceValueDomain domain, DomainKey key, String name, List<Finding> findings) {
    if (!domain.permissibleValues().isEmpty()) {
      return DomainMapping.unsupported(key, name, "scalar-permissible-values",
          "A non-enumerated " + domain.datatype() + " domain also lists permissible values. Review the source "
              + "before using a scalar constraint.", findings);
    }
    if (SAS_CHAR.equals(domain.datatype())) {
      if (domain.minimumValue() != null || domain.maximumValue() != null || domain.decimalPlace() != null
          || domain.unitOfMeasure() != null) {
        return DomainMapping.unsupported(key, name, "string-quantity-unsupported",
            "SAS Char has a numeric bound, precision or unit that a string constraint cannot enforce.", findings);
      }
    }
    return null;
  }

  /** Preserve source facets separately from the normalized CEDAR rules and their digest. */
  static DomainMapping withSource(DomainMapping mapped, SourceValueDomain domain) {
    ObjectNode source = JsonNodeFactory.instance.objectNode();
    source.put("datatype", domain.datatype());
    source.put("minimumLength", domain.minimumLength());
    source.put("maximumLength", domain.maximumLength());
    source.put("minimumValue", domain.minimumValue());
    source.put("maximumValue", domain.maximumValue());
    source.put("decimalPlace", domain.decimalPlace());
    source.put("unitOfMeasure", domain.unitOfMeasure());
    source.put("displayFormat", domain.displayFormat());
    return new DomainMapping(mapped.key(), mapped.status(), mapped.kind(), mapped.name(), mapped.description(),
        mapped.rules(), mapped.ruleDigest(), mapped.entries(), mapped.reasonCode(), mapped.reasonDetail(),
        mapped.findings(), mapped.fieldUi(), source);
  }
}
