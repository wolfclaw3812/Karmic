package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Realm;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Manages fixed-capacity Active and Passive ability slots.
 * Players may accept new abilities into empty slots or overwrite an existing ability of the matching type
 * (even when empty slots exist), cannot voluntarily unequip/delete abilities, and may freely reorder
 * equipped abilities at any time.
 */
public final class AbilityLoadout {
    private Realm realm;
    private final List<Ability> activeSlots;
    private final List<Ability> passiveSlots;

    public AbilityLoadout(Realm realm, List<Ability> initialActive, List<Ability> initialPassive) {
        this.realm = Objects.requireNonNull(realm, "realm must not be null");
        Objects.requireNonNull(initialActive, "initialActive must not be null");
        Objects.requireNonNull(initialPassive, "initialPassive must not be null");
        if (initialActive.size() > realm.activeSlots()) {
            throw new IllegalArgumentException(
                "Initial active abilities (" + initialActive.size() + ") exceed Realm " + realm.level()
                    + " capacity (" + realm.activeSlots() + ")"
            );
        }
        if (initialPassive.size() > realm.passiveSlots()) {
            throw new IllegalArgumentException(
                "Initial passive abilities (" + initialPassive.size() + ") exceed Realm " + realm.level()
                    + " capacity (" + realm.passiveSlots() + ")"
            );
        }
        this.activeSlots = new ArrayList<>();
        this.passiveSlots = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();
        for (Ability ability : initialActive) {
            Objects.requireNonNull(ability, "ability must not be null");
            if (ability.type() != AbilityType.ACTIVE) {
                throw new IllegalArgumentException("Expected ACTIVE ability, got " + ability.type());
            }
            if (!seenIds.add(ability.id())) {
                throw new IllegalArgumentException("Duplicate initial ability ID: " + ability.id());
            }
            this.activeSlots.add(ability);
        }
        for (Ability ability : initialPassive) {
            Objects.requireNonNull(ability, "ability must not be null");
            if (ability.type() != AbilityType.PASSIVE) {
                throw new IllegalArgumentException("Expected PASSIVE ability, got " + ability.type());
            }
            if (!seenIds.add(ability.id())) {
                throw new IllegalArgumentException("Duplicate initial ability ID: " + ability.id());
            }
            this.passiveSlots.add(ability);
        }
    }

    public static AbilityLoadout fromAbilityIds(
        Realm realm,
        List<String> activeIds,
        List<String> passiveIds,
        Map<String, Ability> abilityCatalog
    ) {
        Objects.requireNonNull(abilityCatalog, "abilityCatalog must not be null");
        List<Ability> active = new ArrayList<>();
        for (String id : activeIds) {
            Ability ability = abilityCatalog.get(id);
            if (ability == null) {
                throw new IllegalArgumentException("Unknown initial active ability ID: " + id);
            }
            active.add(ability);
        }
        List<Ability> passive = new ArrayList<>();
        for (String id : passiveIds) {
            Ability ability = abilityCatalog.get(id);
            if (ability == null) {
                throw new IllegalArgumentException("Unknown initial passive ability ID: " + id);
            }
            passive.add(ability);
        }
        return new AbilityLoadout(realm, active, passive);
    }

    public Realm realm() {
        return realm;
    }

    public int activeCapacity() {
        return realm.activeSlots();
    }

    public int passiveCapacity() {
        return realm.passiveSlots();
    }

    public List<Ability> activeAbilities() {
        return List.copyOf(activeSlots);
    }

    public List<Ability> passiveAbilities() {
        return List.copyOf(passiveSlots);
    }

    public List<Ability> allAbilities() {
        List<Ability> all = new ArrayList<>(activeSlots.size() + passiveSlots.size());
        all.addAll(activeSlots);
        all.addAll(passiveSlots);
        return List.copyOf(all);
    }

    public Set<String> ownedAbilityIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (Ability ability : activeSlots) {
            ids.add(ability.id());
        }
        for (Ability ability : passiveSlots) {
            ids.add(ability.id());
        }
        return Set.copyOf(ids);
    }

    public boolean owns(String abilityId) {
        return ownedAbilityIds().contains(abilityId);
    }

    public void upgradeRealm(Realm newRealm) {
        Objects.requireNonNull(newRealm, "newRealm must not be null");
        if (newRealm.activeSlots() < activeSlots.size() || newRealm.passiveSlots() < passiveSlots.size()) {
            throw new IllegalArgumentException("New Realm capacity cannot be smaller than currently equipped abilities");
        }
        this.realm = newRealm;
    }

    /**
     * Accepts a new ability into an empty slot of its matching type, or overwrites an existing ability
     * at overwriteSlotIndex (permitted even when empty slots exist).
     *
     * @return the overwritten ability if one was replaced, or null if placed into an empty slot
     */
    public Ability acceptAbility(Ability ability, Integer overwriteSlotIndex) {
        Objects.requireNonNull(ability, "ability must not be null");
        if (owns(ability.id())) {
            throw new IllegalStateException("Ability is already owned: " + ability.id());
        }
        List<Ability> targetSlots = slotsFor(ability.type());
        int capacity = capacityFor(ability.type());

        if (overwriteSlotIndex != null) {
            if (overwriteSlotIndex < 0 || overwriteSlotIndex >= targetSlots.size()) {
                throw new IllegalArgumentException(
                    "Invalid overwriteSlotIndex " + overwriteSlotIndex + " for " + ability.type()
                        + " slots (current size " + targetSlots.size() + ")"
                );
            }
            return targetSlots.set(overwriteSlotIndex, ability);
        }

        if (targetSlots.size() >= capacity) {
            throw new IllegalStateException(
                "No empty " + ability.type() + " slots available (capacity " + capacity
                    + "); specify an overwriteSlotIndex or decline the offer"
            );
        }
        targetSlots.add(ability);
        return null;
    }

    public void reorder(AbilityType type, int fromIndex, int toIndex) {
        Objects.requireNonNull(type, "type must not be null");
        List<Ability> targetSlots = slotsFor(type);
        if (fromIndex < 0 || fromIndex >= targetSlots.size() || toIndex < 0 || toIndex >= targetSlots.size()) {
            throw new IllegalArgumentException(
                "Reorder indices out of bounds: from=" + fromIndex + ", to=" + toIndex
                    + ", size=" + targetSlots.size()
            );
        }
        if (fromIndex == toIndex) {
            return;
        }
        Ability moved = targetSlots.remove(fromIndex);
        targetSlots.add(toIndex, moved);
    }

    private List<Ability> slotsFor(AbilityType type) {
        return type == AbilityType.ACTIVE ? activeSlots : passiveSlots;
    }

    private int capacityFor(AbilityType type) {
        return type == AbilityType.ACTIVE ? realm.activeSlots() : realm.passiveSlots();
    }
}
