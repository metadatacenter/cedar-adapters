package org.metadatacenter.adapters.fhir.codesystem;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.metadatacenter.adapters.common.NeutralVocabularyWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.GZIPInputStream;

/**
 * Extracts eligible {@code CodeSystem-*.json} resources from HL7/FHIR NPM {@code .tgz} packages
 * and emits one validated {@code CEDAR-VOCAB-JSON} v1 file per CodeSystem into an output directory.
 *
 * <p>Uses a lightweight stdlib POSIX ustar/PAX/GNU-longname tar reader over {@link GZIPInputStream}
 * with zero extra external dependencies.
 */
public final class FhirPackageToNeutralConverter {

  private static final Logger LOG = LoggerFactory.getLogger(FhirPackageToNeutralConverter.class);
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final int TAR_BLOCK = 512;

  public record Report(
      String packageName,
      @Nullable String packageVersion,
      int scannedCodeSystems,
      int converted,
      int skipped,
      int failed,
      List<Path> writtenFiles) {}

  private final boolean includeExamples;

  public FhirPackageToNeutralConverter(boolean includeExamples) {
    this.includeExamples = includeExamples;
  }

  public Report convertPackage(Path tgzPath, Path outputDir) throws IOException {
    String packageName = tgzPath.getFileName().toString();
    String packageVersion = null;
    Map<String, byte[]> codeSystemEntries = new LinkedHashMap<>();

    try (InputStream fis = new BufferedInputStream(Files.newInputStream(tgzPath));
         InputStream gzis = new GZIPInputStream(fis)) {
      readTarEntries(gzis, (entryName, content) -> {
        String normalized = entryName.startsWith("./") ? entryName.substring(2) : entryName;
        String baseName = normalized.contains("/")
            ? normalized.substring(normalized.lastIndexOf('/') + 1) : normalized;
        if ("package.json".equals(baseName)
            && ("package.json".equals(normalized) || "package/package.json".equals(normalized))) {
          codeSystemEntries.put("__package.json__", content);
        } else if (baseName.startsWith("CodeSystem-") && baseName.endsWith(".json")) {
          codeSystemEntries.put(normalized, content);
        }
      });
    }

    byte[] pkgBytes = codeSystemEntries.remove("__package.json__");
    if (pkgBytes != null) {
      JsonNode pkg = JSON.readTree(pkgBytes);
      if (pkg.path("name").isTextual() && !pkg.path("name").asText().isBlank()) {
        packageName = pkg.path("name").asText().trim();
      }
      if (pkg.path("version").isTextual() && !pkg.path("version").asText().isBlank()) {
        packageVersion = pkg.path("version").asText().trim();
      }
    }

    Files.createDirectories(outputDir);
    int scanned = 0;
    int converted = 0;
    int skipped = 0;
    int failed = 0;
    List<Path> written = new ArrayList<>();

    FhirCodeSystemToNeutralConverter.Options options = new FhirCodeSystemToNeutralConverter.Options(
        includeExamples, null, null, null, packageName, packageVersion);

    for (Map.Entry<String, byte[]> entry : codeSystemEntries.entrySet()) {
      scanned++;
      try {
        Optional<FhirCodeSystemToNeutralConverter.ConversionResult> result =
            FhirCodeSystemToNeutralConverter.convert(entry.getValue(), options);
        if (result.isEmpty()) {
          skipped++;
          continue;
        }
        FhirCodeSystemToNeutralConverter.ConversionResult res = result.get();
        Path outFile = outputDir.resolve(res.document().acronym() + ".vocab.json");
        NeutralVocabularyWriter.write(res.document(), outFile);
        written.add(outFile);
        converted++;
      } catch (Exception e) {
        failed++;
        LOG.warn("Failed converting {} from {}: {}", entry.getKey(), packageName, e.getMessage());
      }
    }

    return new Report(packageName, packageVersion, scanned, converted, skipped, failed, List.copyOf(written));
  }

  @FunctionalInterface
  private interface TarEntryConsumer {
    void accept(String name, byte[] content);
  }

