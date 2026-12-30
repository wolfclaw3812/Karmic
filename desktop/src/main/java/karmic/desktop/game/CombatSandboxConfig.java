package karmic.desktop.game;

import karmic.combat.CombatSession;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.data.EngineDataBootstrap;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.GameRandom;
import karmic.run.RealmProgression;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Mutable developer configuration for launching a standalone test combat without a RunSession.
 */
public final class CombatSandboxConfig {
    public static final int DEFAULT_SPIRIT_ROOT = 10;

    public record EncounterChoice(int floor, boolean boss, EnemyEncounterDefinition encounter) {
        public EncounterChoice {
            if (floor < 1) {
                throw new IllegalArgumentException("floor must be >= 1");
            }
            Objects.requireNonNull(encounter, "encounter must not be null");
        }

        public String key() {
            return floor + ":" + (boss ? "boss" : "normal") + ":" + encounter.id();
        }
    }

    private int realmLevel;
    private int health;
    private double speed;
    private final EnumMap<Element, Integer> spiritRoots = new EnumMap<>(Element.class);
    private final List<Ability> activeAbilities = new ArrayList<>();
    private final List<Ability> passiveAbilities = new ArrayList<>();
    private EncounterChoice selectedEncounter;

    public CombatSandboxConfig(
        int realmLevel,
        int health,
        double speed,
        Map<Element, Integer> spiritRoots,
        List<Ability> activeAbilities,
        List<Ability> passiveAbilities,
        EncounterChoice selectedEncounter
    ) {
        setRealmLevel(realmLevel);
        setHealth(health);
        setSpeed(speed);
        for (Element element : Element.values()) {
            int value = spiritRoots == null ? DEFAULT_SPIRIT_ROOT : spiritRoots.getOrDefault(element, 0);
            this.spiritRoots.put(element, RealmProgression.clampSpiritRoot(value));
        }
        if (activeAbilities != null) {
            for (Ability ability : activeAbilities) {
                addActive(ability);
            }
        }
        if (passiveAbilities != null) {
            for (Ability ability : passiveAbilities) {
                addPassive(ability);
            }
        }
        this.selectedEncounter = selectedEncounter;
    }

