package org.metadatacenter.adapters.comptox;

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Set;

/**
 * Enforces an explicit public-domain / open-license allowlist before CompTox / EPA archives are
 * emitted for CEDAR ingestion.
 */
public final class ComptoxLicensePolicy {

  /** Normalized allowlist of public-domain and open redistribution licenses. */
  public static final Set<String> ALLOWED_LICENSES = Set.of(
      "public",
      "public-domain",
      "us-gov-public-domain",
      "cc0",
      "cc0-1.0",
      "cc-by-4.0",
      "cc-by-3.0",
      "mit",
      "apache-2.0",
      "bsd-2-clause",
      "bsd-3-clause");

  private ComptoxLicensePolicy() {}

  public static boolean isAllowed(@Nullable String license) {
    if (license == null || license.isBlank()) {
      return false;
    }
    return ALLOWED_LICENSES.contains(license.trim().toLowerCase(Locale.ROOT));
  }

  public static String requireAllowed(@Nullable String license) {
    if (license == null || !isAllowed(license)) {
      throw new IllegalArgumentException(
          "Refusing to emit vocabulary under non-allowlisted license '" + license
              + "'; allowed licenses: " + ALLOWED_LICENSES);
    }
    return license.trim();
  }
}
