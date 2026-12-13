package vn.fitora.core.tool;

import java.util.Map;

public interface Tool<I, O> {
    Definition definition();

    I validateInput(Map<String, Object> arguments);

    O execute(I input);

    /** Validates the domain result and maps it to the public structured tool result. */
    Map<String, Object> validateOutput(I input, O output);

    /** The JSON schema describes arguments to the provider. Tools still validate the actual call. */
    record Definition(String name, String description, Map<String, Object> inputSchema) {
        public Definition(String name, String description) {
            this(name, description, Map.of("type", "object"));
        }

        public Definition {
            if (name == null || name.isBlank() || description == null || description.isBlank()) {
                throw new IllegalArgumentException("A tool requires a name and description");
            }
            inputSchema = Map.copyOf(inputSchema);
        }
    }
}
