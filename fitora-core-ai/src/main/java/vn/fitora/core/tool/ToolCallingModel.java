package vn.fitora.core.tool;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import vn.fitora.core.conversation.Message;

/** Optional provider capability for proposing a single tool call or requesting clarification. */
@FunctionalInterface
public interface ToolCallingModel {
    Optional<ToolCall> chooseTool(List<Message> messages, List<Tool.Definition> allowedTools, Duration timeout);
}
