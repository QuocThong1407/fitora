package vn.fitora.bootstrap.chat.run;

import java.time.Instant;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.fitora.core.run.RunStore;

@RestController
@RequestMapping("/api/runs")
public final class RunController {
    private final RunStore runs;
    public RunController(RunStore runs) { this.runs = runs; }
    public record RunResponse(UUID id, UUID conversationId, String status, String agent,
                              String errorCode, Instant startedAt, Instant finishedAt) { }
    @GetMapping("/{id}")
    public ResponseEntity<RunResponse> find(Authentication auth, @PathVariable String id) {
        UUID parsed;
        try { parsed = UUID.fromString(id); } catch (IllegalArgumentException ex) { return ResponseEntity.badRequest().build(); }
        var found = runs.find(UUID.fromString(auth.getName()), parsed);
        if (found.isEmpty()) return ResponseEntity.notFound().build();
        return response(found.get());
    }
    @GetMapping("/by-request/{requestId}")
    public ResponseEntity<RunResponse> findByRequest(Authentication auth, @PathVariable String requestId) {
        UUID parsed;
        try { parsed = UUID.fromString(requestId); } catch (IllegalArgumentException ex) { return ResponseEntity.badRequest().build(); }
        var found = runs.findRequest(UUID.fromString(auth.getName()), parsed);
        if (found.isEmpty()) return ResponseEntity.notFound().build();
        return response(found.get().run());
    }
    private static ResponseEntity<RunResponse> response(RunStore.Run run) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new RunResponse(run.id(),
                run.conversationId(), run.status(), run.agent(), run.errorCode(), run.startedAt(), run.finishedAt()));
    }
}
