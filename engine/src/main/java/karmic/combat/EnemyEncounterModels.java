package karmic.combat;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.SpiritCategory;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shared combat encounter, dialogue, enemy template, and player combat setup contracts.
 */
public final class EnemyEncounterModels {
    private EnemyEncounterModels() {}

    public enum CombatSide {
        PLAYER_SIDE,
        ENEMY_SIDE
    }

    /**
     * Dialogue line matching the shared preDialogue/postDialogue contract.
     * speakerId: 0 = player, 1..N = character/enemy template ID, null = narrator.
     * speakerName: optional display override.
     */
    public record DialogueLine(
        Integer speakerId,
        String speakerName,
        String text
    ) {
        public DialogueLine {
            Objects.requireNonNull(text, "text must not be null");
        }
    }

    /**
     * Spawn entry binding a combat position slot to an enemy template ID.
     * Runtime combat entityId is assigned separately at combat start.
     */
    public record EnemySpawn(int slot, int enemyId) {
        public EnemySpawn {
            if (slot < 1) {
                throw new IllegalArgumentException("slot must be >= 1, got: " + slot);
            }
            if (enemyId < 1) {
                throw new IllegalArgumentException("enemyId must be >= 1, got: " + enemyId);
            }
        }
    }

    /**
     * Per-floor enemy encounter identity, scoped to a floor pool file and its encounter ID.
     */
    public record EnemyEncounterKey(int floor, int id) {
        public EnemyEncounterKey {
            if (floor < 1) {
                throw new IllegalArgumentException("floor must be >= 1, got: " + floor);
            }
            if (id < 1) {
                throw new IllegalArgumentException("id must be >= 1, got: " + id);
            }
        }
    }

    /**
     * Weighted enemy encounter definition from a floor pool.
     * weight = 0 is explicitly permitted to disable normal weighted selection.
     */
    public record EnemyEncounterDefinition(
        int id,
        String name,
        int weight,
        List<EnemySpawn> spawns,
        List<DialogueLine> preDialogue,
        List<DialogueLine> postDialogue
    ) {
        public EnemyEncounterDefinition {
            Objects.requireNonNull(name, "name must not be null");
            if (weight < 0) {
                throw new IllegalArgumentException("weight must be non-negative: " + weight);
            }
            spawns = List.copyOf(spawns);
            preDialogue = preDialogue == null ? List.of() : List.copyOf(preDialogue);
            postDialogue = postDialogue == null ? List.of() : List.copyOf(postDialogue);
        }
    }

