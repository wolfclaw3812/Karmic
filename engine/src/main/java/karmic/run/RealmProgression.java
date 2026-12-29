package karmic.run;

import karmic.engine.EngineContracts.Realm;

import java.util.List;

public final class RealmProgression {
    public static final int MIN_REALM = 1;
    public static final int MAX_REALM = 5;
    public static final int MAX_SPIRIT_ROOT = 1024;
    public static final int MAX_PASSIVE_SLOTS = 4;

    private static final List<Realm> REALMS = List.of(
        new Realm(1, 2, 0),
        new Realm(2, 4, 1),
        new Realm(3, 6, 2),
        new Realm(4, 8, 3),
        new Realm(5, 8, 4)
    );

    private RealmProgression() {}

    public static Realm realmForLevel(int level) {
        if (level < MIN_REALM || level > MAX_REALM) {
            throw new IllegalArgumentException("Realm level must be between " + MIN_REALM + " and " + MAX_REALM);
        }
        return REALMS.get(level - 1);
    }

    public static Realm realmForLevel(int level, int bonusPassiveSlots) {
        if (bonusPassiveSlots < 0) {
            throw new IllegalArgumentException("bonusPassiveSlots must be non-negative");
        }
        Realm base = realmForLevel(level);
        if (bonusPassiveSlots == 0) {
            return base;
        }
        int passiveSlots = Math.min(MAX_PASSIVE_SLOTS, base.passiveSlots() + bonusPassiveSlots);
        return new Realm(base.level(), base.activeSlots(), passiveSlots);
    }

    public static int clampSpiritRoot(int value) {
        return Math.max(0, Math.min(MAX_SPIRIT_ROOT, value));
    }

    /**
     * Converts cumulative total Cultivation Points at run end to Karma Points using
     * floor(cbrt(totalCultivation)) with exact integer cube-root verification.
     */
    public static int cultivationToKarma(int totalCultivation) {
        if (totalCultivation < 0) {
            throw new IllegalArgumentException("totalCultivation must be non-negative");
        }
        int root = (int) Math.floor(Math.cbrt(totalCultivation));
        while ((long) (root + 1) * (root + 1) * (root + 1) <= totalCultivation) {
            root++;
        }
        while ((long) root * root * root > totalCultivation) {
            root--;
        }
        return root;
    }
}
