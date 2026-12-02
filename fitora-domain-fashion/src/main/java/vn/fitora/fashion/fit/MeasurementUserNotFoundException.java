package vn.fitora.fashion.fit;

public final class MeasurementUserNotFoundException extends RuntimeException {
    public MeasurementUserNotFoundException() { super("User account is not available."); }
}
