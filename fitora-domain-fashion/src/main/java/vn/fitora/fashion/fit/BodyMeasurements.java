// fitora-domain-fashion/src/main/java/vn/fitora/fashion/fit/BodyMeasurements.java
package vn.fitora.fashion.fit;

/** Số đo cơ thể người dùng (cm, kg). Trường nào chưa nhập thì null. */
public record BodyMeasurements(
        Double heightCm,
        Double weightKg,
        Double bustCm,
        Double waistCm,
        Double hipCm) {
}