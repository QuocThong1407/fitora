package vn.fitora.support;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

/** Validates real responses against the response schema in the checked-in OpenAPI document. */
public final class OpenApiResponseContract {
    private final Map<String, Object> spec;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public OpenApiResponseContract() throws IOException {
        try (var reader = Files.newBufferedReader(Path.of("..", "docs", "openapi", "fitora.yaml"))) {
            spec = new Yaml(new SafeConstructor(new LoaderOptions())).load(reader);
        }
    }

    @SuppressWarnings("unchecked")
    public void assertMatches(String path, String method, int expectedStatus, HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(expectedStatus);
        var paths = (Map<String, Object>) spec.get("paths");
        var pathItem = (Map<String, Object>) paths.get(path);
        var operation = (Map<String, Object>) pathItem.get(method);
        var responses = (Map<String, Object>) operation.get("responses");
        var definition = (Map<String, Object>) responses.get(Integer.toString(response.statusCode()));
        assertThat(definition).as("Documented status %s for %s %s", expectedStatus, method, path).isNotNull();
        var content = (Map<String, Object>) definition.get("content");
        if (content == null) {
            assertThat(response.body()).as("Response without documented content").isEmpty();
            return;
        }
        String media = response.headers().firstValue("Content-Type").orElseThrow().split(";", 2)[0].trim();
        assertThat(content).as("Documented content type").containsKey(media);
        var mediaDefinition = (Map<String, Object>) content.get(media);
        assertThat(mediaDefinition).containsKey("schema");
        Map<String, Object> root = new LinkedHashMap<>(spec);
        String pointer = "#/paths/" + escape(path) + "/" + method + "/responses/" + expectedStatus
                + "/content/" + escape(media) + "/schema";
        root.put("$ref", pointer);
        var schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(mapper.writeValueAsString(root));
        var errors = schema.validate(response.body(), InputFormat.JSON,
                ctx -> ctx.executionConfig(config -> config.formatAssertionsEnabled(true)));
        assertThat(errors).as("Response schema for %s %s (%s)", method, path, expectedStatus).isEmpty();
    }

    private static String escape(String key) { return key.replace("~", "~0").replace("/", "~1"); }
}
