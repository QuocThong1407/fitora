// fitora-domain-fashion/src/main/java/vn/fitora/fashion/fit/Range.java
package vn.fitora.fashion.fit;

/** Khoảng [min, max] gồm cả hai đầu. */
public record Range(double min, double max) {
    public boolean contains(double value) {
        return value >= min && value <= max;
    }
}