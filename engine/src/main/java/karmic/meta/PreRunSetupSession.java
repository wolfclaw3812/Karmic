package karmic.meta;

import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.GameRandom;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Coordinates pre-run Spirit Root and Talent rolling, locking, Karma spending, and run start
 * using a single shared run-seeded GameRandom.
 */
public final class PreRunSetupSession {
    private final GameRandom random;
    private final PreRunConfig config;
    private final MetaProgressionState meta;
    private final List<Talent> talentPool;

    private Map<Element, Integer> currentSpiritRoots;
    private final Set<Element> lockedRoots = EnumSet.noneOf(Element.class);
    private List<Talent> currentTalents;
    private final Set<Integer> lockedTalentSlots = new LinkedHashSet<>();
    private boolean started;

    public PreRunSetupSession(
        GameRandom random,
        PreRunConfig config,
        MetaProgressionState meta,
        List<Talent> talentPool
    ) {
        this.random = Objects.requireNonNull(random, "random must not be null");
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.meta = Objects.requireNonNull(meta, "meta must not be null");
        this.talentPool = List.copyOf(Objects.requireNonNull(talentPool, "talentPool must not be null"));
        if (meta.isInRun()) {
            throw new IllegalStateException("Cannot begin pre-run setup while a run is already active");
        }
        this.currentSpiritRoots = SpiritRootRoller.rollAll(
            random, config.minSpiritRoot(), config.maxSpiritRoot()
        );
        this.currentTalents = TalentRoller.rollInitial(
            random, this.talentPool, config.talentRarityWeights()
        );
    }

    public GameRandom random() {
        return random;
    }

    public Map<Element, Integer> currentSpiritRoots() {
        return currentSpiritRoots;
    }

    public Set<Element> lockedRoots() {
        return Collections.unmodifiableSet(lockedRoots);
    }

    public List<Talent> currentTalents() {
        return currentTalents;
    }

    public Set<Integer> lockedTalentSlots() {
        return Collections.unmodifiableSet(lockedTalentSlots);
    }

    public boolean isStarted() {
        return started;
    }

    public void lockRoot(Element element) {
        ensureNotStarted();
        lockedRoots.add(Objects.requireNonNull(element, "element must not be null"));
    }

    public void unlockRoot(Element element) {
        ensureNotStarted();
        lockedRoots.remove(Objects.requireNonNull(element, "element must not be null"));
    }

    public void setLockedRoots(Set<Element> elements) {
        ensureNotStarted();
        Objects.requireNonNull(elements, "elements must not be null");
        lockedRoots.clear();
        lockedRoots.addAll(elements);
    }

    public boolean canRerollRoots() {
        if (started || lockedRoots.size() >= Element.values().length) {
            return false;
        }
        return meta.canAffordKarma(currentRootRerollCost());
    }

    public int currentRootRerollCost() {
        int effectiveBaseCost = PreRunUpgradeEffects.effectiveBaseRootRerollCost(
            config.baseRootRerollCost(), meta
        );
        return SpiritRootRoller.rerollCost(effectiveBaseCost, lockedRoots.size());
    }

    public Map<Element, Integer> rerollRoots() {
        ensureNotStarted();
        if (lockedRoots.size() >= Element.values().length) {
            throw new IllegalStateException("Cannot reroll Spirit Roots when all 5 roots are locked");
        }
        int cost = currentRootRerollCost();
        meta.spendKarma(cost);
        currentSpiritRoots = SpiritRootRoller.reroll(
            random,
            currentSpiritRoots,
            lockedRoots,
            config.minSpiritRoot(),
            config.maxSpiritRoot()
        );
        return currentSpiritRoots;
    }

    public void lockTalentSlot(int slotIndex) {
        ensureNotStarted();
        validateTalentSlotIndex(slotIndex);
        lockedTalentSlots.add(slotIndex);
    }

    public void unlockTalentSlot(int slotIndex) {
        ensureNotStarted();
        validateTalentSlotIndex(slotIndex);
        lockedTalentSlots.remove(slotIndex);
    }

    public void setLockedTalentSlots(Set<Integer> slotIndices) {
        ensureNotStarted();
        Objects.requireNonNull(slotIndices, "slotIndices must not be null");
        for (Integer index : slotIndices) {
            if (index == null) {
                throw new IllegalArgumentException("Talent slot index must not be null");
            }
            validateTalentSlotIndex(index);
        }
        lockedTalentSlots.clear();
        lockedTalentSlots.addAll(slotIndices);
    }

    public boolean canRerollTalents() {
        if (started || lockedTalentSlots.size() >= TalentRoller.OFFER_COUNT) {
            return false;
        }
        return meta.canAffordKarma(currentTalentRerollCost());
    }

    public int currentTalentRerollCost() {
        int effectiveBaseCost = PreRunUpgradeEffects.effectiveBaseTalentRerollCost(
            config.baseTalentRerollCost(), meta
        );
        return TalentRoller.rerollCost(effectiveBaseCost, lockedTalentSlots.size());
    }

    public List<Talent> rerollTalents() {
        ensureNotStarted();
        if (lockedTalentSlots.size() >= TalentRoller.OFFER_COUNT) {
            throw new IllegalStateException(
                "Cannot reroll Talents when all " + TalentRoller.OFFER_COUNT + " talents are locked"
            );
        }
        int cost = currentTalentRerollCost();
        meta.spendKarma(cost);
        currentTalents = TalentRoller.reroll(
            random, currentTalents, lockedTalentSlots, talentPool, config.talentRarityWeights()
        );
        return currentTalents;
    }

    public InitializedRunState startRun(EffectRegistries registries) {
        ensureNotStarted();
        InitializedRunState state = PreRunInitializer.initialize(
            config,
            random,
            meta,
            registries,
            currentSpiritRoots,
            currentTalents
        );
        started = true;
        meta.setInRun(true);
        return state;
    }

    private void ensureNotStarted() {
        if (started) {
            throw new IllegalStateException("Run has already started");
        }
    }

    private static void validateTalentSlotIndex(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= TalentRoller.OFFER_COUNT) {
            throw new IllegalArgumentException("Talent slot index must be in 0.." + (TalentRoller.OFFER_COUNT - 1));
        }
    }
}
