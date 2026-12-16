package vn.fitora.core.execution;

import java.time.Duration;
import java.util.function.LongSupplier;

public final class TestDeadlines {
    private TestDeadlines() {}

    public static RunDeadline after(Duration duration, LongSupplier ticker) {
        return RunDeadline.after(duration, ticker);
    }
}
