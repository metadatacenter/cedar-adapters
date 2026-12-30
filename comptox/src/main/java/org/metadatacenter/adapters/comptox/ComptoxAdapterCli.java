package org.metadatacenter.adapters.comptox;

import org.metadatacenter.adapters.common.NeutralVocabularyDocument;
import org.metadatacenter.adapters.common.NeutralVocabularyWriter;
import org.metadatacenter.adapters.common.RawArchiveWriter;

import java.nio.file.Path;

/**
 * Offline CLI entrypoint for listing supported EPA SRS / CompTox vocabularies, fetching and
 * archiving raw CTX API v1.2.0 payloads with SHA-256 provenance, and converting offline archives
 * into {@code CEDAR-VOCAB-JSON} v1 files ready for {@code IngestJob --source neutral-file <path>}.
 */
public final class ComptoxAdapterCli {

  private static final String USAGE = String.join("\n",
      "Usage:",
      "  ComptoxAdapterCli list",
      "      (lists all supported audited CompTox vocabularies)",
      "  ComptoxAdapterCli fetch [--vocab <id> | --ctx-list <listName>] --output-archive <archive.json>",
      "      (defaults to --vocab epa-pfas; requires CEDAR_COMP_TOX_API_KEY in environment)",
      "  ComptoxAdapterCli convert --input <archive.json> --output <vocab.json>",
      "      [--beilstein drop|keep] [--source-system <name>] [--acronym <acronym>]",
      "      [--license <id>] [--attribution <text>]",
      "      (defaults to --beilstein drop)");

  private ComptoxAdapterCli() {}

  public static void main(String[] args) throws Exception {
    if (args.length == 0) {
      throw new IllegalArgumentException(USAGE);
    }
    String command = args[0];
    switch (command) {
      case "list" -> runList();
      case "fetch" -> runFetch(args);
      case "convert" -> runConvert(args);
      default -> throw new IllegalArgumentException("Unknown command '" + command + "'\n" + USAGE);
    }
  }

  private static void runList() {
    for (ComptoxVocabulary vocab : ComptoxVocabulary.values()) {
      System.out.printf("%-18s %-18s %-12s %-22s %s%n",
          vocab.cliId(), vocab.acronym(), vocab.relationType(), vocab.license(), vocab.title());
    }
  }

  private static void runFetch(String[] args) throws Exception {
    Path outputArchive = null;
    String vocabId = null;
    String ctxList = null;
    for (int i = 1; i < args.length; i++) {
      if ("--output-archive".equals(args[i]) && i + 1 < args.length) {
        outputArchive = Path.of(args[++i]);
      } else if ("--vocab".equals(args[i]) && i + 1 < args.length) {
        vocabId = args[++i];
      } else if ("--ctx-list".equals(args[i]) && i + 1 < args.length) {
        ctxList = args[++i];
      } else {
        throw new IllegalArgumentException("Unknown option: " + args[i] + "\n" + USAGE);
      }
    }
    if (outputArchive == null) {
      throw new IllegalArgumentException("fetch requires --output-archive <path>\n" + USAGE);
    }
    if (vocabId != null && ctxList != null) {
      throw new IllegalArgumentException("Specify either --vocab or --ctx-list, not both\n" + USAGE);
    }
    String apiKey = System.getenv("CEDAR_COMP_TOX_API_KEY");
    ComptoxArchiveFetcher fetcher = new ComptoxArchiveFetcher(apiKey == null ? "" : apiKey);
    RawArchiveWriter.ArchivedPayload archived;
    if (ctxList != null) {
      archived = fetcher.fetchCtxChemicalList(ctxList, outputArchive);
    } else {
      ComptoxVocabulary vocabulary = vocabId == null ? ComptoxVocabulary.EPA_PFAS : ComptoxVocabulary.parse(vocabId);
      archived = fetcher.fetchVocabulary(vocabulary, outputArchive);
    }
    System.out.printf("Archived CompTox collection to %s (sha256=%s, bytes=%d)%n",
        archived.file(), archived.sha256(), archived.byteSize());
  }

  private static void runConvert(String[] args) throws Exception {
    Path input = null;
    Path output = null;
    BeilsteinSynonymFilter.Mode beilstein = BeilsteinSynonymFilter.DEFAULT_MODE;
    String sourceSystem = ComptoxToNeutralConverter.DEFAULT_SOURCE_SYSTEM;
    String acronym = null;
    String license = null;
    String attribution = null;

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
      } else if ("--attribution".equals(args[i]) && i + 1 < args.length) {
        attribution = args[++i];
      } else {
        throw new IllegalArgumentException("Unknown option: " + args[i] + "\n" + USAGE);
      }
    }
    if (input == null || output == null) {
      throw new IllegalArgumentException("convert requires --input <archive.json> --output <vocab.json>\n" + USAGE);
    }

    ComptoxToNeutralConverter.Options opts = new ComptoxToNeutralConverter.Options(
        beilstein, sourceSystem, acronym, license, attribution, true);
    NeutralVocabularyDocument doc = ComptoxToNeutralConverter.convert(input, opts);
    NeutralVocabularyWriter.write(doc, output);
    System.out.printf("Wrote %s (%d classes, %d %s edges) -> %s%n",
        doc.acronym(), doc.classes().size(), doc.edges().size(), doc.relationType(), output);
  }
}
