package vn.fitora.bootstrap.chat.stream;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vn.fitora.bootstrap.chat.ChatRequest;
import vn.fitora.core.run.ConversationService;
import vn.fitora.core.run.RunObserver;

@RestController
@RequestMapping("/api/chat")
public class ChatStreamController {
    private final ConversationService conversations;
    private final RunObserver observer;

    public ChatStreamController(ConversationService conversations, RunObserver observer) {
        this.conversations = conversations;
        this.observer = observer;
    }

    @PostMapping("/stream")
    public SseEmitter stream(Authentication authentication, @Valid @RequestBody ChatRequest body,
            HttpServletResponse response) {
        UUID userId = UUID.fromString(authentication.getName());
        ConversationService.AdmittedRun admitted = conversations.admit(
                userId, body.sessionId(), body.message(), body.requestId());
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");

        SseEmitter emitter = new SseEmitter(0L);
        SseRunEventSink sink = new SseRunEventSink(emitter, admitted.runId(), observer);
        emitter.onCompletion(sink::onTransportClosed);
        emitter.onError(ex -> sink.onTransportClosed());
        conversations.startStream(admitted, sink);
        return emitter;
    }
}
