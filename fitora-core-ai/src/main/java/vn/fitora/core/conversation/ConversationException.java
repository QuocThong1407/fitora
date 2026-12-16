package vn.fitora.core.conversation;

public final class ConversationException extends RuntimeException {
    public enum Reason { NOT_FOUND, USER_NOT_FOUND, BUSY }
    private final Reason reason;

    public ConversationException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
