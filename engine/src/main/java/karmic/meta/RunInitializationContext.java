package karmic.meta;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.GameRandom;
import karmic.run.RealmProgression;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class RunInitializationContext {
    private final GameRandom random;
    private final int maxSpiritRoot;
    private Realm realm;
    private int maxHp;
    private int currentHp;
    private double speed;
    private final EnumMap<Element, Integer> spiritRoots;
    private int cultivationPoints;
    private final List<String> activeAbilityIds = new ArrayList<>();
    private final List<String> passiveAbilityIds = new ArrayList<>();
    private final List<String> startingRewardIds = new ArrayList<>();
    private final List<String> executionLog = new ArrayList<>();

    public RunInitializationContext(
        GameRandom random,
        int maxSpiritRoot,
        Realm initialRealm,
        int startingMaxHp,
        double startingSpeed,
        Map<Element, Integer> startingSpiritRoots
    ) {
        this.random = Objects.requireNonNull(random, "random must not be null");
        this.maxSpiritRoot = maxSpiritRoot;
        this.realm = Objects.requireNonNull(initialRealm, "initialRealm must not be null");
        if (startingMaxHp < 1) {
            throw new IllegalArgumentException("startingMaxHp must be at least 1");
        }
        if (!Double.isFinite(startingSpeed) || startingSpeed < 0) {
            throw new IllegalArgumentException("startingSpeed must be finite and non-negative");
        }
        this.maxHp = startingMaxHp;
        this.currentHp = startingMaxHp;
        this.speed = startingSpeed;
        this.spiritRoots = new EnumMap<>(Element.class);
        for (Element element : Element.values()) {
            Integer value = startingSpiritRoots == null ? null : startingSpiritRoots.get(element);
            int normalized = value == null ? 0 : SpiritRootRoller.clampSpiritRoot(value, maxSpiritRoot);
            this.spiritRoots.put(element, normalized);
        }
    }

    public GameRandom random() {
        return random;
    }

    public Realm realm() {
        return realm;
    }

    public int maxHp() {
        return maxHp;
    }

    public int currentHp() {
        return currentHp;
    }

    public double speed() {
        return speed;
    }

    public int spiritRoot(Element element) {
        return spiritRoots.get(Objects.requireNonNull(element, "element must not be null"));
    }

    public Map<Element, Integer> spiritRoots() {
        return Collections.unmodifiableMap(new EnumMap<>(spiritRoots));
    }

    public int cultivationPoints() {
        return cultivationPoints;
    }

    public List<String> activeAbilityIds() {
        return List.copyOf(activeAbilityIds);
    }

    public List<String> passiveAbilityIds() {
        return List.copyOf(passiveAbilityIds);
    }

    public List<String> startingRewardIds() {
        return List.copyOf(startingRewardIds);
    }

    public List<String> executionLog() {
        return List.copyOf(executionLog);
    }

    public void addMaxHp(int delta) {
        int updatedMax = Math.max(1, maxHp + delta);
        maxHp = updatedMax;
        if (delta > 0) {
            currentHp = Math.min(maxHp, currentHp + delta);
        } else {
            currentHp = Math.min(maxHp, currentHp);
        }
    }

    public void setCurrentHp(int hp) {
        currentHp = Math.max(0, Math.min(maxHp, hp));
    }

    public void addSpeed(double delta) {
        if (!Double.isFinite(delta)) {
            throw new IllegalArgumentException("speed delta must be finite");
        }
        speed = Math.max(0.0, speed + delta);
    }

    public void addSpiritRoot(Element element, int delta) {
        Objects.requireNonNull(element, "element must not be null");
        int updated = SpiritRootRoller.clampSpiritRoot(spiritRoots.get(element) + delta, maxSpiritRoot);
        spiritRoots.put(element, updated);
    }

    public void setSpiritRoot(Element element, int value) {
        Objects.requireNonNull(element, "element must not be null");
        spiritRoots.put(element, SpiritRootRoller.clampSpiritRoot(value, maxSpiritRoot));
    }

    public void addCultivationPoints(int delta) {
        if (delta < 0) {
            throw new IllegalArgumentException("cultivation delta must be non-negative");
        }
        cultivationPoints = Math.addExact(cultivationPoints, delta);
    }

    public void addActiveAbility(String abilityId) {
        if (abilityId == null || abilityId.isBlank()) {
            throw new IllegalArgumentException("abilityId must not be blank");
        }
        if (activeAbilityIds.size() >= realm.activeSlots()) {
            throw new IllegalStateException("No free active ability slots available");
        }
        activeAbilityIds.add(abilityId);
    }

    public void addPassiveSlots(int delta) {
        if (delta < 1) {
            throw new IllegalArgumentException("passive slot delta must be at least 1");
        }
        int updatedPassiveSlots = Math.min(RealmProgression.MAX_PASSIVE_SLOTS, realm.passiveSlots() + delta);
        realm = new Realm(realm.level(), realm.activeSlots(), updatedPassiveSlots);
    }

    public void addPassiveAbility(String abilityId) {
        if (abilityId == null || abilityId.isBlank()) {
            throw new IllegalArgumentException("abilityId must not be blank");
        }
        if (passiveAbilityIds.size() >= realm.passiveSlots()) {
            throw new IllegalStateException("No free passive ability slots available");
        }
        passiveAbilityIds.add(abilityId);
    }

    public void queueStartingReward(String rewardId) {
        if (rewardId == null || rewardId.isBlank()) {
            throw new IllegalArgumentException("rewardId must not be blank");
        }
        startingRewardIds.add(rewardId.trim());
    }

    void recordStep(String step) {
        executionLog.add(step);
    }
}
