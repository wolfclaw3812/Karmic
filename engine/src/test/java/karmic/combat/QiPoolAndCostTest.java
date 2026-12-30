package karmic.combat;

import karmic.combat.CombatEvents.QiGainedPayload;
import karmic.data.ContentLoadResult;
import karmic.data.ContentLoader;
import karmic.engine.EffectRegistry;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityEffectDefinition;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static karmic.combat.CombatTestSupport.activeWithEffectIds;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.hero;
import static karmic.combat.CombatTestSupport.lingering;
import static karmic.combat.CombatTestSupport.passiveWithEffectIds;
import static karmic.combat.CombatTestSupport.registries;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QiPoolAndCostTest {

    @Nested
    class OverflowAtCap {
        private final AtomicInteger triggerCount = new AtomicInteger();
        private final AtomicInteger observedAttempted = new AtomicInteger();
        private final AtomicInteger observedAdded = new AtomicInteger();

        /** FIRE is pre-filled to the 1024 cap, then a 10 FIRE gain is attempted; the watcher tries to re-gain Qi. */
        private CombatSession sessionAfterOverflowingGain() {
            var watcher = lingering("qi_watcher", CombatEvents.ON_QI_GAINED, (context, payload) -> {
                if (payload instanceof QiGainedPayload qi) {
                    triggerCount.incrementAndGet();
                    observedAttempted.set(qi.attemptedAmount());
                    observedAdded.set(qi.actualAdded());
                    context.gainQi(qi.participantEntityId(), qi.element(), 5);
                }
            });
            var registries = registries(
                List.of(BuiltInCombatEffects.gainQi("gain_fire_10", Element.FIRE, 10)), List.of(watcher), List.of()
            );
            CombatSession session = startedSession(registries, 1L,
                hero(100,
                    List.of(activeWithEffectIds("a_fire", TargetingRule.SELF, "gain_fire_10")),
                    List.of(passiveWithEffectIds("p_watch", "qi_watcher"))),
                encounter(1), Map.of(1, dummy(1, 100)));
            session.player().qiPool().gain(Element.FIRE, 1024);
            session.activatePlayerAbility("a_fire", null);
            return session;
        }

        @Test
        void gainAtCapLeavesThePoolAtTheCap() {
            assertEquals(1024, sessionAfterOverflowingGain().player().qiPool().amount(Element.FIRE));
        }

        @Test
        void overflowFiresQiGainedOnceWithAttemptedAmountAndNothingAdded() {
            sessionAfterOverflowingGain();

            assertEquals(1, triggerCount.get(), "Overflow must trigger ON_QI_GAINED once and not self-trigger");
            assertEquals(10, observedAttempted.get());
            assertEquals(0, observedAdded.get());
        }
    }

    @Nested
    class Draw {
        private final Map<Element, Integer> woodOnlyRoots = Map.of(
            Element.METAL, 0, Element.WOOD, 10, Element.WATER, 0, Element.FIRE, 0, Element.EARTH, 0
        );

        @Test
        void zeroWeightElementsAreExcluded() {
            QiPool.DrawResult result = new QiPool(1024).draw(50, woodOnlyRoots, Map.of(), new GameRandom(99L));

            assertEquals(50, result.drawnCounts().getOrDefault(Element.WOOD, 0));
            assertEquals(0, result.drawnCounts().getOrDefault(Element.METAL, 0));
        }

        @Test
        void drawDoesNotMutateSpiritRoots() {
            Map<Element, Integer> roots = new EnumMap<>(woodOnlyRoots);

            new QiPool(1024).draw(50, roots, Map.of(), new GameRandom(99L));

            assertEquals(new EnumMap<>(woodOnlyRoots), roots, "Spirit roots must not be mutated");
        }

        @Test
        void allZeroWeightsFallBackToUniformDistribution() {
            Map<Element, Integer> allZero = new EnumMap<>(Element.class);
            for (Element element : Element.values()) {
                allZero.put(element, 0);
            }

            QiPool.DrawResult result = new QiPool(10000).draw(500, allZero, Map.of(), new GameRandom(12345L));

            for (Element element : Element.values()) {
                int count = result.drawnCounts().getOrDefault(element, 0);
                assertTrue(count > 60 && count < 140, "Expected ~100 draws for " + element + ", got " + count);
            }
        }
    }

    @Nested
    class CostSolver {
        private final List<QiCostTerm> twoDistinct = List.of(QiCostTerm.singleElement(2), QiCostTerm.singleElement(1));

        /** 3 FIRE + 2 WATER. */
        private QiPool pool() {
            QiPool pool = new QiPool(1024);
            pool.gain(Element.FIRE, 3);
            pool.gain(Element.WATER, 2);
            return pool;
        }

        @Test
        void specificElementPlusAnyAcceptsAnyRemainderButRequiresTheElement() {
            QiPool pool = pool();
            List<QiCostTerm> firePlusAny = List.of(QiCostTerm.element(Element.FIRE, 1), QiCostTerm.any(1));

            assertTrue(pool.canAfford(firePlusAny));
            assertTrue(pool.isValidPayment(firePlusAny, Map.of(Element.FIRE, 1, Element.WATER, 1)));
            assertTrue(pool.isValidPayment(firePlusAny, Map.of(Element.FIRE, 2)));
            assertFalse(pool.isValidPayment(firePlusAny, Map.of(Element.WATER, 2)));
        }

        @Test
        void multipleSingleElementTermsMustResolveToDistinctElements() {
            QiPool pool = pool();

            assertTrue(pool.canAfford(twoDistinct));
            assertTrue(pool.isValidPayment(twoDistinct, Map.of(Element.FIRE, 2, Element.WATER, 1)));
            assertTrue(pool.isValidPayment(twoDistinct, Map.of(Element.FIRE, 1, Element.WATER, 2)));
            assertFalse(pool.isValidPayment(twoDistinct, Map.of(Element.FIRE, 3)),
                "Multiple SINGLE_ELEMENT terms must not resolve to the same element");
        }

        @Test
        void singleElementExcludeListForbidsExcludedElements() {
            QiPool pool = pool();
            List<QiCostTerm> singleNoFire = List.of(QiCostTerm.singleElement(2, Set.of(Element.FIRE)));

            assertTrue(pool.canAfford(singleNoFire));
            assertFalse(pool.isValidPayment(singleNoFire, Map.of(Element.FIRE, 2)));
            assertTrue(pool.isValidPayment(singleNoFire, Map.of(Element.WATER, 2)));
        }

        @Test
        void cannotAffordDistinctTermsFromASingleElementPool() {
            QiPool metalOnly = new QiPool(1024);
            metalOnly.gain(Element.METAL, 5);

            assertFalse(metalOnly.canAfford(twoDistinct),
                "Only 1 element in pool cannot satisfy 2 distinct SINGLE_ELEMENT terms");
        }

        @Test
        void spendDeductsExactlyTheChosenPayment() {
            QiPool pool = pool();

            Map<Element, Integer> spent = pool.spend(twoDistinct, Map.of(Element.FIRE, 1, Element.WATER, 2));

            assertEquals(Map.of(Element.FIRE, 1, Element.WATER, 2), spent);
            assertEquals(2, pool.amount(Element.FIRE));
            assertEquals(0, pool.amount(Element.WATER));
        }
    }

    @Nested
    class PlayerChosenPayment {
        /** Dual Attack costs SINGLE_ELEMENT(2) + SINGLE_ELEMENT(1); the player holds 3 FIRE + 2 EARTH. */
        private CombatSession session() {
            var registries = registries(List.of(BuiltInCombatEffects.attack("dual_strike", 8.0)), List.of(), List.of());
            Ability dualAttack = Ability.withEffectIds("a_dual", "Dual Attack", AbilityType.ACTIVE,
                List.of(QiCostTerm.singleElement(2), QiCostTerm.singleElement(1)),
                Set.of(TargetingRule.TARGET_ENEMY), List.of("dual_strike"));
            CombatSession session = startedSession(registries, 5L, hero(50, dualAttack), encounter(1), Map.of(1, dummy(1, 30)));
            session.player().qiPool().gain(Element.FIRE, 3);
            session.player().qiPool().gain(Element.EARTH, 2);
            return session;
        }

        @Test
        void invalidPaymentIsRejected() {
            CombatSession session = session();

            assertThrows(IllegalArgumentException.class,
                () -> session.activatePlayerAbility("a_dual", 1, Map.of(Element.FIRE, 3)));
        }

        @Test
        void validPaymentResolvesTheAbilityAndSpendsTheChosenElements() {
            CombatSession session = session();

            session.activatePlayerAbility("a_dual", 1, Map.of(Element.FIRE, 1, Element.EARTH, 2));

            assertEquals(22, session.participant(1).currentHp());
            assertEquals(2, session.player().qiPool().amount(Element.FIRE));
            assertEquals(0, session.player().qiPool().amount(Element.EARTH));
        }
    }

    @Nested
    class LoadedCostTerms {
        private ContentLoadResult<Ability> load(Path tempDir) throws IOException {
            Path file = tempDir.resolve("abilities.json");
            Files.writeString(file, """
                {
                  "abilities": [
                    {
                      "id": "combo", "name": "Combo", "type": "ACTIVE",
                      "cost": [
                        {"kind": "ELEMENT", "element": "fire", "amount": 1},
                        {"kind": "SINGLE_ELEMENT", "amount": 2, "excludeElements": ["water"]},
                        {"kind": "ANY", "amount": 1}
                      ],
                      "targetingRules": ["TARGET_ENEMY"], "effects": ["atk"]
                    },
                    {
                      "id": "free-passive", "name": "Free Passive", "type": "PASSIVE", "cost": [],
                      "targetingRules": ["SELF"], "effects": ["atk"]
                    },
                    {
                      "id": "bad-passive", "name": "Bad Passive", "type": "PASSIVE",
                      "cost": [{"kind": "ANY", "amount": 1}],
                      "targetingRules": ["SELF"], "effects": ["atk"]
                    }
                  ]
                }
                """);
            EffectRegistry<AbilityEffectDefinition> registry = new EffectRegistry<>();
            registry.initialize(List.of(BuiltInCombatEffects.attack("atk", 5.0)));
            return new ContentLoader(new WarningLog(tempDir.resolve("warnings.log"))).loadAbilities(file, registry);
        }

        @Test
        void parsesElementSingleElementWithExclusionsAndAnyTerms(@TempDir Path tempDir) throws IOException {
            Ability combo = load(tempDir).validEntries().get(0);

            assertEquals(List.of(
                QiCostTerm.element(Element.FIRE, 1),
                QiCostTerm.singleElement(2, Set.of(Element.WATER)),
                QiCostTerm.any(1)
            ), combo.cost());
        }

        @Test
        void rejectsPassivesWithAQiCostButAcceptsFreePassives(@TempDir Path tempDir) throws IOException {
            ContentLoadResult<Ability> result = load(tempDir);

            assertEquals(2, result.validEntries().size());
            assertEquals(1, result.invalidEntries().size());
            assertEquals("free-passive", result.validEntries().get(1).id());
            assertTrue(result.validEntries().get(1).cost().isEmpty());
        }
    }
}
