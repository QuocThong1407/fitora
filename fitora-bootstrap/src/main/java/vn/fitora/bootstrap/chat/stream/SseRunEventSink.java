package vn.fitora.bootstrap.chat.stream;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.core.run.RunEvent;
import vn.fitora.core.run.RunEventSink;
import vn.fitora.core.run.RunObserver;

/** Translates transport-independent Core RunEvents into SSE frames for a single HTTP response. */
final class SseRunEventSink implements RunEventSink {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final SseEmitter emitter;
    private final UUID runId;
    private final RunObserver observer;
    private final AtomicBoolean connected = new AtomicBoolean(true);
    private final AtomicBoolean terminalSent = new AtomicBoolean();
    private final AtomicBoolean disconnectRecorded = new AtomicBoolean();

    SseRunEventSink(SseEmitter emitter, UUID runId, RunObserver observer) {
        this.emitter = emitter;
        this.runId = runId;
        this.observer = observer;
    }

    @Override
    public boolean isConnected() {
        return connected.get();
    }

    @Override
    public synchronized void emit(RunEvent event) {
        boolean terminal = isTerminal(event);
        if (!connected.get()) {
            if (terminal) {
                terminalSent.set(true);
            }
            return;
        }
        String eventName = eventName(event);
        String payload = MAPPER.writeValueAsString(payload(event));
        try {
            emitter.send(SseEmitter.event().name(eventName).data(payload));
            if (terminal) {
                terminalSent.set(true);
                connected.set(false);
                emitter.complete();
            }
        } catch (IOException | RuntimeException ex) {
            connected.set(false);
            recordDisconnectOnce();
        }
    }

    void onTransportClosed() {
        connected.set(false);
        if (!terminalSent.get()) {
            recordDisconnectOnce();
        }
    }

    private void recordDisconnectOnce() {
        if (disconnectRecorded.compareAndSet(false, true)) {
            try {
                observer.streamDisconnected(runId);
            } catch (RuntimeException ignored) {
                // Telemetry must never disrupt stream teardown or run persistence.
            }
        }
    }

    private static boolean isTerminal(RunEvent event) {
        return event instanceof RunEvent.Completed
                || event instanceof RunEvent.Failed
                || event instanceof RunEvent.TimedOut;
    }

    private static String eventName(RunEvent event) {
        return switch (event) {
            case RunEvent.Started ignored -> "run_started";
            case RunEvent.Progress ignored -> "progress";
            case RunEvent.Content ignored -> "content";
            case RunEvent.Completed ignored -> "completed";
            case RunEvent.Failed ignored -> "failed";
            case RunEvent.TimedOut ignored -> "timed_out";
        };
    }

    private static Map<String, Object> payload(RunEvent event) {
        return switch (event) {
            case RunEvent.Started e -> {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("runId", e.runId());
                body.put("sessionId", e.sessionId());
                yield body;
            }
            case RunEvent.Progress e -> {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("runId", e.runId());
                body.put("stage", e.stage());
                body.put("agent", e.agent());
                yield body;
            }
            case RunEvent.Content e -> {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("runId", e.runId());
                body.put("sequence", e.sequence());
                body.put("delta", e.delta());
                yield body;
            }
            case RunEvent.Completed e -> {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("runId", e.runId());
                body.put("sessionId", e.sessionId());
                body.put("agent", e.agent());
                body.put("reply", e.reply());
                body.put("data", e.data());
                yield body;
            }
            case RunEvent.Failed e -> {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("runId", e.runId());
                body.put("sessionId", e.sessionId());
                body.put("code", e.code());
                body.put("message", e.message());
                yield body;
            }
            case RunEvent.TimedOut e -> {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("runId", e.runId());
                body.put("sessionId", e.sessionId());
                body.put("code", e.code());
                body.put("message", e.message());
                yield body;
            }
        };
    }
}
