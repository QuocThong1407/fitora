package vn.fitora.core.tool;

import java.util.Map;

public interface Tool<I, O> {
    Definition definition();

    I validateInput(Map<String, Object> arguments);

    O execute(I input);

    /** Validates the domain result and maps it to the public structured tool result. */
    Map<String, Object> validateOutput(I input, O output);

    record Definition(String name, String description) {
        public Definition {
            if (name == null || name.isBlank() || description == null || description.isBlank()) {
                throw new IllegalArgumentException("A tool requires a name and description");
            }
        }
    }
}