  private static void readTarEntries(InputStream in, TarEntryConsumer consumer) throws IOException {
    byte[] header = new byte[TAR_BLOCK];
    String nextLongName = null;
    while (true) {
      int read = readFully(in, header, 0, TAR_BLOCK);
      if (read == 0 || isAllZero(header)) {
        break;
      }
      if (read < TAR_BLOCK) {
        throw new EOFException("Truncated tar header block (" + read + " bytes)");
      }
      byte typeFlag = header[156];
      long size = parseOctalOrBase256(header, 124, 12);
      String name = nextLongName != null ? nextLongName : parseTarName(header);
      nextLongName = null;

      byte[] content = size > 0 ? readExact(in, size) : new byte[0];
      long padding = (TAR_BLOCK - (size % TAR_BLOCK)) % TAR_BLOCK;
      if (padding > 0) {
        skipExact(in, padding);
      }

      if (typeFlag == 'L') {
        nextLongName = trimNulls(new String(content, StandardCharsets.UTF_8));
      } else if (typeFlag == 'x' || typeFlag == 'g') {
        String paxPath = parsePaxPath(content);
        if (paxPath != null && typeFlag == 'x') {
          nextLongName = paxPath;
        }
      } else if (typeFlag == 0 || typeFlag == '0') {
        consumer.accept(name, content);
      }
    }
  }

  private static String parseTarName(byte[] header) {
    String name = readNullTerminated(header, 0, 100);
    String prefix = readNullTerminated(header, 345, 155);
    return prefix.isEmpty() ? name : prefix + "/" + name;
  }

  private static String readNullTerminated(byte[] buf, int offset, int maxLen) {
    int end = offset;
    int limit = offset + maxLen;
    while (end < limit && buf[end] != 0) {
      end++;
    }
    return new String(buf, offset, end - offset, StandardCharsets.UTF_8);
  }

  private static String trimNulls(String s) {
    int end = s.length();
    while (end > 0 && s.charAt(end - 1) == 0) {
      end--;
    }
    return s.substring(0, end);
  }

  private static @Nullable String parsePaxPath(byte[] paxBytes) {
    String text = new String(paxBytes, StandardCharsets.UTF_8);
    int pos = 0;
    while (pos < text.length()) {
      int sp = text.indexOf(' ', pos);
      if (sp < 0) break;
      int len;
      try {
        len = Integer.parseInt(text.substring(pos, sp));
      } catch (NumberFormatException e) {
        break;
      }
      if (len <= 0 || pos + len > text.length()) break;
      String record = text.substring(sp + 1, pos + len);
      if (record.endsWith("\n")) {
        record = record.substring(0, record.length() - 1);
      }
      if (record.startsWith("path=")) {
        return record.substring(5);
      }
      pos += len;
    }
    return null;
  }

  private static long parseOctalOrBase256(byte[] buf, int offset, int len) {
    if ((buf[offset] & 0x80) != 0) {
      long val = 0;
      for (int i = 1; i < len; i++) {
        val = (val << 8) | (buf[offset + i] & 0xffL);
      }
      return val;
    }
    long val = 0;
    int end = offset + len;
    int i = offset;
    while (i < end && (buf[i] == ' ' || buf[i] == 0)) i++;
    while (i < end && buf[i] >= '0' && buf[i] <= '7') {
      val = (val << 3) + (buf[i] - '0');
      i++;
    }
    return val;
  }

  private static boolean isAllZero(byte[] buf) {
    for (byte b : buf) {
      if (b != 0) return false;
    }
    return true;
  }

  private static int readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
    int total = 0;
    while (total < len) {
      int n = in.read(buf, off + total, len - total);
      if (n < 0) break;
      total += n;
    }
    return total;
  }

  private static byte[] readExact(InputStream in, long size) throws IOException {
    if (size > Integer.MAX_VALUE) {
      throw new IOException("Tar entry exceeds maximum supported size: " + size);
    }
    int len = (int) size;
    ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(len, 65536));
    byte[] buf = new byte[8192];
    int remaining = len;
    while (remaining > 0) {
      int n = in.read(buf, 0, Math.min(buf.length, remaining));
      if (n < 0) throw new EOFException("Unexpected EOF inside tar entry");
      out.write(buf, 0, n);
      remaining -= n;
    }
    return out.toByteArray();
  }

  private static void skipExact(InputStream in, long bytes) throws IOException {
    long remaining = bytes;
    byte[] scratch = new byte[512];
    while (remaining > 0) {
      int n = in.read(scratch, 0, (int) Math.min(scratch.length, remaining));
      if (n < 0) throw new EOFException("Unexpected EOF while skipping tar padding");
      remaining -= n;
    }
  }
}
