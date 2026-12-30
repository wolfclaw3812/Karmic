package karmic.combat;

import karmic.combat.CombatEffects.CombatLingeringEffect;
import karmic.combat.CombatEffects.CombatTriggerContext;
import karmic.combat.EnemyEncounterModels.EnemyEncounterDefinition;
import karmic.combat.EnemyEncounterModels.EnemySpawn;
import karmic.combat.EnemyEncounterModels.EnemyTemplate;
import karmic.combat.EnemyEncounterModels.PlayerCombatSetup;
import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.EffectInvocation;
import karmic.engine.EngineContracts.ImmediateEffectDefinition;
import karmic.engine.EngineContracts.LingeringEffectDefinition;
import karmic.engine.EngineContracts.StatusEffectDefinition;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/** Shared fixtures for combat tests: registries, abilities, participants, encounters and sessions. */
final class CombatTestSupport {

    static final CombatConfig DEFAULT_CONFIG = new CombatConfig(10, 10, 1024, 65535);

    private CombatTestSupport() {
    }

    static EffectRegistries defaultRegistries() {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        return registries;
    }

    static EffectRegistries registries(
        List<? extends ImmediateEffectDefinition> immediate,
        List<? extends LingeringEffectDefinition> lingering,
        List<? extends StatusEffectDefinition> status
    ) {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.copyOf(immediate), List.copyOf(lingering), List.copyOf(status), List.of(), List.of()
        ));
        return registries;
    }

    static Ability active(String id, TargetingRule rule, EffectInvocation... effects) {
        return new Ability(id, id, AbilityType.ACTIVE, List.of(), Set.of(rule), List.of(effects));
    }

    static Ability passive(String id, EffectInvocation... effects) {
        return new Ability(id, id, AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of(effects));
    }

    static Ability activeWithEffectIds(String id, TargetingRule rule, String... effectIds) {
        return Ability.withEffectIds(id, id, AbilityType.ACTIVE, List.of(), Set.of(rule), List.of(effectIds));
    }

    static Ability passiveWithEffectIds(String id, String... effectIds) {
        return Ability.withEffectIds(id, id, AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of(effectIds));
    }

    static PlayerCombatSetup hero(int hp, List<Ability> actives, List<Ability> passives) {
        return new PlayerCombatSetup("Hero", hp, hp, 100.0, Map.of(), 0, actives, passives);
    }

    static PlayerCombatSetup hero(int hp, Ability... actives) {
        return hero(hp, List.of(actives), List.of());
    }

    static EnemyTemplate dummy(int templateId, int hp) {
        return new EnemyTemplate(templateId, "Dummy" + templateId, hp, 10.0, Map.of(), 0, List.of(), List.of());
    }

    /** Encounter whose spawns occupy slots 1..n with the given enemy template IDs. */
    static EnemyEncounterDefinition encounter(int... templateIdsBySlot) {
        List<EnemySpawn> spawns = new ArrayList<>();
        for (int i = 0; i < templateIdsBySlot.length; i++) {
            spawns.add(new EnemySpawn(i + 1, templateIdsBySlot[i]));
        }
        return new EnemyEncounterDefinition(1, "Test Encounter", 10, spawns, List.of(), List.of());
    }

    static CombatSession startedSession(
        EffectRegistries registries,
        long seed,
        PlayerCombatSetup player,
        EnemyEncounterDefinition encounter,
        Map<Integer, EnemyTemplate> templates
    ) {
        CombatSession session = new CombatSession(
            DEFAULT_CONFIG, registries, new GameRandom(seed), player, encounter, templates
        );
        session.startCombat();
        return session;
    }

    /** Started session with default effects against a single 10-speed dummy of the given HP. */
    static CombatSession startedDuel(PlayerCombatSetup player, int enemyHp) {
        return startedSession(defaultRegistries(), 1L, player, encounter(1), Map.of(1, dummy(1, enemyHp)));
    }

    static CombatLingeringEffect lingering(String id, String triggerEvent, BiConsumer<CombatTriggerContext, Object> onTrigger) {
        return new CombatLingeringEffect() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String triggerEvent() {
                return triggerEvent;
            }

            @Override
            public void onTrigger(CombatTriggerContext context, Object payload) {
                onTrigger.accept(context, payload);
            }
        };
    }

    static <T extends CombatPresentationEvent> List<T> eventsOf(CombatSession session, Class<T> type) {
        return session.presentationEvents().stream().filter(type::isInstance).map(type::cast).toList();
    }

    static int indexOf(List<CombatPresentationEvent> events, Class<?> type) {
        for (int i = 0; i < events.size(); i++) {
            if (type.isInstance(events.get(i))) {
                return i;
            }
        }
        return -1;
    }

    static int indexOfLingeringTrigger(List<CombatPresentationEvent> events, String effectId) {
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i) instanceof CombatPresentationEvent.LingeringEffectTriggered triggered
                && triggered.effectId().equals(effectId)) {
                return i;
            }
        }
        return -1;
    }

    static boolean hasLingering(CombatParticipant participant, String effectId) {
        return participant.lingeringEffects().stream().anyMatch(effect -> effect.effectId().equals(effectId));
    }
}
