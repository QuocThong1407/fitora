package vn.fitora.core.agent;

/** Receives sanitized progress and validated response chunks during an agent turn. */
public interface AgentStreamSink {
    AgentStreamSink NOOP = new AgentStreamSink() { };

    default void progress(String stage, String agent) { }

    default void content(String delta) { }
}
