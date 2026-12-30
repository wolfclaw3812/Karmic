package karmic.combat;

import karmic.combat.CombatEvents.DamagePayload;
import karmic.combat.CombatEvents.ModifierCalcPayload;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.engine.WarningLog;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static karmic.combat.CombatTestSupport.DEFAULT_CONFIG;
import static karmic.combat.CombatTestSupport.active;
import static karmic.combat.CombatTestSupport.activeWithEffectIds;
import static karmic.combat.CombatTestSupport.dummy;
import static karmic.combat.CombatTestSupport.encounter;
import static karmic.combat.CombatTestSupport.hasLingering;
import static karmic.combat.CombatTestSupport.hero;
import static karmic.combat.CombatTestSupport.lingering;
import static karmic.combat.CombatTestSupport.passiveWithEffectIds;
import static karmic.combat.CombatTestSupport.registries;
import static karmic.combat.CombatTestSupport.startedDuel;
import static karmic.combat.CombatTestSupport.startedSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttackDamageCalculationTest {

    private static Ability attack(String id, int amount) {
        return active(id, TargetingRule.TARGET_ENEMY, EffectInvocation.of("attack", Map.of("amount", amount)));
    }

    private static Ability applyStatus(String id, TargetingRule rule, String statusId, int stacks) {
        return active(id, rule, EffectInvocation.of("apply_status", Map.of("statusId", statusId, "stacks", stacks)));
    }

    private static Ability applyLingering(String id, String lingeringId, int stacks) {
        return active(id, TargetingRule.SELF,
            EffectInvocation.of("apply_lingering", Map.of("lingeringId", lingeringId, "stacks", stacks)));
    }

    @Test
    void threeZoneMathPreservesFloatPrecisionAndFloorsOnlyAtTheFinalStep() {
        // base=5, baseAdd=2, baseMult=1.5, bonusAdd=1, bonusMult=1.2, finalMult=1.4 (Vulnerable), finalAdd=0
        // 5+2=7 -> 7*1.5=10.5 -> 10.5+1=11.5 -> 11.5*1.2=13.8 -> 13.8*1.4=19.32 -> floor=19
        var zoneModifier = lingering("zone_mod", CombatEvents.ON_BEFORE_ATTACK_CALC, (context, payload) -> {
            if (payload instanceof ModifierCalcPayload calc && calc.sourceEntityId() == context.ownerEntityId()) {
                calc.zones().addBase(2.0);
                calc.zones().multiplyBase(1.5);
                calc.zones().addBonus(1.0);
                calc.zones().multiplyBonus(1.2);
            }
        });
        EffectRegistries registries = registries(
            List.of(BuiltInCombatEffects.attack("atk_5", 5.0), BuiltInCombatEffects.applyStatus("apply_vuln_2", "vulnerable", 2)),
            List.of(zoneModifier),
            List.of(BuiltInCombatEffects.vulnerableStatus())
        );
        CombatSession session = startedSession(registries, 1L,
            hero(100,
                List.of(activeWithEffectIds("a_vuln", TargetingRule.TARGET_ENEMY, "apply_vuln_2"),
                    activeWithEffectIds("a_strike", TargetingRule.TARGET_ENEMY, "atk_5")),
                List.of(passiveWithEffectIds("p_mod", "zone_mod"))),
            encounter(1), Map.of(1, dummy(1, 100)));

        session.activatePlayerAbility("a_vuln", 1);
        session.activatePlayerAbility("a_strike", 1);

        assertEquals(81, session.participant(1).currentHp(), "Expected exactly 19 damage (100 - 19 = 81)");
    }

    @Nested
    class EffectAndDirectDamage {
        private final AtomicInteger preBlockReported = new AtomicInteger();
        private final AtomicInteger postBlockCount = new AtomicInteger();

        /** Enemy has 12 Block and Vulnerable before the player uses a 10 effect-damage ability. */
        private CombatSession sessionAfterEffectDamage() {
            var preBlock = lingering("pre_block", CombatEvents.ON_DAMAGE_TAKEN_BLOCK, (context, payload) -> {
                if (payload instanceof DamagePayload damage) {
                    preBlockReported.set(damage.amount());
                }
            });
            var postBlock = lingering("post_block", CombatEvents.ON_DAMAGE_TAKEN,
                (context, payload) -> postBlockCount.incrementAndGet());
            EffectRegistries registries = registries(
                List.of(
                    BuiltInCombatEffects.effectDamage("eff_dmg_10", 10.0),
                    BuiltInCombatEffects.applyStatus("apply_vuln_2", "vulnerable", 2),
                    BuiltInCombatEffects.directHpChange("direct_loss_7", -7)
                ),
                List.of(preBlock, postBlock),
                List.of(BuiltInCombatEffects.vulnerableStatus())
            );
            var enemy = new EnemyEncounterModels.EnemyTemplate(
                1, "Guarded", 50, 10.0, Map.of(), 0, List.of(), List.of(passiveWithEffectIds("p_enemy", "pre_block", "post_block"))
            );
            CombatSession session = startedSession(registries, 2L,
                hero(100,
                    activeWithEffectIds("a_vuln", TargetingRule.TARGET_ENEMY, "apply_vuln_2"),
                    activeWithEffectIds("a_eff", TargetingRule.TARGET_ENEMY, "eff_dmg_10"),
                    activeWithEffectIds("a_direct", TargetingRule.TARGET_ENEMY, "direct_loss_7")),
                encounter(1), Map.of(1, enemy));
            session.participant(1).setBlock(12);
            session.activatePlayerAbility("a_vuln", 1);
            session.activatePlayerAbility("a_eff", 1);
            return session;
        }

        @Test
        void effectDamageIgnoresVulnerableAndIsAbsorbedByBlock() {
            CombatSession session = sessionAfterEffectDamage();

            assertEquals(50, session.participant(1).currentHp());
            assertEquals(2, session.participant(1).block());
        }

        @Test
        void damageTakenBlockEventReportsPreBlockAmount() {
            sessionAfterEffectDamage();

            assertEquals(10, preBlockReported.get(), "ON_DAMAGE_TAKEN_BLOCK reports pre-Block incoming damage (10)");
        }

        @Test
        void damageTakenEventDoesNotFireWhenBlockAbsorbsAllDamage() {
            sessionAfterEffectDamage();

            assertEquals(0, postBlockCount.get(), "ON_DAMAGE_TAKEN must not fire when 0 damage reaches HP");
        }

        @Test
        void directHpLossBypassesBlock() {
            CombatSession session = sessionAfterEffectDamage();

            session.activatePlayerAbility("a_direct", 1);

            assertEquals(43, session.participant(1).currentHp());
            assertEquals(2, session.participant(1).block());
        }
    }

    @Nested
    class StrengthWeakAndVulnerable {
        private CombatSession session() {
            Ability buff = active("buff", TargetingRule.SELF,
                EffectInvocation.of("apply_status", Map.of("statusId", "strength", "stacks", 2)),
                EffectInvocation.of("apply_lingering", Map.of("lingeringId", "next_attack_damage", "stacks", 3)),
                EffectInvocation.of("apply_status", Map.of("statusId", "weak", "stacks", 1)));
            return startedDuel(hero(100, buff, applyStatus("vuln", TargetingRule.TARGET_ENEMY, "vulnerable", 1),
                attack("strike", 5)), 100);
        }

        @Test
        void strengthAndNextAttackDamageAddToBaseWhileWeakAndVulnerableMultiplyFinal() {
            CombatSession session = session();

            session.activatePlayerAbility("buff", null);
            session.activatePlayerAbility("vuln", 1);
            session.activatePlayerAbility("strike", 1);

            // base=5, strength=+2 (baseAdd), next_attack_damage=+3 (baseAdd) => baseSum=10
            // weak=0.75 (finalMult), vulnerable=1.4 (finalMult) => 10 * 0.75 * 1.4 = 10.5 => floor 10
            assertEquals(90, session.participant(1).currentHp());
        }

        @Test
        void weakDecaysAtTurnEndWhileStrengthPersists() {
            CombatSession session = session();
            session.activatePlayerAbility("buff", null);

            session.endPlayerTurn();

            assertNull(session.player().status("weak"));
            assertEquals(2, session.player().status("strength").stacks());
        }
    }

    @Nested
    class Ferocity {
        private CombatSession sessionWithTwoFerocity() {
            CombatSession session = startedDuel(hero(100,
                applyLingering("gain_ferocity", "ferocity", 2),
                attack("strike", 10),
                active("effect_hit", TargetingRule.TARGET_ENEMY, EffectInvocation.of("effect_damage", Map.of("amount", 10))),
                active("hp_drain", TargetingRule.TARGET_ENEMY, EffectInvocation.of("direct_hp", Map.of("amount", -10))),
                applyStatus("apply_vuln", TargetingRule.TARGET_ENEMY, "vulnerable", 2)), 100);
            session.activatePlayerAbility("gain_ferocity", null);
            return session;
        }

        @Test
        void nonAttackDamageIsNotScaledAndKeepsStacks() {
            CombatSession session = sessionWithTwoFerocity();

            session.activatePlayerAbility("effect_hit", 1);
            session.activatePlayerAbility("hp_drain", 1);

            assertEquals(80, session.participant(1).currentHp());
            assertEquals(2, session.player().lingeringStacks("ferocity"));
        }

        @Test
        void stacksScaleBonusMultAdditivelyAndOneStackIsConsumedPerAttack() {
            CombatSession session = sessionWithTwoFerocity();
            session.activatePlayerAbility("apply_vuln", 1);

            session.activatePlayerAbility("strike", 1);

            // 2 stacks = bonusMult 1.2; Vulnerable = finalMult 1.4 => floor(10 * 1.2 * 1.4) = floor(16.8) = 16.
            assertEquals(84, session.participant(1).currentHp());
            assertEquals(1, session.player().lingeringStacks("ferocity"));
        }

        @Test
        void finalStackScalesItsAttackAndExpires() {
            CombatSession session = sessionWithTwoFerocity();
            session.activatePlayerAbility("apply_vuln", 1);
            session.activatePlayerAbility("strike", 1);

            session.activatePlayerAbility("strike", 1);

            // 1 stack = bonusMult 1.1; Vulnerable = finalMult 1.4 => floor(10 * 1.1 * 1.4) = floor(15.4) = 15.
            assertEquals(69, session.participant(1).currentHp());
            assertTrue(session.player().lingeringEffects().isEmpty());
        }
    }

    @Nested
    class Sharpness {
        private CombatSession sessionWithSixSharpnessAfterEffectHit() {
            CombatSession session = startedDuel(hero(100,
                applyLingering("sharpen", "sharpness", 3),
                active("double_strike", TargetingRule.TARGET_ENEMY,
                    EffectInvocation.of("attack", Map.of("amount", 4)),
                    EffectInvocation.of("attack", Map.of("amount", 4))),
                applyStatus("apply_vuln", TargetingRule.TARGET_ENEMY, "vulnerable", 2),
                active("effect_hit", TargetingRule.TARGET_ENEMY, EffectInvocation.of("effect_damage", Map.of("amount", 5)))),
                100);
            session.activatePlayerAbility("sharpen", null);
            session.activatePlayerAbility("sharpen", null);
            session.activatePlayerAbility("effect_hit", 1);
            return session;
        }

        @Test
        void stacksAccumulateAndAreNotConsumedByEffectDamage() {
            CombatSession session = sessionWithSixSharpnessAfterEffectHit();

            assertEquals(95, session.participant(1).currentHp());
            assertEquals(6, session.player().lingeringStacks("sharpness"));
        }

        @Test
        void stacksPersistAcrossTurnEnd() {
            CombatSession session = sessionWithSixSharpnessAfterEffectHit();

            session.endPlayerTurn();

            assertEquals(6, session.player().lingeringStacks("sharpness"));
        }

        @Test
        void bonusAddAppliesOnlyToTheFirstHitThenExpires() {
            CombatSession session = sessionWithSixSharpnessAfterEffectHit();
            session.endPlayerTurn();

            session.activatePlayerAbility("apply_vuln", 1);
            session.activatePlayerAbility("double_strike", 1);

            // Hit 1: (4 + 6 bonusAdd) * 1.4 = 14; Hit 2: 4 * 1.4 = 5.6 -> 5. Total HP: 95 - 14 - 5 = 76.
            assertEquals(76, session.participant(1).currentHp());
            assertTrue(session.player().lingeringEffects().isEmpty());
        }
    }

    @Nested
    class PierceAndGuardbreak {
        private CombatSession session() {
            return startedDuel(hero(100,
                applyLingering("apply_pierce", "pierce", 2),
                applyLingering("apply_guardbreak", "guardbreak", 2),
                attack("strike_10", 10)), 100);
        }

        private CombatSession sessionAfterFirstPiercingStrike() {
            CombatSession session = session();
            session.participant(1).setBlock(25);
            session.activatePlayerAbility("apply_pierce", null);
            session.activatePlayerAbility("strike_10", 1);
            return session;
        }

        private CombatSession sessionAfterFirstGuardbreakStrike() {
            CombatSession session = session();
            session.participant(1).setBlock(14);
            session.activatePlayerAbility("apply_guardbreak", null);
            session.activatePlayerAbility("strike_10", 1);
            return session;
        }

        @Test
        void pierceIgnoresBlockAndConsumesOneStack() {
            CombatSession session = sessionAfterFirstPiercingStrike();

            assertEquals(25, session.participant(1).block());
            assertEquals(90, session.participant(1).currentHp());
            assertEquals(1, session.player().lingeringStacks("pierce"));
        }

        @Test
        void lastPierceStackIgnoresBlockAndExpires() {
            CombatSession session = sessionAfterFirstPiercingStrike();

            session.activatePlayerAbility("strike_10", 1);

            assertEquals(25, session.participant(1).block());
            assertEquals(80, session.participant(1).currentHp());
            assertFalse(hasLingering(session.player(), "pierce"));
        }

        @Test
        void guardbreakDoublesDamageToBlockAndConsumesOneStack() {
            CombatSession session = sessionAfterFirstGuardbreakStrike();

            // 10 Attack deals 20 to 14 Block, leaving 3 HP damage.
            assertEquals(0, session.participant(1).block());
            assertEquals(97, session.participant(1).currentHp());
            assertEquals(1, session.player().lingeringStacks("guardbreak"));
        }

        @Test
        void guardbreakDoesNotDoubleHpDamageWithoutBlockAndExpires() {
            CombatSession session = sessionAfterFirstGuardbreakStrike();

            session.activatePlayerAbility("strike_10", 1);

            assertEquals(87, session.participant(1).currentHp());
            assertFalse(hasLingering(session.player(), "guardbreak"));
        }
    }

    @Nested
    class AreaAndNonFiniteAttacks {
        private Path logPath;

        private CombatSession session(Path tempDir) throws IOException {
            var plusTwoAttack = lingering("plus_two_attack", CombatEvents.ON_BEFORE_ATTACK_CALC, (context, payload) -> {
                if (payload instanceof ModifierCalcPayload calc && calc.sourceEntityId() == context.ownerEntityId()) {
                    calc.zones().addBase(2.0);
                }
            });
            EffectRegistries registries = registries(
                List.of(BuiltInCombatEffects.attack("sweep_5", 5.0), BuiltInCombatEffects.attack("nan_attack", Double.NaN)),
                List.of(plusTwoAttack),
                List.of()
            );
            var player = hero(100,
                List.of(activeWithEffectIds("a_sweep", TargetingRule.ALL_ENEMIES, "sweep_5"),
                    activeWithEffectIds("a_nan", TargetingRule.TARGET_ENEMY, "nan_attack")),
                List.of(passiveWithEffectIds("p_buff", "plus_two_attack")));
            logPath = tempDir.resolve("warnings.log");
            CombatSession session = new CombatSession(
                DEFAULT_CONFIG, registries, new GameRandom(11L), player, encounter(1, 1), Map.of(1, dummy(1, 30)),
                Map.of(), new WarningLog(logPath)
            );
            session.startCombat();
            return session;
        }

        @Test
        void areaAttackAppliesCalculationModifiersToEveryTarget(@TempDir Path tempDir) throws IOException {
            CombatSession session = session(tempDir);

            session.activatePlayerAbility("a_sweep", null);

            assertEquals(23, session.participant(1).currentHp());
            assertEquals(23, session.participant(2).currentHp());
        }

        @Test
        void nonFiniteAttackIsNormalizedToMaximumDamageAndLogged(@TempDir Path tempDir) throws IOException {
            CombatSession session = session(tempDir);

            session.activatePlayerAbility("a_nan", 1);

            assertFalse(session.participant(1).isAlive());
            assertTrue(Files.readString(logPath).contains("CombatSession"),
                "Non-finite combat normalization must log to warnings.log");
        }
    }
}
