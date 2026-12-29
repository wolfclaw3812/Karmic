package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class RewardSelectionAndLoadoutTest {

    private static final Map<Element, Double> ZERO_MODS = Map.of(
        Element.METAL, 0.0,
        Element.WOOD, 0.0,
        Element.WATER, 0.0,
        Element.FIRE, 0.0,
        Element.EARTH, 0.0
    );

    @Test
    void computesFinalWeightWithFloatingPointPrecisionAndClampsAtZero() {
        RewardSelector selector = new RewardSelector();
        Reward reward = new Reward(
            "r1",
            1.5,
            Map.of(
                Element.METAL, 0.25,
                Element.WOOD, -0.5,
                Element.WATER, 0.0,
                Element.FIRE, 0.1,
                Element.EARTH, 0.0
            )
        );
        Map<Element, Integer> roots = Map.of(
            Element.METAL, 10,
            Element.WOOD, 2,
            Element.WATER, 0,
            Element.FIRE, 3,
            Element.EARTH, 0
        );
        // 1.5 + 2.5 - 1.0 + 0.3 = 3.3
        assertEquals(3.3, selector.computeFinalWeight(reward, roots), 1e-9);

        Map<Element, Integer> highWood = Map.of(
            Element.METAL, 0,
            Element.WOOD, 100,
            Element.WATER, 0,
            Element.FIRE, 0,
            Element.EARTH, 0
        );
        assertEquals(0.0, selector.computeFinalWeight(reward, highWood), 1e-9);
    }

    @Test
    void selectsUpToThreeUniqueUnownedRewardsWithoutReplacement() {
        RewardSelector selector = new RewardSelector();
        List<Reward> pool = List.of(
            new Reward("owned_card", 100.0, ZERO_MODS),
            new Reward("card_a", 10.0, ZERO_MODS),
            new Reward("card_b", 10.0, ZERO_MODS),
            new Reward("card_c", 10.0, ZERO_MODS),
            new Reward("card_d", 10.0, ZERO_MODS)
        );
        RewardPoolCatalog catalog = RewardPoolCatalog.builder()
            .putPool(2, RewardQuality.MEDIUM, pool)
            .build();

        RewardSelector.RewardOffering offering = selector.selectRewards(
            2,
            RewardQuality.MEDIUM,
            Map.of(),
            Set.of("owned_card"),
            catalog,
            new GameRandom(123L)
        );

        assertFalse(offering.usedBackupPool());
        assertEquals(2, offering.realm());
        assertEquals(3, offering.choices().size());
        Set<String> offeredIds = new HashSet<>();
        for (Reward choice : offering.choices()) {
            assertNotEquals("owned_card", choice.id(), "Already-owned cards must be excluded");
            assertTrue(offeredIds.add(choice.id()), "Duplicate rewards must not appear in the same offering");
        }
    }

    @Test
    void offersFewerThanThreeWhenPoolHasFewerValidEligibleRewards() {
        RewardSelector selector = new RewardSelector();
        RewardPoolCatalog catalog = RewardPoolCatalog.builder()
            .putPool(1, RewardQuality.LOW, List.of(
                new Reward("only_one", 5.0, ZERO_MODS),
                new Reward("only_two", 5.0, ZERO_MODS)
            ))
            .build();

        RewardSelector.RewardOffering offering = selector.selectRewards(
            1, RewardQuality.LOW, Map.of(), Set.of(), catalog, new GameRandom(9L)
        );

        assertFalse(offering.usedBackupPool());
        assertEquals(2, offering.choices().size());
    }

    @Test
    void fallsBackToBackupPoolWhenAllEligibleWeightsAreZero() {
        RewardSelector selector = new RewardSelector();
        Map<Element, Double> negativeFire = Map.of(
            Element.METAL, 0.0,
            Element.WOOD, 0.0,
            Element.WATER, 0.0,
            Element.FIRE, -1.0,
            Element.EARTH, 0.0
        );
        RewardPoolCatalog catalog = RewardPoolCatalog.builder()
            .putPool(1, RewardQuality.MEDIUM, List.of(
                new Reward("zero_1", 5.0, negativeFire),
                new Reward("zero_2", 10.0, negativeFire),
                new Reward("zero_3", 20.0, negativeFire)
            ))
            .backupPool(List.of(
                new Reward("owned_backup", 10.0, ZERO_MODS),
                new Reward("backup_1", 10.0, ZERO_MODS),
                new Reward("backup_2", 10.0, ZERO_MODS),
                new Reward("backup_3", 10.0, ZERO_MODS),
                new Reward("backup_4", 10.0, ZERO_MODS)
            ))
            .build();

        Map<Element, Integer> highFireRoot = Map.of(Element.FIRE, 50);
        RewardSelector.RewardOffering offering = selector.selectRewards(
            1,
            RewardQuality.MEDIUM,
            highFireRoot,
            Set.of("owned_backup"),
            catalog,
            new GameRandom(55L)
        );

        assertTrue(offering.usedBackupPool(), "Backup pool must be used when all eligible primary weights are <= 0");
        assertEquals(3, offering.choices().size());
        Set<String> ids = new HashSet<>();
        for (Reward choice : offering.choices()) {
            assertTrue(choice.id().startsWith("backup_"));
            assertTrue(ids.add(choice.id()));
        }
    }

    @Test
    void abilityLoadoutEnforcesCapacitiesMatchingTypeOverwriteAndFreeReordering() {
        Ability a1 = active("a1");
        Ability a2 = active("a2");
        Ability a3 = active("a3");
        Ability p1 = passive("p1");
        Ability p2 = passive("p2");

        AbilityLoadout loadout = new AbilityLoadout(RealmProgression.realmForLevel(1), List.of(a1), List.of());
        assertEquals(2, loadout.activeCapacity());
        assertEquals(0, loadout.passiveCapacity());

        // Cannot accept Passive in Realm 1 (0 passive slots).
        assertThrows(IllegalStateException.class, () -> loadout.acceptAbility(p1, null));

        // Can overwrite an existing Active ability even when an empty Active slot exists.
        Ability overwritten = loadout.acceptAbility(a2, 0);
        assertEquals(a1, overwritten);
        assertEquals(List.of(a2), loadout.activeAbilities());

        // Fill remaining Active slot.
        assertNull(loadout.acceptAbility(a1, null));
        assertEquals(List.of(a2, a1), loadout.activeAbilities());

        // Full Active slots reject accept without overwrite index.
        assertThrows(IllegalStateException.class, () -> loadout.acceptAbility(a3, null));

        // Duplicate ability is rejected even with overwrite index.
        assertThrows(IllegalStateException.class, () -> loadout.acceptAbility(a2, 0));

        // Free reordering works at any time.
        loadout.reorder(AbilityType.ACTIVE, 1, 0);
        assertEquals(List.of(a1, a2), loadout.activeAbilities());

        // Upgrading to Realm 2 unlocks 4 Active / 1 Passive slots.
        loadout.upgradeRealm(RealmProgression.realmForLevel(2));
        assertEquals(4, loadout.activeCapacity());
        assertEquals(1, loadout.passiveCapacity());

        assertNull(loadout.acceptAbility(p1, null));
        assertEquals(List.of(p1), loadout.passiveAbilities());

        // Overwriting Passive replaces matching type only.
        assertEquals(p1, loadout.acceptAbility(p2, 0));
        assertEquals(List.of(p2), loadout.passiveAbilities());
        assertEquals(List.of(a1, a2), loadout.activeAbilities());
    }

    @Test
    void catalogRewardClaimHandlerAppliesCultivationRunMaxHpAndHealing() {
        var cultivationReward = new karmic.engine.EngineContracts.NonAbilityReward(
            "cultivation_small", "Cultivation", "",
            List.of(karmic.engine.EngineContracts.NonAbilityRewardEffect.addCultivation(4))
        );
        var maxHpReward = new karmic.engine.EngineContracts.NonAbilityReward(
            "max_hp_small", "Max HP", "",
            List.of(karmic.engine.EngineContracts.NonAbilityRewardEffect.increaseMaxHp(15))
        );
        var healReward = new karmic.engine.EngineContracts.NonAbilityReward(
            "heal_combo", "Heal", "",
            List.of(
                karmic.engine.EngineContracts.NonAbilityRewardEffect.healHp(10),
                karmic.engine.EngineContracts.NonAbilityRewardEffect.healHpPercent(0.25)
            )
        );
        CatalogRewardClaimHandler handler = new CatalogRewardClaimHandler(
            List.of(cultivationReward, maxHpReward, healReward)
        );

        var meta = new karmic.meta.MetaProgressionState(new karmic.meta.UpgradeTree(List.of()));
        var preRun = new karmic.meta.InitializedRunState(
            42L,
            RealmProgression.realmForLevel(1),
            20,
            50,
            20.0,
            Map.of(Element.METAL, 0, Element.WOOD, 0, Element.WATER, 0, Element.FIRE, 0, Element.EARTH, 0),
            0,
            List.of(),
            List.of(),
            Set.of(),
            List.of(),
            List.of(),
            List.of()
        );
        var runConfig = new RunConfig(
            1,
            karmic.map.FloorMapGenerator.MapConfig.standard(),
            Map.of(
                karmic.engine.EngineContracts.NodeCategory.COMBAT, 25,
                karmic.engine.EngineContracts.NodeCategory.BOUNTY, 25,
                karmic.engine.EngineContracts.NodeCategory.ENCOUNTER, 25,
                karmic.engine.EngineContracts.NodeCategory.RECOVERY, 25
            ),
            1, 1, 5, 0,
            List.of(9, 21, 36, 55)
        );
        RunSession session = new RunSession(
            "run-1", preRun, meta, new GameRandom(42L), runConfig,
            RewardPoolCatalog.builder().build(), Map.of(),
            NodeContentGenerator.deferredPlaceholder(), RecoveryHealModifier.identity(),
            handler, List.of()
        );

        handler.onClaimNonAbilityReward(session, new Reward("cultivation_small", 10.0, ZERO_MODS));
        assertEquals(4, session.cultivationPoints());

        handler.onClaimNonAbilityReward(session, new Reward("max_hp_small", 10.0, ZERO_MODS));
        assertEquals(65, session.maxHp());
        assertEquals(35, session.currentHp());

        // +10 flat + floor(65 * 0.25) = +26 -> 61 / 65
        handler.onClaimNonAbilityReward(session, new Reward("heal_combo", 10.0, ZERO_MODS));
        assertEquals(61, session.currentHp());

        // Subsequent heal clamps at maxHp.
        handler.onClaimNonAbilityReward(session, new Reward("heal_combo", 10.0, ZERO_MODS));
        assertEquals(65, session.currentHp());
    }

    private static Ability active(String id) {
        return Ability.withEffectIds(id, id, AbilityType.ACTIVE, List.of(karmic.engine.EngineContracts.QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), List.of("e1"));
    }

    private static Ability passive(String id) {
        return Ability.withEffectIds(id, id, AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of("e1"));
    }
}
