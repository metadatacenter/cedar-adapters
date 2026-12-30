package org.metadatacenter.adapters.comptox;

import org.metadatacenter.adapters.common.NeutralVocabularyDocument;
import org.metadatacenter.adapters.common.NeutralVocabularyWriter;
import org.metadatacenter.adapters.common.RawArchiveWriter;

import java.nio.file.Path;

/**
 * Offline CLI entrypoint for fetching EPA SRS / CompTox archives and converting them into
 * {@code CEDAR-VOCAB-JSON} v1 files ready for {@code IngestJob --source neutral-file <path>}.
 */
public final class ComptoxAdapterCli {

  private static final String USAGE = String.join("\n",
      "Usage:",
      "  ComptoxAdapterCli fetch --output-archive <archive.json>",
      "      (requires CEDAR_COMP_TOX_API_KEY in environment)",
      "  ComptoxAdapterCli convert --input <archive.json> --output <vocab.json>",
      "      [--beilstein keep|drop] [--source-system <name>] [--acronym <acronym>] [--license <id>]");

  private ComptoxAdapterCli() {}

  public static void main(String[] args) throws Exception {
    if (args.length == 0) {
      throw new IllegalArgumentException(USAGE);
    }
    String command = args[0];
    switch (command) {
      case "fetch" -> runFetch(args);
      case "convert" -> runConvert(args);
      default -> throw new IllegalArgumentException("Unknown command '" + command + "'\n" + USAGE);
    }
  }

  private static void runFetch(String[] args) throws Exception {
    Path outputArchive = null;
    for (int i = 1; i < args.length; i++) {
      if ("--output-archive".equals(args[i]) && i + 1 < args.length) {
        outputArchive = Path.of(args[++i]);
      } else {
        throw new IllegalArgumentException("Unknown option: " + args[i] + "\n" + USAGE);
      }
    }
    if (outputArchive == null) {
      throw new IllegalArgumentException("fetch requires --output-archive <path>\n" + USAGE);
    }
    String apiKey = System.getenv("CEDAR_COMP_TOX_API_KEY");
    ComptoxArchiveFetcher fetcher = new ComptoxArchiveFetcher(apiKey == null ? "" : apiKey);
    RawArchiveWriter.ArchivedPayload archived = fetcher.fetchDefaultPfas(outputArchive);
    System.out.printf("Archived CompTox collection to %s (sha256=%s, bytes=%d)%n",
        archived.file(), archived.sha256(), archived.byteSize());
  }

  private static void runConvert(String[] args) throws Exception {
    Path input = null;
    Path output = null;
    BeilsteinSynonymFilter.Mode beilstein = BeilsteinSynonymFilter.Mode.KEEP;
    String sourceSystem = ComptoxToNeutralConverter.DEFAULT_SOURCE_SYSTEM;
    String acronym = null;
    String license = null;

    for (int i = 1; i < args.length; i++) {
      if ("--input".equals(args[i]) && i + 1 < args.length) {
        input = Path.of(args[++i]);
      } else if ("--output".equals(args[i]) && i + 1 < args.length) {
        output = Path.of(args[++i]);
      } else if ("--beilstein".equals(args[i]) && i + 1 < args.length) {
        beilstein = BeilsteinSynonymFilter.Mode.parse(args[++i]);
      } else if ("--source-system".equals(args[i]) && i + 1 < args.length) {
        sourceSystem = args[++i];
      } else if ("--acronym".equals(args[i]) && i + 1 < args.length) {
        acronym = args[++i];
      } else if ("--license".equals(args[i]) && i + 1 < args.length) {
        license = args[++i];
      } else {
        throw new IllegalArgumentException("Unknown option: " + args[i] + "\n" + USAGE);
      }
    }
    if (input == null || output == null) {
      throw new IllegalArgumentException("convert requires --input <archive.json> --output <vocab.json>\n" + USAGE);
    }

    ComptoxToNeutralConverter.Options opts = new ComptoxToNeutralConverter.Options(
        beilstein, sourceSystem, acronym, license, true);
    NeutralVocabularyDocument doc = ComptoxToNeutralConverter.convert(input, opts);
    NeutralVocabularyWriter.write(doc, output);
    System.out.printf("Wrote %s (%d classes, %d membership edges) -> %s%n",
        doc.acronym(), doc.classes().size(), doc.edges().size(), output);
  }
}
