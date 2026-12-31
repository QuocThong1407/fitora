package vn.fitora.core.agent;

import java.util.Objects;

/**
 * Evaluates an incoming AgentRequest before intent classification and agent execution.
 * Domain modules implement prompt-injection or input-safety checks behind this port.
 */
@FunctionalInterface
public interface InputGuardrail {
    InputGuardrail ALLOW_ALL = request -> Decision.allow();

    Decision evaluate(AgentRequest request);

    record Decision(boolean allowed, String reason, String safeReply) {
        public Decision {
            if (!allowed) {
                Objects.requireNonNull(reason, "reason");
                Objects.requireNonNull(safeReply, "safeReply");
            }
        }

        public static Decision allow() {
            return new Decision(true, null, null);
        }

        public static Decision reject(String reason, String safeReply) {
            return new Decision(false, reason, safeReply);
        }
    }
}
