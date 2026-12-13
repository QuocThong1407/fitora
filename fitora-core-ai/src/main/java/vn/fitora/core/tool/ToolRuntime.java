package vn.fitora.core.tool;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;
import vn.fitora.core.Message;
import vn.fitora.core.ProviderRetryPolicy;
import vn.fitora.core.RunDeadline;
import vn.fitora.core.RunDeadlineExceededException;

/** Startup registry and execution of at most one tool in a model-driven turn. */
public final class ToolRuntime {
    private final Map<String, Tool<?, ?>> registry;
    private final Map<String, List<Tool.Definition>> allowedByAgent;

    public ToolRuntime(List<Tool<?, ?>> tools, Map<String, Set<String>> permissions) {
        Map<String, Tool<?, ?>> registered = new HashMap<>();
        for (Tool<?, ?> tool : tools) {
            String name = tool.definition().name();
            if (registered.putIfAbsent(name, tool) != null) {
                throw new IllegalArgumentException("Duplicate tool registration: " + name);
            }
        }
        registry = Map.copyOf(registered);

        Map<String, List<Tool.Definition>> allowed = new HashMap<>();
        permissions.forEach((agent, names) -> allowed.put(agent, names.stream().sorted().map(name -> {
            Tool<?, ?> tool = registry.get(name);
            if (tool == null) throw new IllegalArgumentException("Permission references unregistered tool: " + name);
            return tool.definition();
        }).toList()));
        allowedByAgent = Map.copyOf(allowed);
    }

    /** Agent identity is supplied by trusted application code, never by the model or request. */
    public Optional<Map<String, Object>> run(String agent, ToolCallingModel model, List<Message> messages,
            RunDeadline deadline) {
        checkActive(deadline);
        List<Tool.Definition> allowed = allowedByAgent.getOrDefault(agent, List.of());
        if (allowed.isEmpty()) throw new ToolFailure(ToolFailure.Reason.FORBIDDEN);

        List<Message> prompt = List.copyOf(messages);
        Optional<ToolCall> proposal = deadline == null
                ? model.chooseTool(prompt, allowed, Duration.ofSeconds(30))
                : new ProviderRetryPolicy().execute(deadline, remaining -> model.chooseTool(prompt, allowed, remaining));
        checkActive(deadline);
        if (proposal == null) throw new ToolFailure(ToolFailure.Reason.INVALID_INPUT);
        return proposal.map(call -> execute(call, allowed, deadline));
    }

    private Map<String, Object> execute(ToolCall call, List<Tool.Definition> allowed, RunDeadline deadline) {
        Tool<?, ?> tool = call.name() == null ? null : registry.get(call.name());
        if (tool == null) throw new ToolFailure(ToolFailure.Reason.UNKNOWN_TOOL);
        if (allowed.stream().noneMatch(definition -> definition.name().equals(call.name()))) {
            throw new ToolFailure(ToolFailure.Reason.FORBIDDEN);
        }
        if (call.arguments() == null) throw new ToolFailure(ToolFailure.Reason.INVALID_INPUT);
        return invoke(tool, call.arguments(), deadline);
    }

    private static <I, O> Map<String, Object> invoke(Tool<I, O> tool, Map<String, Object> arguments,
            RunDeadline deadline) {
        I input = stage(() -> Objects.requireNonNull(tool.validateInput(arguments)), ToolFailure.Reason.INVALID_INPUT);
        checkActive(deadline);
        O output = stage(() -> tool.execute(input), ToolFailure.Reason.EXECUTION_FAILED);
        checkActive(deadline);
        Map<String, Object> result = stage(() -> Map.copyOf(tool.validateOutput(input, output)),
                ToolFailure.Reason.INVALID_OUTPUT);
        checkActive(deadline);
        return result;
    }

    private static <T> T stage(Supplier<T> stage, ToolFailure.Reason failure) {
        try {
            return stage.get();
        } catch (CancellationException | RunDeadlineExceededException controlFlow) {
            throw controlFlow;
        } catch (RuntimeException exception) {
            throw new ToolFailure(failure);
        }
    }

    private static void checkActive(RunDeadline deadline) {
        if (deadline != null && deadline.expired()) throw new RunDeadlineExceededException();
        if (Thread.currentThread().isInterrupted()) throw new CancellationException("Tool turn interrupted");
    }
}
