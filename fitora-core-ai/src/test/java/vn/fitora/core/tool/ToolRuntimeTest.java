package vn.fitora.core.tool;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.execution.RunDeadline;
import vn.fitora.core.execution.RunDeadlineExceededException;
import vn.fitora.core.execution.TestDeadlines;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ToolRuntimeTest {
    private final TestTool allowed = new TestTool("allowed");
    private final TestTool restricted = new TestTool("restricted");
    private final List<Event> events = new ArrayList<>();
    private final ToolRuntime runtime = new ToolRuntime(List.of(allowed, restricted),
            Map.of("stylist", Set.of("allowed")),
            (runId, tool, outcome, duration) -> events.add(new Event(runId, tool, outcome, duration)));

    @Test
    void startupRejectsDuplicatesAndPermissionsForMissingTools() {
        assertThatThrownBy(() -> new ToolRuntime(List.of(allowed, allowed), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ToolRuntime(List.of(allowed), Map.of("stylist", Set.of("missing"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void showsOnlyAllowedToolsAndExecutesOneValidatedCall() {
        UUID runId = UUID.randomUUID();
        var result = runtime.run("stylist", (messages, definitions, timeout) -> {
            assertThat(definitions).extracting(Tool.Definition::name).containsExactly("allowed");
            return Optional.of(new ToolCall("allowed", Map.of("value", 2)));
        }, List.of(), null, runId);
        assertThat(result).contains(Map.of("value", 2));
        assertThat(allowed.calls).isEqualTo(1);
        assertThat(runtime.run("stylist", (messages, definitions, timeout) -> Optional.empty(),
                List.of(), null)).isEmpty();
        assertThat(allowed.calls).isEqualTo(1);
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.runId()).isEqualTo(runId);
            assertThat(event.outcome()).isEqualTo("COMPLETED");
            assertThat(event.duration()).isNotNull();
        });
    }

    @Test
    void deniesUnregisteredAndUnauthorizedToolsBeforeExecution() {
        assertFailure("stylist", call("missing", Map.of("value", 1)), ToolFailure.Reason.UNKNOWN_TOOL);
        assertFailure("stylist", call("restricted", Map.of("value", 1)), ToolFailure.Reason.FORBIDDEN);
        assertFailure("other-agent", (messages, definitions, timeout) -> {
            throw new AssertionError("An agent without permission must not call the model");
        }, ToolFailure.Reason.FORBIDDEN);
        assertThat(allowed.calls).isZero();
        assertThat(restricted.calls).isZero();
        assertThat(events).containsExactly(
                new Event(null, "unknown", "UNKNOWN_TOOL", null),
                new Event(null, "restricted", "FORBIDDEN", null),
                new Event(null, "none", "FORBIDDEN", null));
    }

    @Test
    void rejectsInvalidInputBeforeExecutionAndNeverReturnsInvalidOutput() {
        assertFailure("stylist", call("allowed", Map.of("value", "secret")), ToolFailure.Reason.INVALID_INPUT);
        assertThat(allowed.calls).isZero();

        assertFailure("stylist", call("allowed", Map.of("value", -1)), ToolFailure.Reason.INVALID_OUTPUT);
        assertThat(allowed.calls).isEqualTo(1);
        assertThat(events.getFirst()).isEqualTo(new Event(null, "allowed", "INVALID_INPUT", null));
        assertThat(events.getLast().outcome()).isEqualTo("INVALID_OUTPUT");
        assertThat(events.getLast().duration()).isNotNull();
    }

    @Test
    void discardsResultsAfterTheRunDeadline() {
        AtomicLong time = new AtomicLong();
        RunDeadline deadline = TestDeadlines.after(Duration.ofNanos(10), time::get);
        allowed.afterExecution = () -> time.set(10);
        assertThatThrownBy(() -> runtime.run("stylist", call("allowed", Map.of("value", 1)),
                List.of(), deadline)).isInstanceOf(RunDeadlineExceededException.class);
        assertThat(allowed.calls).isEqualTo(1);
        assertThatThrownBy(() -> runtime.run("stylist", (messages, definitions, timeout) -> {
            throw new AssertionError("Expired deadline must prevent planning");
        }, List.of(), deadline)).isInstanceOf(RunDeadlineExceededException.class);
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.outcome()).isEqualTo("TIMED_OUT");
            assertThat(event.duration()).isNotNull();
        });
    }

    @Test
    void usesOnlyTheRemainingRunBudgetForTheFinalReplyAndDiscardsLateText() {
        AtomicLong time = new AtomicLong();
        RunDeadline deadline = TestDeadlines.after(Duration.ofNanos(10), time::get);
        allowed.afterExecution = () -> time.set(7);
        var model = withFollowUp(Map.of("value", 2), (result, timeout) -> {
            assertThat(result).isEqualTo(Map.of("value", 2));
            assertThat(timeout).isEqualTo(Duration.ofNanos(3));
            time.set(10);
            return "Late reply";
        });
        assertThatThrownBy(() -> runtime.runTurn("stylist", model, List.of(), deadline, null))
                .isInstanceOf(RunDeadlineExceededException.class);
        assertThat(allowed.calls).isOne();
    }

    @Test
    void neverPassesInvalidToolOutputToTheModel() {
        var model = withFollowUp(Map.of("value", -1), (result, timeout) -> {
            throw new AssertionError("Invalid output must not reach the provider");
        });
        assertThatThrownBy(() -> runtime.runTurn("stylist", model, List.of(), null, null))
                .isInstanceOfSatisfying(ToolFailure.class,
                        failure -> assertThat(failure.reason()).isEqualTo(ToolFailure.Reason.INVALID_OUTPUT));
    }

    @Test
    void reportsCancelledExecutionAndDoesNotLetObserverFailureChangeResults() {
        allowed.afterExecution = () -> { throw new CancellationException(); };
        assertThatThrownBy(() -> runtime.run("stylist", call("allowed", Map.of("value", 1)), List.of(), null))
                .isInstanceOf(CancellationException.class);
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.outcome()).isEqualTo("CANCELLED");
            assertThat(event.duration()).isNotNull();
        });
        allowed.afterExecution = () -> { };
        var failingObserver = new ToolRuntime(List.of(allowed), Map.of("stylist", Set.of("allowed")),
                (runId, tool, outcome, duration) -> { throw new IllegalStateException("monitor unavailable"); });
        assertThat(failingObserver.run("stylist", call("allowed", Map.of("value", 1)), List.of(), null))
                .contains(Map.of("value", 1));
    }

    private record Event(UUID runId, String tool, String outcome, Duration duration) { }

    private void assertFailure(String agent, ToolCallingModel model, ToolFailure.Reason reason) {
        assertThatThrownBy(() -> runtime.run(agent, model, List.of(), null))
                .isInstanceOfSatisfying(ToolFailure.class, ex -> {
                    assertThat(ex.reason()).isEqualTo(reason);
                    assertThat(ex.getMessage()).isEqualTo(reason.name());
                    assertThat(ex.getCause()).isNull();
                });
    }

    private static ToolCallingModel call(String tool, Map<String, Object> arguments) {
        return (messages, definitions, timeout) -> Optional.of(new ToolCall(tool, arguments));
    }

    private static ToolCallingModel withFollowUp(Map<String, Object> arguments, ToolCallingModel.FollowUp followUp) {
        return new ToolCallingModel() {
            @Override
            public Optional<ToolCall> chooseTool(List<Message> messages, List<Tool.Definition> tools, Duration timeout) {
                return Optional.of(new ToolCall("allowed", arguments));
            }

            @Override
            public Optional<Proposal> propose(List<Message> messages, List<Tool.Definition> tools, Duration timeout) {
                return chooseTool(messages, tools, timeout).map(call -> new Proposal(call, Optional.of(followUp)));
            }
        };
    }

    private static final class TestTool implements Tool<Integer, Integer> {
        private final Definition definition;
        private int calls;
        private Runnable afterExecution = () -> { };

        TestTool(String name) {
            definition = new Definition(name, "Test tool");
        }

        @Override
        public Definition definition() { return definition; }

        @Override
        public Integer validateInput(Map<String, Object> arguments) {
            return (Integer) arguments.get("value");
        }

        @Override
        public Integer execute(Integer input) {
            calls++;
            afterExecution.run();
            return input;
        }

        @Override
        public Map<String, Object> validateOutput(Integer input, Integer output) {
            if (output < 0) throw new IllegalArgumentException("sensitive result");
            return Map.of("value", output);
        }
    }
}
