package org.metadatacenter.adapters.common;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Parses and validates {@code CEDAR-VOCAB-JSON} v1 documents.
 */
public final class NeutralVocabularyReader {

  private static final ObjectMapper JSON = new ObjectMapper();

  private NeutralVocabularyReader() {}

  public static NeutralVocabularyDocument read(Path file) throws IOException {
    Objects.requireNonNull(file, "file");
    NeutralVocabularyDocument doc = JSON.readValue(file.toFile(), NeutralVocabularyDocument.class);
    NeutralVocabularyValidator.validate(doc);
    return doc;
  }

  public static NeutralVocabularyDocument read(InputStream input) throws IOException {
    Objects.requireNonNull(input, "input");
    NeutralVocabularyDocument doc = JSON.readValue(input, NeutralVocabularyDocument.class);
    NeutralVocabularyValidator.validate(doc);
    return doc;
  }

  public static NeutralVocabularyDocument read(String json) throws IOException {
    Objects.requireNonNull(json, "json");
    NeutralVocabularyDocument doc = JSON.readValue(json, NeutralVocabularyDocument.class);
    NeutralVocabularyValidator.validate(doc);
    return doc;
  }

  public static NeutralVocabularyDocument read(byte[] jsonBytes) throws IOException {
    Objects.requireNonNull(jsonBytes, "jsonBytes");
    NeutralVocabularyDocument doc = JSON.readValue(jsonBytes, NeutralVocabularyDocument.class);
    NeutralVocabularyValidator.validate(doc);
    return doc;
  }
}
