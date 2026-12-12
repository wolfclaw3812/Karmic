package karmic.engine;

import java.io.IOException;

public final class NumericValues {
    private NumericValues() {}

    public static double finiteOrMaximum(
        double value,
        double maximum,
        WarningLog warningLog,
        String source,
        String location
    ) throws IOException {
        if (Double.isFinite(value)) {
            return value;
        }
        warningLog.record(source, location, "non-finite value replaced with " + format(maximum));
        return maximum;
    }

    private static String format(double value) {
        if (value == Math.rint(value) && value >= Long.MIN_VALUE && value <= Long.MAX_VALUE) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }
}
