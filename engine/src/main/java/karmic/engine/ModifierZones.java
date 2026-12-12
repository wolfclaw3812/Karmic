package karmic.engine;

import java.io.IOException;

public record ModifierZones(
    double baseAdd,
    double baseMult,
    double bonusAdd,
    double bonusMult,
    double finalMult,
    double finalAdd
) {
    public static ModifierZones neutral() {
        return new ModifierZones(0, 1, 0, 1, 1, 0);
    }

    public double resolve(double base) {
        double[] values = {base, baseAdd, baseMult, bonusAdd, bonusMult, finalMult, finalAdd};
        for (double value : values) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("non-finite modifier input requires logged normalization");
            }
        }
        return resolveFinite(base);
    }

    public double resolve(double base, WarningLog warningLog, String source, String location) throws IOException {
        double maximum = Integer.MAX_VALUE;
        double normalizedBase = NumericValues.finiteOrMaximum(base, maximum, warningLog, source, location + ".base");
        double normalizedBaseAdd = NumericValues.finiteOrMaximum(
            baseAdd, maximum, warningLog, source, location + ".baseAdd"
        );
        double normalizedBaseMult = NumericValues.finiteOrMaximum(
            baseMult, maximum, warningLog, source, location + ".baseMult"
        );
        double normalizedBonusAdd = NumericValues.finiteOrMaximum(
            bonusAdd, maximum, warningLog, source, location + ".bonusAdd"
        );
        double normalizedBonusMult = NumericValues.finiteOrMaximum(
            bonusMult, maximum, warningLog, source, location + ".bonusMult"
        );
        double normalizedFinalMult = NumericValues.finiteOrMaximum(
            finalMult, maximum, warningLog, source, location + ".finalMult"
        );
        double normalizedFinalAdd = NumericValues.finiteOrMaximum(
            finalAdd, maximum, warningLog, source, location + ".finalAdd"
        );

        double value = NumericValues.finiteOrMaximum(
            normalizedBase + normalizedBaseAdd, maximum, warningLog, source, location + ".baseStep"
        );
        value = NumericValues.finiteOrMaximum(
            value * normalizedBaseMult, maximum, warningLog, source, location + ".baseMultiplierStep"
        );
        value = NumericValues.finiteOrMaximum(
            value + normalizedBonusAdd, maximum, warningLog, source, location + ".bonusAddStep"
        );
        value = NumericValues.finiteOrMaximum(
            value * normalizedBonusMult, maximum, warningLog, source, location + ".bonusMultiplierStep"
        );
        value = NumericValues.finiteOrMaximum(
            value * normalizedFinalMult, maximum, warningLog, source, location + ".finalMultiplierStep"
        );
        value = NumericValues.finiteOrMaximum(
            value + normalizedFinalAdd, maximum, warningLog, source, location + ".finalAddStep"
        );
        return Math.max(0, Math.floor(value));
    }

    private double resolveFinite(double base) {
        double result = (((base + baseAdd) * baseMult + bonusAdd) * bonusMult) * finalMult + finalAdd;
        return Math.max(0, Math.floor(result));
    }
}
