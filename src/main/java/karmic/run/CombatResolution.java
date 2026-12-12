package karmic.run;

public record CombatResolution(boolean victory, int resultingHp) {
    public CombatResolution {
        if (resultingHp < 0) {
            throw new IllegalArgumentException("resultingHp must be non-negative");
        }
        if (victory && resultingHp == 0) {
            throw new IllegalArgumentException("victory requires positive resultingHp");
        }
    }

    public static CombatResolution victory(int resultingHp) {
        return new CombatResolution(true, resultingHp);
    }

    public static CombatResolution defeat() {
        return new CombatResolution(false, 0);
    }
}
