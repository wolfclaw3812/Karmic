package karmic.meta;

import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.GameRandom;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreRunSetupAndInitTest {
    private static PreRunConfig defaultConfig() {
        return new PreRunConfig(0, 100, 10, 15, 100, 50.0);
    }

    private static List<Talent> sampleTalents(int count) {
        List<Talent> talents = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            talents.add(new Talent("talent_" + i, "Talent " + i, List.of("eff_" + i)));
        }
        return talents;
    }

    @Test
    void spiritRootRollsWeightLowerHalfAtDoubleFrequencyAndClampBounds() {
        GameRandom random = new GameRandom(2026L);
        int lowCount = 0;
        int highCount = 0;
        int samples = 60_000;
        for (int i = 0; i < samples; i++) {
            int value = SpiritRootRoller.rollSingle(random, 0, 100);
            assertTrue(value >= 0 && value <= 100);
            if (value <= 50) {
                lowCount++;
            } else {
                highCount++;
            }
        }
        // 51 low values * weight 2 = 102; 50 high values * weight 1 = 50 -> per-value ratio should be ~2.0.
        double avgLowPerValue = lowCount / 51.0;
        double avgHighPerValue = highCount / 50.0;
        double ratio = avgLowPerValue / avgHighPerValue;
        assertTrue(ratio > 1.9 && ratio < 2.1, "Expected ~2.0x frequency ratio, got " + ratio);

        assertEquals(0, SpiritRootRoller.clampSpiritRoot(-5, 1024));
        assertEquals(1024, SpiritRootRoller.clampSpiritRoot(5000, 1024));
        assertEquals(100, SpiritRootRoller.clampSpiritRoot(150, 100));
    }

    @Test
    void spiritRootRerollCostsLocksAndNonInflatingBaseCost() {
        assertEquals(10, SpiritRootRoller.rerollCost(10, 0));
        assertEquals(15, SpiritRootRoller.rerollCost(10, 1));
        assertEquals(20, SpiritRootRoller.rerollCost(10, 2));
        assertEquals(25, SpiritRootRoller.rerollCost(10, 3));
        assertEquals(30, SpiritRootRoller.rerollCost(10, 4));
        // Floor rounding on odd base cost: floor(5 * 1.5) = 7.
        assertEquals(7, SpiritRootRoller.rerollCost(5, 1));

        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        meta.earnKarma(35);
        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(77L),
            defaultConfig(),
            meta,
            sampleTalents(6)
        );

        Map<Element, Integer> initial = session.currentSpiritRoots();
        session.lockRoot(Element.METAL);
        session.lockRoot(Element.FIRE);
        assertEquals(20, session.currentRootRerollCost());
        assertTrue(session.canRerollRoots());

        Map<Element, Integer> afterFirst = session.rerollRoots();
        assertEquals(initial.get(Element.METAL), afterFirst.get(Element.METAL));
        assertEquals(initial.get(Element.FIRE), afterFirst.get(Element.FIRE));
        assertEquals(15, meta.karmaPoints());
        // Base cost does not inflate after rerolling.
        assertEquals(20, session.currentRootRerollCost());
        // Insufficient Karma blocks reroll.
        assertFalse(session.canRerollRoots());
        assertThrows(IllegalStateException.class, session::rerollRoots);

        // Locking all 5 roots disables reroll even with plenty of Karma.
        meta.earnKarma(100);
        session.setLockedRoots(Set.of(Element.values()));
        assertFalse(session.canRerollRoots());
        assertThrows(IllegalStateException.class, session::rerollRoots);
    }

    @Test
    void talentRerollsProduceDistinctOffersRespectLocksAndUseExponentialCost() {
        assertEquals(15, TalentRoller.rerollCost(15, 0));
        assertEquals(30, TalentRoller.rerollCost(15, 1));
        assertEquals(60, TalentRoller.rerollCost(15, 2));

        MetaProgressionState meta = new MetaProgressionState(UpgradeTree.empty());
        meta.earnKarma(100);
        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(99L),
            defaultConfig(),
            meta,
            sampleTalents(5)
        );

        List<Talent> initial = session.currentTalents();
        assertEquals(3, initial.size());
        assertEquals(3, new HashSet<>(initial.stream().map(Talent::id).toList()).size());

        session.lockTalentSlot(0);
        session.lockTalentSlot(2);
        assertEquals(60, session.currentTalentRerollCost());

        List<Talent> afterReroll = session.rerollTalents();
        assertEquals(initial.get(0), afterReroll.get(0));
        assertEquals(initial.get(2), afterReroll.get(2));
        assertEquals(3, new HashSet<>(afterReroll.stream().map(Talent::id).toList()).size());
        assertEquals(40, meta.karmaPoints());
        // Base cost does not inflate.
        assertEquals(60, session.currentTalentRerollCost());
        assertFalse(session.canRerollTalents());
        assertThrows(IllegalStateException.class, session::rerollTalents);

        // Locking all 3 slots disables reroll.
        meta.earnKarma(200);
        session.setLockedTalentSlots(Set.of(0, 1, 2));
        assertFalse(session.canRerollTalents());
        assertThrows(IllegalStateException.class, session::rerollTalents);
    }

    @Test
    void preRunSetupIsReproducibleFromSeedAndChoices() {
        MetaProgressionState metaA = new MetaProgressionState(UpgradeTree.empty());
        MetaProgressionState metaB = new MetaProgressionState(UpgradeTree.empty());
        metaA.earnKarma(200);
        metaB.earnKarma(200);

        List<Talent> pool = sampleTalents(8);
        PreRunSetupSession sessionA = new PreRunSetupSession(new GameRandom(12345L), defaultConfig(), metaA, pool);
        PreRunSetupSession sessionB = new PreRunSetupSession(new GameRandom(12345L), defaultConfig(), metaB, pool);

        assertEquals(sessionA.currentSpiritRoots(), sessionB.currentSpiritRoots());
        assertEquals(sessionA.currentTalents(), sessionB.currentTalents());

        sessionA.lockRoot(Element.WATER);
        sessionB.lockRoot(Element.WATER);
        assertEquals(sessionA.rerollRoots(), sessionB.rerollRoots());

        sessionA.lockTalentSlot(1);
        sessionB.lockTalentSlot(1);
        assertEquals(sessionA.rerollTalents(), sessionB.rerollTalents());
    }

    @Test
    void preRunInitializationExecutesBaseStatsThenTalentsThenPermanentUpgrades() {
        UpgradeTree tree = new UpgradeTree(List.of(
            new PermanentUpgradeNode("up_base", "Base Upgrade", 10, List.of(), List.of("up_double_bonus")),
            new PermanentUpgradeNode("up_second", "Second Upgrade", 10, List.of("up_base"), List.of("up_add_speed"))
        ));
        MetaProgressionState meta = new MetaProgressionState(tree);
        meta.earnKarma(100);
        meta.purchaseUpgrade("up_base");
        meta.purchaseUpgrade("up_second");

        // Talent adds +20 max HP (100 -> 120); upgrade then adds +50% of current max HP (120 -> 180).
        // If upgrades ran before talents, result would be (100 -> 150 -> 170), proving strict order.
        ExecutableRunStartEffect t1 = new ExecutableRunStartEffect() {
            @Override
            public String id() {
                return "t_hp";
            }

            @Override
            public void apply(RunInitializationContext context) {
                assertEquals(new Realm(1, 2, 0), context.realm());
                context.addMaxHp(20);
            }
        };
        ExecutableRunStartEffect t2 = new ExecutableRunStartEffect() {
            @Override
            public String id() {
                return "t_root";
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.addSpiritRoot(Element.METAL, 2000); // must clamp to maxSpiritRoot (100)
            }
        };
        ExecutableRunStartEffect t3 = new ExecutableRunStartEffect() {
            @Override
            public String id() {
                return "t_ability";
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.addActiveAbility("starter_strike");
            }
        };

        ExecutableUpgradeEffect u1 = new ExecutableUpgradeEffect() {
            @Override
            public String id() {
                return "up_double_bonus";
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.addMaxHp(context.maxHp() / 2);
            }
        };
        ExecutableUpgradeEffect u2 = new ExecutableUpgradeEffect() {
            @Override
            public String id() {
                return "up_add_speed";
            }

            @Override
            public void apply(RunInitializationContext context) {
                context.addSpeed(12.5);
            }
        };

        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(),
            List.of(),
            List.of(),
            List.of(t1, t2, t3),
            List.of(u1, u2)
        ));

        List<Talent> talents = List.of(
            new Talent("talent_1", "HP Talent", List.of("t_hp")),
            new Talent("talent_2", "Root Talent", List.of("t_root")),
            new Talent("talent_3", "Ability Talent", List.of("t_ability"))
        );

        PreRunSetupSession session = new PreRunSetupSession(
            new GameRandom(42L),
            defaultConfig(),
            meta,
            talents
        );
        InitializedRunState state = session.startRun(registries);

        assertTrue(meta.isInRun());
        assertEquals(new Realm(1, 2, 0), state.realm());
        assertEquals(180, state.maxHp());
        assertEquals(180, state.currentHp());
        assertEquals(62.5, state.speed());
        assertEquals(100, state.spiritRoots().get(Element.METAL));
        assertEquals(List.of("starter_strike"), state.activeAbilityIds());
        assertTrue(state.passiveAbilityIds().isEmpty());

        // Verify strict execution order: base -> 3 talents -> topological upgrades.
        List<String> order = state.initializationOrder();
        assertEquals("BASE_STATS_AND_REALM_1", order.get(0));
        assertTrue(order.get(1).startsWith("TALENT:"));
        assertTrue(order.get(2).startsWith("TALENT:"));
        assertTrue(order.get(3).startsWith("TALENT:"));
        assertEquals("UPGRADE:up_base:up_double_bonus", order.get(4));
        assertEquals("UPGRADE:up_second:up_add_speed", order.get(5));
    }
}
