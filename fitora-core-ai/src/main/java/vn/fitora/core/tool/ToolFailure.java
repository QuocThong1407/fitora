package vn.fitora.core.tool;

public final class ToolFailure extends RuntimeException {
    public enum Reason {
        UNKNOWN_TOOL,
        FORBIDDEN,
        INVALID_INPUT,
        EXECUTION_FAILED,
        INVALID_OUTPUT
    }

    private final Reason reason;

    ToolFailure(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
