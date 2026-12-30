package karmic.meta;

import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.GameRandom;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static karmic.meta.PreRunTestSupport.defaultConfig;
import static karmic.meta.PreRunTestSupport.sampleTalents;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreRunInitializationTest {

    // --- Reproducibility ---

    private static PreRunSetupSession seededSession() {
        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        meta.earnKarma(200);
        return new PreRunSetupSession(new GameRandom(12345L), defaultConfig(), meta, sampleTalents(8));
    }

    @Test
    void sameSeedProducesSameInitialRootsAndTalents() {
        PreRunSetupSession a = seededSession();
        PreRunSetupSession b = seededSession();
        assertEquals(a.currentSpiritRoots(), b.currentSpiritRoots());
        assertEquals(a.currentTalents(), b.currentTalents());
    }

    @Test
    void sameSeedAndChoicesProduceSameRerolls() {
        PreRunSetupSession a = seededSession();
        PreRunSetupSession b = seededSession();
        a.lockRoot(Element.WATER);
        b.lockRoot(Element.WATER);
        assertEquals(a.rerollRoots(), b.rerollRoots());
        a.lockTalentSlot(1);
        b.lockTalentSlot(1);
        assertEquals(a.rerollTalents(), b.rerollTalents());
    }

    // --- Initialization order: base stats -> talents -> topological upgrades ---

    private record Initialized(MetaProgressionState meta, InitializedRunState state, Realm realmSeenByTalent) {}

    /**
     * Talent t_hp adds +20 max HP; upgrade up_double_bonus then adds +50% of current max HP.
     * Talents-first yields 100 -> 120 -> 180; upgrades-first would yield 100 -> 150 -> 170.
     */
    private static Initialized initializeOrderedFixture() {
        UpgradeTree tree = new UpgradeTree(List.of(
            new PermanentUpgradeNode("up_base", "Base Upgrade", 10, List.of(), List.of("up_double_bonus")),
            new PermanentUpgradeNode("up_second", "Second Upgrade", 10, List.of("up_base"), List.of("up_add_speed"))
        ));
        MetaProgressionState meta = new MetaProgressionState(tree);
        meta.earnKarma(100);
        meta.purchaseUpgrade("up_base");
        meta.purchaseUpgrade("up_second");

        AtomicReference<Realm> realmSeenByTalent = new AtomicReference<>();
        ExecutableRunStartEffect hpTalent = new ExecutableRunStartEffect() {
            @Override public String id() { return "t_hp"; }
            @Override public void apply(RunInitializationContext context) {
                realmSeenByTalent.set(context.realm());
                context.addMaxHp(20);
            }
        };
        ExecutableRunStartEffect rootTalent = new ExecutableRunStartEffect() {
            @Override public String id() { return "t_root"; }
            @Override public void apply(RunInitializationContext context) {
                context.addSpiritRoot(Element.METAL, 2000);
            }
        };
        ExecutableRunStartEffect abilityTalent = new ExecutableRunStartEffect() {
            @Override public String id() { return "t_ability"; }
            @Override public void apply(RunInitializationContext context) {
                context.addActiveAbility("starter_strike");
            }
        };
        ExecutableUpgradeEffect doubleBonus = new ExecutableUpgradeEffect() {
            @Override public String id() { return "up_double_bonus"; }
            @Override public void apply(RunInitializationContext context) {
                context.addMaxHp(context.maxHp() / 2);
            }
        };
        ExecutableUpgradeEffect addSpeed = new ExecutableUpgradeEffect() {
            @Override public String id() { return "up_add_speed"; }
            @Override public void apply(RunInitializationContext context) {
                context.addSpeed(12.5);
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(), List.of(), List.of(),
            List.of(hpTalent, rootTalent, abilityTalent),
            List.of(doubleBonus, addSpeed)
        ));
        List<Talent> talents = List.of(
            new Talent("talent_1", "HP Talent", List.of("t_hp")),
            new Talent("talent_2", "Root Talent", List.of("t_root")),
            new Talent("talent_3", "Ability Talent", List.of("t_ability"))
        );
        PreRunSetupSession session = new PreRunSetupSession(new GameRandom(42L), defaultConfig(), meta, talents);
        InitializedRunState state = session.startRun(registries);
        return new Initialized(meta, state, realmSeenByTalent.get());
    }

    @Test
    void startRunMarksMetaAsInRunAndStartsAtRealmOne() {
        Initialized init = initializeOrderedFixture();
        assertTrue(init.meta().isInRun());
        assertEquals(new Realm(1, 2, 0), init.state().realm());
    }

    @Test
    void baseRealmIsEstablishedBeforeTalentsRun() {
        assertEquals(new Realm(1, 2, 0), initializeOrderedFixture().realmSeenByTalent());
    }

    @Test
    void talentEffectsApplyBeforePermanentUpgrades() {
        InitializedRunState state = initializeOrderedFixture().state();
        assertEquals(180, state.maxHp());
        assertEquals(180, state.currentHp());
    }

    @Test
    void upgradeEffectsAddToBaseStats() {
        assertEquals(62.5, initializeOrderedFixture().state().speed());
    }

    @Test
    void talentSpiritRootBonusClampsToConfiguredMaximum() {
        assertEquals(100, initializeOrderedFixture().state().spiritRoots().get(Element.METAL));
    }

    @Test
    void talentCanGrantStartingActiveAbility() {
        InitializedRunState state = initializeOrderedFixture().state();
        assertEquals(List.of("starter_strike"), state.activeAbilityIds());
        assertTrue(state.passiveAbilityIds().isEmpty());
    }

    @Test
    void initializationOrderIsBaseThenTalentsThenTopologicalUpgrades() {
        List<String> order = initializeOrderedFixture().state().initializationOrder();
        assertEquals("BASE_STATS_AND_REALM_1", order.get(0));
        assertTrue(order.get(1).startsWith("TALENT:"));
        assertTrue(order.get(2).startsWith("TALENT:"));
        assertTrue(order.get(3).startsWith("TALENT:"));
        assertEquals("UPGRADE:up_base:up_double_bonus", order.get(4));
        assertEquals("UPGRADE:up_second:up_add_speed", order.get(5));
    }
}
