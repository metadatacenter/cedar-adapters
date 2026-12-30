package org.metadatacenter.adapters.comptox;

import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Configurable filter for Beilstein-sourced chemical synonyms from EPA CompTox.
 *
 * <p>{@link Mode#DROP} is the default policy for clean redistribution: it omits names from
 * CompTox's {@code beilstein} synonym bucket as well as any {@code BRN *} registry number or
 * Beilstein Handbook reference that may appear in other synonym groups. {@link Mode#KEEP} is an
 * explicit opt-in that retains them alongside EPA's {@code valid} and {@code good} groups.
 */
public final class BeilsteinSynonymFilter {

  public static final Mode DEFAULT_MODE = Mode.DROP;

  /** Matches Beilstein Registry Numbers such as {@code BRN 1719555} or {@code BRN1719555}. */
  private static final Pattern BRN_PATTERN = Pattern.compile("(?i)^BRN\\s*[0-9]+$");

  /** Matches explicit Beilstein Handbook references such as {@code Beilstein Handbook Reference: 4-02-00-00790}. */
  private static final Pattern BEILSTEIN_TEXT_PATTERN = Pattern.compile("(?i).*\\bBeilstein\\b.*");

  public enum Mode {
    DROP,
    KEEP;

    public static Mode parse(@Nullable String raw) {
      if (raw == null || raw.isBlank()) {
        return DEFAULT_MODE;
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

  public BeilsteinSynonymFilter() {
    this(DEFAULT_MODE);
  }

  public BeilsteinSynonymFilter(Mode mode) {
    this.mode = mode;
  }

  public static BeilsteinSynonymFilter defaultFilter() {
    return new BeilsteinSynonymFilter(DEFAULT_MODE);
  }

  public Mode mode() {
    return mode;
  }

  /** Returns true when a synonym is a {@code BRN *} identifier or Beilstein Handbook reference. */
  public static boolean isBeilsteinReference(@Nullable String name) {
    if (name == null || name.isBlank()) {
      return false;
    }
    String trimmed = name.trim();
    return BRN_PATTERN.matcher(trimmed).matches() || BEILSTEIN_TEXT_PATTERN.matcher(trimmed).matches();
  }

  /**
   * Filters candidate synonyms according to {@link #mode}:
   * <ul>
   *   <li>In {@link Mode#DROP} (default), entries in {@code beilsteinNames} are omitted and any
   *       {@code BRN *} or Beilstein Handbook reference is stripped even from {@code openNames}.</li>
   *   <li>In {@link Mode#KEEP}, both {@code openNames} and {@code beilsteinNames} are retained.</li>
   * </ul>
   */
  public Set<String> select(Collection<String> openNames, Collection<String> beilsteinNames) {
    Set<String> selected = new LinkedHashSet<>();
    for (String name : openNames) {
      if (name != null && !name.isBlank()) {
        String trimmed = name.trim();
        if (mode == Mode.KEEP || !isBeilsteinReference(trimmed)) {
          selected.add(trimmed);
        }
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
