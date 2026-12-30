package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.NonAbilityReward;
import karmic.engine.EngineContracts.NonAbilityRewardEffect;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.UpgradeTree;
import org.junit.jupiter.api.Nested;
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

    @Nested
    final class FinalWeight {

        private final RewardSelector selector = new RewardSelector();
        private final Reward reward = new Reward(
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

        @Test
        void addsRootScaledModifiersToBaseWeightWithFloatingPointPrecision() {
            Map<Element, Integer> roots = Map.of(
                Element.METAL, 10,
                Element.WOOD, 2,
                Element.WATER, 0,
                Element.FIRE, 3,
                Element.EARTH, 0
            );
            // 1.5 + 2.5 - 1.0 + 0.3 = 3.3
            assertEquals(3.3, selector.computeFinalWeight(reward, roots), 1e-9);
        }

        @Test
        void clampsNegativeFinalWeightAtZero() {
            Map<Element, Integer> highWood = Map.of(
                Element.METAL, 0,
                Element.WOOD, 100,
                Element.WATER, 0,
                Element.FIRE, 0,
                Element.EARTH, 0
            );
            assertEquals(0.0, selector.computeFinalWeight(reward, highWood), 1e-9);
        }
    }

    @Nested
    final class Selection {

        private final RewardSelector selector = new RewardSelector();

        private RewardSelector.RewardOffering offerFromLargePoolOwningOneCard() {
            RewardPoolCatalog catalog = RewardPoolCatalog.builder()
                .putPool(2, RewardQuality.MEDIUM, List.of(
                    new Reward("owned_card", 100.0, ZERO_MODS),
                    new Reward("card_a", 10.0, ZERO_MODS),
                    new Reward("card_b", 10.0, ZERO_MODS),
                    new Reward("card_c", 10.0, ZERO_MODS),
                    new Reward("card_d", 10.0, ZERO_MODS)
                ))
                .build();
            return selector.selectRewards(
                2,
                RewardQuality.MEDIUM,
                Map.of(),
                Set.of("owned_card"),
                catalog,
                new GameRandom(123L)
            );
        }

        @Test
        void offersThreeChoicesFromRequestedRealmPoolWhenEnoughAreEligible() {
            RewardSelector.RewardOffering offering = offerFromLargePoolOwningOneCard();

            assertFalse(offering.usedBackupPool());
            assertEquals(2, offering.realm());
            assertEquals(3, offering.choices().size());
        }

        @Test
        void excludesAlreadyOwnedRewards() {
            for (Reward choice : offerFromLargePoolOwningOneCard().choices()) {
                assertNotEquals("owned_card", choice.id(), "Already-owned cards must be excluded");
            }
        }

        @Test
        void neverOffersDuplicateRewards() {
            Set<String> offeredIds = new HashSet<>();
            for (Reward choice : offerFromLargePoolOwningOneCard().choices()) {
                assertTrue(offeredIds.add(choice.id()), "Duplicate rewards must not appear in the same offering");
            }
        }

        @Test
        void offersFewerThanThreeWhenPoolHasFewerValidEligibleRewards() {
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

        private RewardSelector.RewardOffering offerWithAllPrimaryWeightsZeroed() {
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
            return selector.selectRewards(
                1,
                RewardQuality.MEDIUM,
                Map.of(Element.FIRE, 50),
                Set.of("owned_backup"),
                catalog,
                new GameRandom(55L)
            );
        }

        @Test
        void fallsBackToBackupPoolWhenAllEligibleWeightsAreZero() {
            RewardSelector.RewardOffering offering = offerWithAllPrimaryWeightsZeroed();

            assertTrue(offering.usedBackupPool(), "Backup pool must be used when all eligible primary weights are <= 0");
            assertEquals(3, offering.choices().size());
        }

        @Test
        void backupOfferingExcludesOwnedRewardsAndDuplicates() {
            Set<String> ids = new HashSet<>();
            for (Reward choice : offerWithAllPrimaryWeightsZeroed().choices()) {
                assertTrue(choice.id().startsWith("backup_"));
                assertTrue(ids.add(choice.id()));
            }
        }
    }

    @Nested
    final class Loadout {

        private final Ability a1 = active("a1");
        private final Ability a2 = active("a2");
        private final Ability a3 = active("a3");
        private final Ability p1 = passive("p1");
        private final Ability p2 = passive("p2");

        private AbilityLoadout realm1LoadoutWith(Ability... actives) {
            return new AbilityLoadout(RealmProgression.realmForLevel(1), List.of(actives), List.of());
        }

        @Test
        void realm1HasTwoActiveAndNoPassiveSlots() {
            AbilityLoadout loadout = realm1LoadoutWith(a1);

            assertEquals(2, loadout.activeCapacity());
            assertEquals(0, loadout.passiveCapacity());
        }

        @Test
        void rejectsPassiveWhenRealmHasNoPassiveSlots() {
            AbilityLoadout loadout = realm1LoadoutWith(a1);

            assertThrows(IllegalStateException.class, () -> loadout.acceptAbility(p1, null));
        }

        @Test
        void overwritesExistingActiveEvenWhenEmptyActiveSlotExists() {
            AbilityLoadout loadout = realm1LoadoutWith(a1);

            assertEquals(a1, loadout.acceptAbility(a2, 0));
            assertEquals(List.of(a2), loadout.activeAbilities());
        }

        @Test
        void acceptWithoutOverwriteFillsNextEmptySlot() {
            AbilityLoadout loadout = realm1LoadoutWith(a2);

            assertNull(loadout.acceptAbility(a1, null));
            assertEquals(List.of(a2, a1), loadout.activeAbilities());
        }

        @Test
        void fullActiveSlotsRejectAcceptWithoutOverwriteIndex() {
            AbilityLoadout loadout = realm1LoadoutWith(a1, a2);

            assertThrows(IllegalStateException.class, () -> loadout.acceptAbility(a3, null));
        }

        @Test
        void rejectsDuplicateAbilityEvenWithOverwriteIndex() {
            AbilityLoadout loadout = realm1LoadoutWith(a2, a1);

            assertThrows(IllegalStateException.class, () -> loadout.acceptAbility(a2, 0));
        }

        @Test
        void reordersAbilitiesFreely() {
            AbilityLoadout loadout = realm1LoadoutWith(a2, a1);

            loadout.reorder(AbilityType.ACTIVE, 1, 0);

            assertEquals(List.of(a1, a2), loadout.activeAbilities());
        }

        @Test
        void upgradingToRealm2UnlocksFourActiveAndOnePassiveSlot() {
            AbilityLoadout loadout = realm1LoadoutWith(a1, a2);

            loadout.upgradeRealm(RealmProgression.realmForLevel(2));

            assertEquals(4, loadout.activeCapacity());
            assertEquals(1, loadout.passiveCapacity());
        }

        @Test
        void acceptsPassiveOnceRealmHasPassiveSlot() {
            AbilityLoadout loadout = realm1LoadoutWith(a1, a2);
            loadout.upgradeRealm(RealmProgression.realmForLevel(2));

            assertNull(loadout.acceptAbility(p1, null));
            assertEquals(List.of(p1), loadout.passiveAbilities());
        }

        @Test
        void overwritingPassiveReplacesOnlyMatchingType() {
            AbilityLoadout loadout = realm1LoadoutWith(a1, a2);
            loadout.upgradeRealm(RealmProgression.realmForLevel(2));
            loadout.acceptAbility(p1, null);

            assertEquals(p1, loadout.acceptAbility(p2, 0));
            assertEquals(List.of(p2), loadout.passiveAbilities());
            assertEquals(List.of(a1, a2), loadout.activeAbilities());
        }
    }

    @Nested
    final class CatalogClaimHandler {

        private final CatalogRewardClaimHandler handler = new CatalogRewardClaimHandler(List.of(
            new NonAbilityReward(
                "cultivation_small", "Cultivation", "",
                List.of(NonAbilityRewardEffect.addCultivation(4))
            ),
            new NonAbilityReward(
                "max_hp_small", "Max HP", "",
                List.of(NonAbilityRewardEffect.increaseMaxHp(15))
            ),
            new NonAbilityReward(
                "heal_combo", "Heal", "",
                List.of(NonAbilityRewardEffect.healHp(10), NonAbilityRewardEffect.healHpPercent(0.25))
            )
        ));

        private void claim(RunSession session, String rewardId) {
            handler.onClaimNonAbilityReward(session, new Reward(rewardId, 10.0, ZERO_MODS));
        }

        @Test
        void addsCultivation() {
            RunSession session = sessionWithHp(20, 50);

            claim(session, "cultivation_small");

            assertEquals(4, session.cultivationPoints());
        }

        @Test
        void increasesRunMaxHpAndCurrentHpByTheSameAmount() {
            RunSession session = sessionWithHp(20, 50);

            claim(session, "max_hp_small");

            assertEquals(65, session.maxHp());
            assertEquals(35, session.currentHp());
        }

        @Test
        void healsFlatAmountPlusFlooredPercentOfMaxHp() {
            RunSession session = sessionWithHp(35, 65);

            claim(session, "heal_combo");

            // +10 flat + floor(65 * 0.25) = +26 -> 61 / 65
            assertEquals(61, session.currentHp());
        }

        @Test
        void healingClampsAtMaxHp() {
            RunSession session = sessionWithHp(61, 65);

            claim(session, "heal_combo");

            assertEquals(65, session.currentHp());
        }

        private RunSession sessionWithHp(int currentHp, int maxHp) {
            InitializedRunState preRun = new InitializedRunState(
                42L,
                RealmProgression.realmForLevel(1),
                currentHp,
                maxHp,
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
            RunConfig runConfig = new RunConfig(
                1,
                FloorMapGenerator.MapConfig.standard(),
                Map.of(
                    NodeCategory.COMBAT, 25,
                    NodeCategory.BOUNTY, 25,
                    NodeCategory.ENCOUNTER, 25,
                    NodeCategory.RECOVERY, 25
                ),
                1, 1, 5, 0,
                List.of(9, 21, 36, 55)
            );
            return new RunSession(
                "run-1", preRun, new MetaProgressionState(new UpgradeTree(List.of())), new GameRandom(42L), runConfig,
                RewardPoolCatalog.builder().build(), Map.of(),
                NodeContentGenerator.deferredPlaceholder(), RecoveryHealModifier.identity(),
                handler, List.of()
            );
        }
    }

    private static Ability active(String id) {
        return Ability.withEffectIds(
            id, id, AbilityType.ACTIVE, List.of(QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), List.of("e1")
        );
    }

    private static Ability passive(String id) {
        return Ability.withEffectIds(id, id, AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of("e1"));
    }
}