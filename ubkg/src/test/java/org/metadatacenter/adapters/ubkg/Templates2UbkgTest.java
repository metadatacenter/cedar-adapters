package org.metadatacenter.adapters.ubkg;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metadatacenter.artifacts.model.core.Status;
import org.metadatacenter.artifacts.model.core.TemplateSchemaArtifact;
import org.metadatacenter.artifacts.model.core.TextField;
import org.metadatacenter.artifacts.model.core.Version;
import org.metadatacenter.artifacts.model.renderer.JsonArtifactRenderer;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class Templates2UbkgTest
{
  private static final String STUDY = "https://repo.metadatacenter.org/templates/10000000-0000-4000-8000-000000000001";
  private static final String TITLE = "https://repo.metadatacenter.org/template-fields/10000000-0000-4000-8000-000000000002";

  @TempDir Path directory;

  @Test public void writesTheNodeAndEdgeFilesForATemplateFileOrADirectory() throws IOException
  {
    TemplateSchemaArtifact template = TemplateSchemaArtifact.builder().withName("Study").withJsonLdId(URI.create(STUDY))
      .withVersion(Version.fromString("1.2.3")).withStatus(Status.PUBLISHED)
      .withFieldSchema(TextField.builder().withName("Title").withDescription("The study title")
        .withJsonLdId(URI.create(TITLE))
        .withPropertyUri(URI.create("https://schema.metadatacenter.org/properties/10000000-0000-4000-8000-000000000003")).build())
      .build();
    Path templates = Files.createDirectory(directory.resolve("templates"));
    Path templateFile = Files.writeString(templates.resolve("study.json"),
      new JsonArtifactRenderer().renderTemplateSchemaArtifact(template).toString());
    Path nodes = directory.resolve("nodes.tsv");
    Path edges = directory.resolve("edges.tsv");

    for (List<String> source : List.of(List.of("-f", templateFile.toString()), List.of("-d", templates.toString()))) {
      Templates2Ubkg.main(new String[] { source.get(0), source.get(1), "-un", nodes.toString(), "-ue", edges.toString() });

      List<String> nodeRows = Files.readAllLines(nodes);
      assertEquals("node_id\tnode_namespace\tnode_label\tnode_definition\tnode_synonyms\tnode_dbxrefs", nodeRows.get(0));
      assertTrue(nodeRows.contains(STUDY + "\t\tStudy\t1.2.3\t\t"), nodeRows::toString);
      assertTrue(nodeRows.contains(TITLE + "\t\tTitle\tThe study title\t\t"), nodeRows::toString);
      List<String> edgeRows = Files.readAllLines(edges);
      assertEquals("subject\tpredicate\tobject", edgeRows.get(0));
      assertTrue(edgeRows.contains(STUDY + "\thas_field\t" + TITLE), edgeRows::toString);
      assertTrue(edgeRows.contains(TITLE + "\thas_datatype\thttp://www.w3.org/2001/XMLSchema#string"), edgeRows::toString);

      Files.delete(nodes);
      Files.delete(edges);
    }
  }

  @Test public void readsEveryJsonFileInTheDirectoryAndNothingElse() throws IOException
  {
    Files.writeString(directory.resolve("study.json"), "{\"schema:name\": \"Study\"}");
    Files.writeString(directory.resolve("sample.json"), "{\"schema:name\": \"Sample\"}");
    Files.writeString(directory.resolve("notes.txt"), "{\"schema:name\": \"Notes\"}");
    Path nested = Files.createDirectory(directory.resolve("nested.json"));
    Files.writeString(nested.resolve("inner.json"), "{\"schema:name\": \"Inner\"}");

    Set<String> names = Templates2Ubkg.readJsonFromFilesInDirectory(directory.toString()).stream()
      .map((ObjectNode node) -> node.get("schema:name").asText()).collect(Collectors.toSet());

    assertEquals(Set.of("Study", "Sample"), names);
  }

  @Test public void refusesAPathThatIsNotADirectoryOrAFileThatIsNotAJsonObject() throws IOException
  {
    Path file = Files.writeString(directory.resolve("study.json"), "[\"not\", \"an\", \"object\"]");
    RuntimeException notADirectory = assertThrows(RuntimeException.class,
      () -> Templates2Ubkg.readJsonFromFilesInDirectory(file.toString()));
    assertEquals("Provided path " + file + " is not a directory", notADirectory.getMessage());

    RuntimeException notAnObject = assertThrows(RuntimeException.class,
      () -> Templates2Ubkg.readJsonFromFilesInDirectory(directory.toString()));
    assertEquals("Expecting JSON object in file study.json", notAnObject.getMessage());

    Files.writeString(file, "{\"schema:name\": ");
    RuntimeException malformed = assertThrows(RuntimeException.class,
      () -> Templates2Ubkg.readJsonFromFilesInDirectory(directory.toString()));
    assertTrue(requireNonNull(malformed.getMessage()).startsWith("Error reading JSON file study.json"), malformed.getMessage());
  }
}
