package org.metadatacenter.adapters.comptox;

import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Configurable filter for Beilstein-sourced chemical synonyms from EPA CompTox.
 *
 * <p>{@link Mode#DROP} (recommended for strict public-domain redistribution) omits names that
 * appear only in CompTox's {@code beilstein} group; {@link Mode#KEEP} retains them alongside
 * EPA's {@code valid} and {@code good} groups.
 */
public final class BeilsteinSynonymFilter {

  public enum Mode {
    DROP,
    KEEP;

    public static Mode parse(@Nullable String raw) {
      if (raw == null || raw.isBlank()) {
        return KEEP;
      }
      return switch (raw.trim().toLowerCase(Locale.ROOT)) {
        case "drop" -> DROP;
        case "keep" -> KEEP;
        default -> throw new IllegalArgumentException(
            "Invalid Beilstein synonym policy '" + raw + "' (expected 'drop' or 'keep')");
      };
    }
  }

  private final Mode mode;

  public BeilsteinSynonymFilter(Mode mode) {
    this.mode = mode;
  }

  public Mode mode() {
    return mode;
  }

  /**
   * Filters candidate synonyms according to {@link #mode}: names in {@code openNames} are always
   * kept; names in {@code beilsteinNames} are included only when {@link Mode#KEEP} is active.
   */
  public Set<String> select(Collection<String> openNames, Collection<String> beilsteinNames) {
    Set<String> selected = new LinkedHashSet<>();
    for (String name : openNames) {
      if (name != null && !name.isBlank()) {
        selected.add(name.trim());
      }
    }
    if (mode == Mode.KEEP) {
      for (String name : beilsteinNames) {
        if (name != null && !name.isBlank()) {
          selected.add(name.trim());
        }
      }
    }
    return selected;
  }
}
