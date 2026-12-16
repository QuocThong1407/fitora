package vn.fitora.core.agent;

import java.util.Set;

/** Selects a registered intent, or returns an unrecognized value when unclear. */
@FunctionalInterface
public interface IntentClassifier {
    String classify(AgentRequest request, Set<String> registeredIntents);
}
