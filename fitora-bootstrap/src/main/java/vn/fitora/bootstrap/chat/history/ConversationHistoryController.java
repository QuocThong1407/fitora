package vn.fitora.bootstrap.chat.history;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.fitora.core.conversation.ConversationHistoryStore;

@RestController
@RequestMapping("/api/conversations")
public final class ConversationHistoryController {
    private final ConversationHistoryStore store;
    public ConversationHistoryController(ConversationHistoryStore store) { this.store = store; }
    public record Page<T>(List<T> items, String nextCursor) { }
    public record ConversationResponse(UUID id, String title, Instant createdAt, Instant lastMessageAt, String lastMessagePreview) { }
    public record MessageResponse(UUID id, String role, String content, Instant createdAt) { }

    @GetMapping
    public ResponseEntity<Page<ConversationResponse>> conversations(Authentication auth,
            @RequestParam(defaultValue = "20") String limit, @RequestParam(required = false) String cursor) {
        int size = size(limit);
        var before = cursor == null ? null : conversationCursor(cursor);
        var rows = store.conversations(UUID.fromString(auth.getName()), before, size + 1);
        boolean more = rows.size() > size;
        var items = List.copyOf(rows.subList(0, Math.min(rows.size(), size)));
        String next = null;
        if (more) {
            var last = items.get(items.size() - 1);
            Instant activity = last.lastMessageAt() == null ? last.createdAt() : last.lastMessageAt();
            next = encode("c|" + activity + "|" + last.id());
        }
        var response = items.stream().map(c -> new ConversationResponse(c.id(), c.title(), c.createdAt(),
                c.lastMessageAt(), c.lastMessagePreview())).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Page<>(response, next));
    }

    @GetMapping("/{conversationId}/messages")
    public ResponseEntity<Page<MessageResponse>> messages(Authentication auth, @PathVariable String conversationId,
            @RequestParam(defaultValue = "20") String limit, @RequestParam(required = false) String cursor) {
        UUID id;
        try { id = UUID.fromString(conversationId); } catch (IllegalArgumentException ex) { throw new InvalidHistoryParameter(); }
        int size = size(limit);
        Long before = cursor == null ? null : messageCursor(cursor, id);
        var rows = store.messages(UUID.fromString(auth.getName()), id, before, size + 1);
        boolean more = rows.size() > size;
        var selected = rows.subList(0, Math.min(rows.size(), size));
        String next = more ? encode("m|" + id + "|" + selected.get(selected.size() - 1).sequence()) : null;
        var items = new ArrayList<>(selected.stream()
                .map(m -> new MessageResponse(m.id(), m.role(), m.content(), m.createdAt())).toList());
        Collections.reverse(items);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Page<>(List.copyOf(items), next));
    }

    private static int size(String value) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1 || parsed > 100) throw new InvalidHistoryParameter();
            return parsed;
        } catch (NumberFormatException ex) { throw new InvalidHistoryParameter(); }
    }
    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
    private static String[] decode(String value) {
        try {
            if (value.length() > 256) throw new IllegalArgumentException();
            return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8).split("\\|", -1);
        } catch (IllegalArgumentException ex) { throw new InvalidHistoryParameter(); }
    }
    private static ConversationHistoryStore.ConversationPosition conversationCursor(String value) {
        try {
            String[] parts = decode(value);
            if (parts.length != 3 || !parts[0].equals("c")) throw new IllegalArgumentException();
            return new ConversationHistoryStore.ConversationPosition(Instant.parse(parts[1]), UUID.fromString(parts[2]));
        } catch (RuntimeException ex) { throw new InvalidHistoryParameter(); }
    }
    private static Long messageCursor(String value, UUID conversation) {
        try {
            String[] parts = decode(value);
            if (parts.length != 3 || !parts[0].equals("m") || !UUID.fromString(parts[1]).equals(conversation))
                throw new IllegalArgumentException();
            long position = Long.parseLong(parts[2]);
            if (position <= 0) throw new IllegalArgumentException();
            return position;
        } catch (RuntimeException ex) { throw new InvalidHistoryParameter(); }
    }
    static final class InvalidHistoryParameter extends RuntimeException { }
}
