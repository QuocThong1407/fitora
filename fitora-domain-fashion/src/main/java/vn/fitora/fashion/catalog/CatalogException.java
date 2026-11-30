package vn.fitora.fashion.catalog;

public final class CatalogException extends RuntimeException {
    public enum Reason {
        INVALID_QUERY,
        UNAVAILABLE
    }

    private final Reason reason;
    private final String parameter;

    private CatalogException(Reason reason, String parameter, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
        this.parameter = parameter;
    }

    public static CatalogException invalidQuery(String parameter, String message) {
        return new CatalogException(Reason.INVALID_QUERY, parameter, message, null);
    }

    public static CatalogException unavailable(Throwable cause) {
        return new CatalogException(Reason.UNAVAILABLE, null, "The product catalog is temporarily unavailable.", cause);
    }

    public Reason reason() {
        return reason;
    }

    public String parameter() {
        return parameter;
    }
}