    /**
     * Injectable enemy definition used to instantiate spawned enemy participants.
     * {@code sprite} and {@code portrait} are optional logical asset keys for frontend rendering.
     */
    public record EnemyTemplate(
        int enemyId,
        String name,
        int maxHp,
        double speed,
        Map<Element, Integer> spiritRoots,
        int baseQiDrawCount,
        List<Ability> activeAbilities,
        List<Ability> passiveAbilities,
        EnemyAiModels.EnemyAiProfile ai,
        String sprite,
        String portrait,
        Integer realm
    ) {
        public EnemyTemplate {
            if (enemyId < 1) {
                throw new IllegalArgumentException("enemyId must be >= 1");
            }
            Objects.requireNonNull(name, "name must not be null");
            if (maxHp < 1) {
                throw new IllegalArgumentException("maxHp must be >= 1");
            }
            if (!Double.isFinite(speed) || speed < 0) {
                throw new IllegalArgumentException("speed must be finite and non-negative");
            }
            if (baseQiDrawCount < 0) {
                throw new IllegalArgumentException("baseQiDrawCount must be non-negative");
            }
            if (sprite != null && sprite.isBlank()) {
                throw new IllegalArgumentException("sprite must not be blank when provided");
            }
            if (portrait != null && portrait.isBlank()) {
                throw new IllegalArgumentException("portrait must not be blank when provided");
            }
            spiritRoots = spiritRoots == null ? Map.of() : Map.copyOf(spiritRoots);
            activeAbilities = activeAbilities == null ? List.of() : List.copyOf(activeAbilities);
            passiveAbilities = passiveAbilities == null ? List.of() : List.copyOf(passiveAbilities);
            ai = ai == null ? EnemyAiModels.EnemyAiProfile.EMPTY : ai;
        }

        public EnemyTemplate(
            int enemyId,
            String name,
            int maxHp,
            double speed,
            Map<Element, Integer> spiritRoots,
            int baseQiDrawCount,
            List<Ability> activeAbilities,
            List<Ability> passiveAbilities,
            EnemyAiModels.EnemyAiProfile ai,
            String sprite,
            String portrait
        ) {
            this(
                enemyId,
                name,
                maxHp,
                speed,
                spiritRoots,
                baseQiDrawCount,
                activeAbilities,
                passiveAbilities,
                ai,
                sprite,
                portrait,
                null
            );
        }

        public EnemyTemplate(
            int enemyId,
            String name,
            int maxHp,
            double speed,
            Map<Element, Integer> spiritRoots,
            int baseQiDrawCount,
            List<Ability> activeAbilities,
            List<Ability> passiveAbilities,
            EnemyAiModels.EnemyAiProfile ai
        ) {
            this(
                enemyId,
                name,
                maxHp,
                speed,
                spiritRoots,
                baseQiDrawCount,
                activeAbilities,
                passiveAbilities,
                ai,
                null,
                null,
                null
            );
        }

        public EnemyTemplate(
            int enemyId,
            String name,
            int maxHp,
            double speed,
            Map<Element, Integer> spiritRoots,
            int baseQiDrawCount,
            List<Ability> activeAbilities,
            List<Ability> passiveAbilities
        ) {
            this(
                enemyId,
                name,
                maxHp,
                speed,
                spiritRoots,
                baseQiDrawCount,
                activeAbilities,
                passiveAbilities,
                EnemyAiModels.EnemyAiProfile.EMPTY,
                null,
                null
            );
        }

        /**
         * Returns the explicit {@code portrait} asset key if set, otherwise falls back to {@code sprite}.
         */
        public String resolvedPortrait() {
            return portrait != null ? portrait : sprite;
        }
    }

    /**
     * Player combat initialization state passed into CombatSession.
     */
    public record PlayerCombatSetup(
        String name,
        int currentHp,
        int maxHp,
        double speed,
        Map<Element, Integer> spiritRoots,
        int baseQiDrawCount,
        List<Ability> activeAbilities,
        List<Ability> passiveAbilities,
        Map<SpiritCategory, Integer> spiritStacks,
        Map<String, Double> abilityPotencyBonusPercent
    ) {
        public PlayerCombatSetup {
            Objects.requireNonNull(name, "name must not be null");
            if (maxHp < 1) {
                throw new IllegalArgumentException("maxHp must be >= 1");
            }
            if (currentHp < 1 || currentHp > maxHp) {
                throw new IllegalArgumentException("currentHp must be in [1, maxHp]");
            }
            if (!Double.isFinite(speed) || speed < 0) {
                throw new IllegalArgumentException("speed must be finite and non-negative");
            }
            if (baseQiDrawCount < 0) {
                throw new IllegalArgumentException("baseQiDrawCount must be non-negative");
            }
            spiritRoots = spiritRoots == null ? Map.of() : Map.copyOf(spiritRoots);
            activeAbilities = activeAbilities == null ? List.of() : List.copyOf(activeAbilities);
            passiveAbilities = passiveAbilities == null ? List.of() : List.copyOf(passiveAbilities);
            spiritStacks = spiritStacks == null ? Map.of() : Map.copyOf(spiritStacks);
            abilityPotencyBonusPercent = abilityPotencyBonusPercent == null
                ? Map.of()
                : Map.copyOf(abilityPotencyBonusPercent);
        }

        public PlayerCombatSetup(
            String name,
            int currentHp,
            int maxHp,
            double speed,
            Map<Element, Integer> spiritRoots,
            int baseQiDrawCount,
            List<Ability> activeAbilities,
            List<Ability> passiveAbilities
        ) {
            this(
                name,
                currentHp,
                maxHp,
                speed,
                spiritRoots,
                baseQiDrawCount,
                activeAbilities,
                passiveAbilities,
                Map.of(),
                Map.of()
            );
        }
    }
}
