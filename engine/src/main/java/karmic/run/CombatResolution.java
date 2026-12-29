package karmic.run;

import java.util.Set;

public record CombatResolution(
    boolean victory,
    int resultingHp,
    Set<String> abilitiesThatDefeatedEnemy,
    int permanentMaxHpDelta
) {
    public CombatResolution {
        if (resultingHp < 0) {
            throw new IllegalArgumentException("resultingHp must be non-negative");
        }
        if (victory && resultingHp == 0) {
            throw new IllegalArgumentException("victory requires positive resultingHp");
        }
        if (permanentMaxHpDelta < 0) {
            throw new IllegalArgumentException("permanentMaxHpDelta must be non-negative");
        }
        abilitiesThatDefeatedEnemy = abilitiesThatDefeatedEnemy == null
            ? Set.of()
            : Set.copyOf(abilitiesThatDefeatedEnemy);
    }

    public CombatResolution(boolean victory, int resultingHp, Set<String> abilitiesThatDefeatedEnemy) {
        this(victory, resultingHp, abilitiesThatDefeatedEnemy, 0);
    }

    public CombatResolution(boolean victory, int resultingHp) {
        this(victory, resultingHp, Set.of(), 0);
    }

    public static CombatResolution victory(int resultingHp) {
        return new CombatResolution(true, resultingHp, Set.of(), 0);
    }

    public static CombatResolution victory(int resultingHp, Set<String> abilitiesThatDefeatedEnemy) {
        return new CombatResolution(true, resultingHp, abilitiesThatDefeatedEnemy, 0);
    }

    public static CombatResolution victory(
        int resultingHp,
        Set<String> abilitiesThatDefeatedEnemy,
        int permanentMaxHpDelta
    ) {
        return new CombatResolution(true, resultingHp, abilitiesThatDefeatedEnemy, permanentMaxHpDelta);
    }

    public static CombatResolution defeat() {
        return new CombatResolution(false, 0, Set.of(), 0);
    }
}
