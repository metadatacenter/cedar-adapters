package org.metadatacenter.adapters.fhir.codesystem;

import org.metadatacenter.adapters.common.NeutralVocabularyWriter;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Offline CLI entrypoint for converting HL7 FHIR {@code CodeSystem} JSON files and FHIR NPM
 * {@code .tgz} packages into {@code CEDAR-VOCAB-JSON} v1 files ready for
 * {@code IngestJob --source neutral-file <path>}.
 */
public final class FhirAdapterCli {

  private static final String USAGE = String.join("\n",
      "Usage:",
      "  FhirAdapterCli codesystem --input <CodeSystem.json> --output <vocab.json>",
      "      [--include-examples] [--source-system <name>] [--acronym <acronym>]",
      "  FhirAdapterCli package --input <package.tgz> --output-dir <dir>",
      "      [--include-examples]");

  private FhirAdapterCli() {}

  public static void main(String[] args) throws Exception {
    if (args.length == 0) {
      throw new IllegalArgumentException(USAGE);
    }
    switch (args[0]) {
      case "codesystem" -> runCodeSystem(args);
      case "package" -> runPackage(args);
      default -> throw new IllegalArgumentException("Unknown command '" + args[0] + "'\n" + USAGE);
    }
  }

  private static void runCodeSystem(String[] args) throws Exception {
    Path input = null;
    Path output = null;
    boolean includeExamples = false;
    String sourceSystem = null;
    String acronym = null;
    for (int i = 1; i < args.length; i++) {
      if ("--input".equals(args[i]) && i + 1 < args.length) {
        input = Path.of(args[++i]);
      } else if ("--output".equals(args[i]) && i + 1 < args.length) {
        output = Path.of(args[++i]);
      } else if ("--include-examples".equals(args[i])) {
        includeExamples = true;
      } else if ("--source-system".equals(args[i]) && i + 1 < args.length) {
        sourceSystem = args[++i];
      } else if ("--acronym".equals(args[i]) && i + 1 < args.length) {
        acronym = args[++i];
      } else {
        throw new IllegalArgumentException("Unknown option: " + args[i] + "\n" + USAGE);
      }
    }
    if (input == null || output == null) {
      throw new IllegalArgumentException("codesystem requires --input <file> --output <file>\n" + USAGE);
    }
    FhirCodeSystemToNeutralConverter.Options options = new FhirCodeSystemToNeutralConverter.Options(
        includeExamples, sourceSystem, acronym, null, null, null);
    Optional<FhirCodeSystemToNeutralConverter.ConversionResult> result =
        FhirCodeSystemToNeutralConverter.convert(input, options);
    if (result.isEmpty()) {
      throw new IllegalArgumentException("Input is not an eligible FHIR CodeSystem: " + input);
    }
    var doc = result.get().document();
    NeutralVocabularyWriter.write(doc, output);
    System.out.printf("Wrote %s (%d classes, %d edges) -> %s%n",
        doc.acronym(), doc.classes().size(), doc.edges().size(), output);
  }

  private static void runPackage(String[] args) throws Exception {
    Path input = null;
    Path outputDir = null;
    boolean includeExamples = false;
    for (int i = 1; i < args.length; i++) {
      if ("--input".equals(args[i]) && i + 1 < args.length) {
        input = Path.of(args[++i]);
      } else if ("--output-dir".equals(args[i]) && i + 1 < args.length) {
        outputDir = Path.of(args[++i]);
      } else if ("--include-examples".equals(args[i])) {
        includeExamples = true;
      } else {
        throw new IllegalArgumentException("Unknown option: " + args[i] + "\n" + USAGE);
      }
    }
    if (input == null || outputDir == null) {
      throw new IllegalArgumentException("package requires --input <pkg.tgz> --output-dir <dir>\n" + USAGE);
    }
    FhirPackageToNeutralConverter.Report report =
        new FhirPackageToNeutralConverter(includeExamples).convertPackage(input, outputDir);
    System.out.printf("Package %s (%s): scanned=%d converted=%d skipped=%d failed=%d -> %s%n",
        report.packageName(), report.packageVersion(), report.scannedCodeSystems(),
        report.converted(), report.skipped(), report.failed(), outputDir);
  }
}
