package vn.fitora.core.run;

/** A request identifier is already associated with a run for this user. */
public final class DuplicateRunRequestException extends RuntimeException {
    private final RunStore.RequestMatch match;
    private final boolean sameRequest;
    public DuplicateRunRequestException(RunStore.RequestMatch match, boolean sameRequest) {
        super("Request identifier already used");
        this.match = match;
        this.sameRequest = sameRequest;
    }
    public RunStore.RequestMatch match() { return match; }
    public boolean sameRequest() { return sameRequest; }
}
