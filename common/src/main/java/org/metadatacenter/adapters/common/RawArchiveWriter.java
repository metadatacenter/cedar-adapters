package org.metadatacenter.adapters.common;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Archives raw upstream API payloads and files with deterministic SHA-256 provenance digests so
 * offline conversions remain auditable and reproducible.
 */
public final class RawArchiveWriter {

  public record ArchivedPayload(Path file, String sha256, long byteSize, String archivedAt) {}

  private RawArchiveWriter() {}

  /** Writes {@code payload} atomically to {@code destination} and returns its SHA-256 provenance. */
  public static ArchivedPayload writeBytes(byte[] payload, Path destination) throws IOException {
    Objects.requireNonNull(payload, "payload");
    Objects.requireNonNull(destination, "destination");
    Path abs = destination.toAbsolutePath().normalize();
    Path parent = abs.getParent();
    if (parent != null) {
      Files.createDirectories(parent);
    }
    Path tmp = Files.createTempFile(parent != null ? parent : Path.of("."), ".archive-", ".tmp");
    try {
      Files.write(tmp, payload);
      Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(tmp);
    }
    return new ArchivedPayload(abs, sha256Hex(payload), payload.length, Instant.now().toString());
  }

  /**
   * Archives {@code payload} under {@code archiveDir} named by its SHA-256 digest plus
   * {@code extension} (for example, {@code ".json"}).
   */
  public static ArchivedPayload writeContentAddressed(byte[] payload, Path archiveDir, String extension)
      throws IOException {
    Objects.requireNonNull(payload, "payload");
    Objects.requireNonNull(archiveDir, "archiveDir");
    Objects.requireNonNull(extension, "extension");
    String sha256 = sha256Hex(payload);
    String suffix = extension.startsWith(".") ? extension : "." + extension;
    Path destination = archiveDir.resolve(sha256 + suffix);
    return writeBytes(payload, destination);
  }

  public static String sha256Hex(byte[] bytes) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  public static String sha256Hex(Path file) throws IOException {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      try (InputStream in = Files.newInputStream(file)) {
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) {
          md.update(buf, 0, n);
        }
      }
      return HexFormat.of().formatHex(md.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }
}
