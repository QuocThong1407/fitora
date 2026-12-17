package vn.fitora.core.tool;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import vn.fitora.core.conversation.Message;

/** Optional provider capability for proposing a single tool call or requesting clarification. */
@FunctionalInterface
public interface ToolCallingModel {
    Optional<ToolCall> chooseTool(List<Message> messages, List<Tool.Definition> allowedTools, Duration timeout);

    default Optional<Proposal> propose(List<Message> messages, List<Tool.Definition> allowedTools, Duration timeout) {
        return chooseTool(messages, allowedTools, timeout).map(call -> new Proposal(call, Optional.empty()));
    }

    record Proposal(ToolCall call, Optional<FollowUp> followUp) { }

    /** A continuation bound to one proposal and its provider conversation state. */
    @FunctionalInterface
    interface FollowUp {
        String reply(Map<String, Object> validatedOutput, Duration timeout);
    }
}
