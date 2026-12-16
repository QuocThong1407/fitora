package vn.fitora.core.run;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import vn.fitora.core.conversation.ConversationStore;
import vn.fitora.core.conversation.Message;
final class RunTestSupport {
    static RunObserver observer() { return new RunObserver() {
        public void started(UUID r, UUID c) { }
        public void finished(UUID r, UUID c, String o, String a, String e, long n) { }
        public void busy() { }
    }; }
    static RunStore runs(ConversationStore s) { return new RunStore() {
        public List<Message> begin(UUID u, UUID c, UUID r, boolean create, String m, int l) { return s.begin(u,c,create,m,l); }
        public List<Message> begin(UUID u, UUID c, UUID r, boolean create, String m, int l, UUID requestId, String hash) { return begin(u,c,r,create,m,l); }
        public void complete(UUID u, UUID c, UUID r, String a, String m) { s.appendAssistant(u,c,m); }
        public void fail(UUID u, UUID c, UUID r, String a, String e) { }
        public void timeout(UUID u, UUID c, UUID r) { }
        public Optional<Run> find(UUID u, UUID r) { return Optional.empty(); }
        public Optional<RequestMatch> findRequest(UUID u, UUID r) { return Optional.empty(); }
        public int interruptRunning() { return 0; }
    }; }
}