    public static CombatSandboxConfig defaults(EngineDataBootstrap bootstrap) {
        Objects.requireNonNull(bootstrap, "bootstrap must not be null");
        int defaultHp = Math.max(1, bootstrap.variables().findInt("player_starting_max_hp").orElse(50));
        double defaultSpeed = Math.max(
            0.0,
            bootstrap.variables().findDouble("player_starting_speed")
                .orElseGet(() -> bootstrap.variables().findInt("player_starting_speed").orElse(20))
        );
        EnumMap<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element element : Element.values()) {
            roots.put(element, DEFAULT_SPIRIT_ROOT);
        }
        List<EncounterChoice> encounters = allEncounters(bootstrap);
        EncounterChoice firstEncounter = encounters.isEmpty() ? null : encounters.get(0);
        return new CombatSandboxConfig(
            RealmProgression.MIN_REALM,
            defaultHp,
            defaultSpeed,
            roots,
            List.of(),
            List.of(),
            firstEncounter
        );
    }

    public static List<EncounterChoice> allEncounters(EngineDataBootstrap bootstrap) {
        Objects.requireNonNull(bootstrap, "bootstrap must not be null");
        int totalFloors = bootstrap.variables().requireInt("total_floors");
        Map<Integer, List<EnemyEncounterDefinition>> regular = bootstrap.validEnemyEncounterPools();
        Map<Integer, List<EnemyEncounterDefinition>> bosses = bootstrap.validBossEncounterPools();

        List<EncounterChoice> result = new ArrayList<>();
        for (int floor = 1; floor <= totalFloors; floor++) {
            List<EnemyEncounterDefinition> floorRegular = new ArrayList<>(regular.getOrDefault(floor, List.of()));
            floorRegular.sort(Comparator.comparingInt(EnemyEncounterDefinition::id));
            for (EnemyEncounterDefinition encounter : floorRegular) {
                result.add(new EncounterChoice(floor, false, encounter));
            }
            List<EnemyEncounterDefinition> floorBoss = new ArrayList<>(bosses.getOrDefault(floor, List.of()));
            floorBoss.sort(Comparator.comparingInt(EnemyEncounterDefinition::id));
            for (EnemyEncounterDefinition encounter : floorBoss) {
                result.add(new EncounterChoice(floor, true, encounter));
            }
        }
        return List.copyOf(result);
    }

    public int realmLevel() {
        return realmLevel;
    }

    public Realm realm() {
        return RealmProgression.realmForLevel(realmLevel);
    }

    /** Updates the realm and trims equipped abilities if the new realm has fewer slots. */
    public void setRealmLevel(int level) {
        Realm next = RealmProgression.realmForLevel(level);
        this.realmLevel = next.level();
        while (activeAbilities.size() > next.activeSlots()) {
            activeAbilities.remove(activeAbilities.size() - 1);
        }
        while (passiveAbilities.size() > next.passiveSlots()) {
            passiveAbilities.remove(passiveAbilities.size() - 1);
        }
    }

    public int health() {
        return health;
    }

    public void setHealth(int health) {
        if (health < 1) {
            throw new IllegalArgumentException("health must be >= 1");
        }
        this.health = health;
    }

    public double speed() {
        return speed;
    }

    public void setSpeed(double speed) {
        if (!Double.isFinite(speed) || speed < 0) {
            throw new IllegalArgumentException("speed must be finite and >= 0");
        }
        this.speed = speed;
    }

    public Map<Element, Integer> spiritRoots() {
        return Map.copyOf(spiritRoots);
    }

    public int spiritRoot(Element element) {
        Objects.requireNonNull(element, "element must not be null");
        return spiritRoots.getOrDefault(element, 0);
    }

    public void setSpiritRoot(Element element, int value) {
        Objects.requireNonNull(element, "element must not be null");
        spiritRoots.put(element, RealmProgression.clampSpiritRoot(value));
    }

    public void resetSpiritRoots() {
        for (Element element : Element.values()) {
            spiritRoots.put(element, DEFAULT_SPIRIT_ROOT);
        }
    }

    public List<Ability> activeAbilities() {
        return List.copyOf(activeAbilities);
    }

    public List<Ability> passiveAbilities() {
        return List.copyOf(passiveAbilities);
    }

    public boolean hasActive(String abilityId) {
        return activeAbilities.stream().anyMatch(a -> a.id().equals(abilityId));
    }

    public boolean hasPassive(String abilityId) {
        return passiveAbilities.stream().anyMatch(a -> a.id().equals(abilityId));
    }

    public boolean addActive(Ability ability) {
        Objects.requireNonNull(ability, "ability must not be null");
        if (ability.type() != AbilityType.ACTIVE) {
            throw new IllegalArgumentException("Expected ACTIVE ability, got " + ability.type());
        }
        if (hasActive(ability.id()) || activeAbilities.size() >= realm().activeSlots()) {
            return false;
        }
        activeAbilities.add(ability);
        return true;
    }

    public boolean removeActive(String abilityId) {
        return activeAbilities.removeIf(a -> a.id().equals(abilityId));
    }

    public void clearActives() {
        activeAbilities.clear();
    }

    public boolean addPassive(Ability ability) {
        Objects.requireNonNull(ability, "ability must not be null");
        if (ability.type() != AbilityType.PASSIVE) {
            throw new IllegalArgumentException("Expected PASSIVE ability, got " + ability.type());
        }
        if (hasPassive(ability.id()) || passiveAbilities.size() >= realm().passiveSlots()) {
            return false;
        }
        passiveAbilities.add(ability);
        return true;
    }

    public boolean removePassive(String abilityId) {
        return passiveAbilities.removeIf(a -> a.id().equals(abilityId));
    }

    public void clearPassives() {
        passiveAbilities.clear();
    }

    public EncounterChoice selectedEncounter() {
        return selectedEncounter;
    }

    public void setSelectedEncounter(EncounterChoice selectedEncounter) {
        this.selectedEncounter = selectedEncounter;
    }

    public CombatSandboxConfig copy() {
        return new CombatSandboxConfig(
            realmLevel,
            health,
            speed,
            spiritRoots,
            activeAbilities,
            passiveAbilities,
            selectedEncounter
        );
    }

    public CombatSession createCombatSession(EngineDataBootstrap bootstrap, long seed) {
        Objects.requireNonNull(bootstrap, "bootstrap must not be null");
        if (selectedEncounter == null) {
            throw new IllegalStateException("An enemy encounter must be selected before starting sandbox combat");
        }
        int baseQiDraw = bootstrap.combatConfig().baseQiDrawnForRealm(realmLevel);
        PlayerCombatSetup playerSetup = new PlayerCombatSetup(
            EngineDataBootstrap.DEFAULT_PLAYER_NAME,
            health,
            health,
            speed,
            spiritRoots,
            baseQiDraw,
            activeAbilities,
            passiveAbilities,
            Map.of(),
            Map.of()
        );
        return new CombatSession(
            bootstrap.combatConfig(),
            bootstrap.effectRegistries(),
            new GameRandom(seed),
            playerSetup,
            selectedEncounter.encounter(),
            bootstrap.enemyTemplatesById(),
            Map.of(),
            bootstrap.warningLog()
        );
    }
}
