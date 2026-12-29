package karmic.meta;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class MetaProgressionState {
    private final UpgradeTree upgradeTree;
    private int karmaPoints;
    private int destinyPoints;
    private final Set<String> ownedUpgradeIds;
    private boolean difficultyModifiersUnlocked;
    private final Set<String> activeDifficultyModifierIds;
    private boolean inRun;

    public MetaProgressionState(UpgradeTree upgradeTree) {
        this(upgradeTree, 0, 0, Set.of(), false, Set.of(), false);
    }

    public MetaProgressionState(
        UpgradeTree upgradeTree,
        int karmaPoints,
        int destinyPoints,
        Collection<String> ownedUpgradeIds,
        boolean difficultyModifiersUnlocked,
        Collection<String> activeDifficultyModifierIds,
        boolean inRun
    ) {
        this.upgradeTree = Objects.requireNonNull(upgradeTree, "upgradeTree must not be null");
        if (karmaPoints < 0) {
            throw new IllegalArgumentException("karmaPoints must be non-negative");
        }
        if (destinyPoints < 0) {
            throw new IllegalArgumentException("destinyPoints must be non-negative");
        }
        this.karmaPoints = karmaPoints;
        this.destinyPoints = destinyPoints;
        this.ownedUpgradeIds = new LinkedHashSet<>();
        if (ownedUpgradeIds != null) {
            for (String upgradeId : ownedUpgradeIds) {
                if (upgradeTree.find(upgradeId).isEmpty()) {
                    throw new IllegalArgumentException("Unknown owned upgrade ID: " + upgradeId);
                }
                this.ownedUpgradeIds.add(upgradeId);
            }
        }
        for (String ownedId : this.ownedUpgradeIds) {
            PermanentUpgradeNode node = upgradeTree.find(ownedId).orElseThrow();
            for (String prereq : node.prerequisiteIds()) {
                if (!this.ownedUpgradeIds.contains(prereq)) {
                    throw new IllegalArgumentException(
                        "Owned upgrade '" + ownedId + "' is missing owned prerequisite: " + prereq
                    );
                }
            }
        }
        // Difficulty modifiers unlock immediately if the tree is empty or all nodes are owned,
        // and stay permanently unlocked once unlocked.
        this.difficultyModifiersUnlocked = difficultyModifiersUnlocked
            || upgradeTree.isEmpty()
            || this.ownedUpgradeIds.containsAll(upgradeTree.allIds());
        this.activeDifficultyModifierIds = new LinkedHashSet<>();
        if (activeDifficultyModifierIds != null) {
            for (String modifierId : activeDifficultyModifierIds) {
                if (modifierId == null || modifierId.isBlank()) {
                    throw new IllegalArgumentException("Difficulty modifier ID must not be blank");
                }
                if (!this.difficultyModifiersUnlocked) {
                    throw new IllegalArgumentException(
                        "Cannot have active difficulty modifiers while difficulty modifiers are locked"
                    );
                }
                if (!upgradeTree.difficultyModifiers().isEmpty()
                    && upgradeTree.findDifficultyModifier(modifierId).isEmpty()) {
                    throw new IllegalArgumentException("Unknown difficulty modifier ID: " + modifierId);
                }
                this.activeDifficultyModifierIds.add(modifierId);
            }
        }
        this.inRun = inRun;
    }

    public UpgradeTree upgradeTree() {
        return upgradeTree;
    }

    public int karmaPoints() {
        return karmaPoints;
    }

    public int destinyPoints() {
        return destinyPoints;
    }

    public int spentDestinyPoints() {
        int total = 0;
        for (String id : ownedUpgradeIds) {
            PermanentUpgradeNode node = upgradeTree.find(id).orElseThrow();
            total = Math.addExact(total, node.cost());
        }
        return total;
    }

    public Set<String> ownedUpgradeIds() {
        return Collections.unmodifiableSet(ownedUpgradeIds);
    }

    public List<PermanentUpgradeNode> activeOwnedUpgradesInOrder() {
        return upgradeTree.nodesInTopologicalOrder().stream()
            .filter(node -> ownedUpgradeIds.contains(node.id()))
            .toList();
    }

    public boolean difficultyModifiersUnlocked() {
        return difficultyModifiersUnlocked;
    }

    public Set<String> activeDifficultyModifierIds() {
        return Collections.unmodifiableSet(activeDifficultyModifierIds);
    }

    public boolean isInRun() {
        return inRun;
    }

    public void setInRun(boolean inRun) {
        this.inRun = inRun;
    }

    /**
     * Earning 1 Karma Point simultaneously grants 1 Destiny Point.
     */
    public void earnKarma(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Earned Karma Points must be non-negative");
        }
        karmaPoints = Math.addExact(karmaPoints, amount);
        destinyPoints = Math.addExact(destinyPoints, amount);
    }

    /** Developer-mode helper: sets Karma Points directly without altering Destiny Points. */
    public void devSetKarmaPoints(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Karma Points must be non-negative");
        }
        karmaPoints = amount;
    }

    /** Developer-mode helper: adjusts Karma Points by {@code delta}, clamped to {@code [0, Integer.MAX_VALUE]}. */
    public void devAddKarmaPoints(int delta) {
        long updated = (long) karmaPoints + delta;
        karmaPoints = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, updated));
    }

    /** Developer-mode helper: sets Destiny Points directly without altering Karma Points. */
    public void devSetDestinyPoints(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Destiny Points must be non-negative");
        }
        destinyPoints = amount;
    }

    /** Developer-mode helper: adjusts Destiny Points by {@code delta}, clamped to {@code [0, Integer.MAX_VALUE]}. */
    public void devAddDestinyPoints(int delta) {
        long updated = (long) destinyPoints + delta;
        destinyPoints = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, updated));
    }

    public boolean canAffordKarma(int cost) {
        if (cost < 0) {
            throw new IllegalArgumentException("Karma cost must be non-negative");
        }
        return karmaPoints >= cost;
    }

    /**
     * Karma Points are spent permanently on pre-run rerolls without affecting Destiny Points.
     */
    public void spendKarma(int cost) {
        if (cost < 0) {
            throw new IllegalArgumentException("Karma cost must be non-negative");
        }
        if (karmaPoints < cost) {
            throw new IllegalStateException(
                "Insufficient Karma Points: required " + cost + ", available " + karmaPoints
            );
        }
        karmaPoints -= cost;
    }

    public boolean canPurchaseUpgrade(String upgradeId) {
        if (inRun || upgradeId == null) {
            return false;
        }
        PermanentUpgradeNode node = upgradeTree.find(upgradeId).orElse(null);
        if (node == null || ownedUpgradeIds.contains(upgradeId)) {
            return false;
        }
        for (String prereq : node.prerequisiteIds()) {
            if (!ownedUpgradeIds.contains(prereq)) {
                return false;
            }
        }
        return destinyPoints >= node.cost();
    }

    public void purchaseUpgrade(String upgradeId) {
        if (inRun) {
            throw new IllegalStateException("Cannot purchase permanent upgrades during an active run");
        }
        PermanentUpgradeNode node = upgradeTree.find(upgradeId)
            .orElseThrow(() -> new IllegalArgumentException("Unknown upgrade ID: " + upgradeId));
        if (ownedUpgradeIds.contains(upgradeId)) {
            throw new IllegalStateException("Upgrade already purchased: " + upgradeId);
        }
        for (String prereq : node.prerequisiteIds()) {
            if (!ownedUpgradeIds.contains(prereq)) {
                throw new IllegalStateException(
                    "Missing prerequisite '" + prereq + "' for upgrade '" + upgradeId + "'"
                );
            }
        }
        if (destinyPoints < node.cost()) {
            throw new IllegalStateException(
                "Insufficient Destiny Points for upgrade '" + upgradeId
                    + "': required " + node.cost() + ", available " + destinyPoints
            );
        }
        destinyPoints -= node.cost();
        ownedUpgradeIds.add(upgradeId);
        if (ownedUpgradeIds.size() == upgradeTree.size()) {
            difficultyModifiersUnlocked = true;
        }
    }

    /**
     * Performs a free, penalty-free full refund outside a run, restoring 100% of spent Destiny Points.
     * Difficulty Modifiers remain unlocked even if the upgrade tree is refunded.
     */
    public int refundAllUpgrades() {
        if (inRun) {
            throw new IllegalStateException("Cannot refund permanent upgrades during an active run");
        }
        int refunded = spentDestinyPoints();
        destinyPoints = Math.addExact(destinyPoints, refunded);
        ownedUpgradeIds.clear();
        return refunded;
    }

    public void activateDifficultyModifier(String modifierId) {
        setDifficultyModifierActive(modifierId, true);
    }

    public void deactivateDifficultyModifier(String modifierId) {
        setDifficultyModifierActive(modifierId, false);
    }

    public void setDifficultyModifierActive(String modifierId, boolean active) {
        if (modifierId == null || modifierId.isBlank()) {
            throw new IllegalArgumentException("Difficulty modifier ID must not be blank");
        }
        if (inRun) {
            throw new IllegalStateException("Cannot modify difficulty modifiers during an active run");
        }
        if (active) {
            if (!difficultyModifiersUnlocked) {
                throw new IllegalStateException(
                    "Difficulty modifiers are locked until all upgrade tree nodes have been unlocked"
                );
            }
            if (!upgradeTree.difficultyModifiers().isEmpty()
                && upgradeTree.findDifficultyModifier(modifierId).isEmpty()) {
                throw new IllegalArgumentException("Unknown difficulty modifier ID: " + modifierId);
            }
            activeDifficultyModifierIds.add(modifierId);
        } else {
            activeDifficultyModifierIds.remove(modifierId);
        }
    }
}
