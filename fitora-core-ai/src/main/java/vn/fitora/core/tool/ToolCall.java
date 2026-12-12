package vn.fitora.core.tool;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** An untrusted proposal from a provider. */
public record ToolCall(String name, Map<String, Object> arguments) {
    public ToolCall {
        if (arguments != null) {
            arguments = Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
        }
    }
}
