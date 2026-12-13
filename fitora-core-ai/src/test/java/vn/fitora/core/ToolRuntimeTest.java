package vn.fitora.core;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import vn.fitora.core.tool.Tool;
import vn.fitora.core.tool.ToolCall;
import vn.fitora.core.tool.ToolCallingModel;
import vn.fitora.core.tool.ToolFailure;
import vn.fitora.core.tool.ToolRuntime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ToolRuntimeTest {
    private final TestTool allowed = new TestTool("allowed");
    private final TestTool restricted = new TestTool("restricted");
    private final ToolRuntime runtime = new ToolRuntime(List.of(allowed, restricted),
            Map.of("stylist", Set.of("allowed")));

    @Test
    void startupRejectsDuplicatesAndPermissionsForMissingTools() {
        assertThatThrownBy(() -> new ToolRuntime(List.of(allowed, allowed), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ToolRuntime(List.of(allowed), Map.of("stylist", Set.of("missing"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void showsOnlyAllowedToolsAndExecutesOneValidatedCall() {
        var result = runtime.run("stylist", (messages, definitions, timeout) -> {
            assertThat(definitions).extracting(Tool.Definition::name).containsExactly("allowed");
            return Optional.of(new ToolCall("allowed", Map.of("value", 2)));
        }, List.of(), null);
        assertThat(result).contains(Map.of("value", 2));
        assertThat(allowed.calls).isEqualTo(1);
        assertThat(runtime.run("stylist", (messages, definitions, timeout) -> Optional.empty(),
                List.of(), null)).isEmpty();
        assertThat(allowed.calls).isEqualTo(1);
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
    }

    @Test
    void rejectsInvalidInputBeforeExecutionAndNeverReturnsInvalidOutput() {
        assertFailure("stylist", call("allowed", Map.of("value", "secret")), ToolFailure.Reason.INVALID_INPUT);
        assertThat(allowed.calls).isZero();

        assertFailure("stylist", call("allowed", Map.of("value", -1)), ToolFailure.Reason.INVALID_OUTPUT);
        assertThat(allowed.calls).isEqualTo(1);
    }

    @Test
    void discardsResultsAfterTheRunDeadline() {
        AtomicLong time = new AtomicLong();
        RunDeadline deadline = RunDeadline.after(Duration.ofNanos(10), time::get);
        allowed.afterExecution = () -> time.set(10);
        assertThatThrownBy(() -> runtime.run("stylist", call("allowed", Map.of("value", 1)),
                List.of(), deadline)).isInstanceOf(RunDeadlineExceededException.class);
        assertThat(allowed.calls).isEqualTo(1);
        assertThatThrownBy(() -> runtime.run("stylist", (messages, definitions, timeout) -> {
            throw new AssertionError("Expired deadline must prevent planning");
        }, List.of(), deadline)).isInstanceOf(RunDeadlineExceededException.class);
    }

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
