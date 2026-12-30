package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.AbilityType;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.EngineContracts.QiCostTerm;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.EngineContracts.SpiritCategory;
import karmic.engine.EngineContracts.SpiritGrowthEvent;
import karmic.engine.EngineContracts.SpiritGrowthSpec;
import karmic.engine.EngineContracts.SpiritPercentTrigger;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.TargetingRule;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.InitializedRunState;
import karmic.meta.MetaProgressionState;
import karmic.meta.RunHistory;
import karmic.meta.SaveDataSnapshot;
import karmic.meta.UpgradeTree;
import karmic.run.NonCombatEncounterModels.EncounterDecision;
import karmic.run.NonCombatEncounterModels.EncounterOption;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import karmic.run.RunSaveCoordinator.ContinueRunResult;
import karmic.run.RunSaveCoordinator.RunDependencies;

import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** Shared fixtures for run save/restore tests. */
final class RunPersistenceTestSupport {

    static final Map<Element, Double> ZERO_MODS = Map.of(
        Element.METAL, 0.0,
        Element.WOOD, 0.0,
        Element.WATER, 0.0,
        Element.FIRE, 0.0,
        Element.EARTH, 0.0
    );

    private RunPersistenceTestSupport() {}

    /** Floors of two single-node columns whose regular nodes are all {@code only}. */
    static RunConfig twoColumnConfig(int floors, NodeCategory only, int karmaPerNode, List<Integer> thresholds) {
        Map<NodeCategory, Integer> weights = new EnumMap<>(NodeCategory.class);
        for (NodeCategory category : List.of(
            NodeCategory.COMBAT, NodeCategory.ENCOUNTER, NodeCategory.BOUNTY, NodeCategory.RECOVERY
        )) {
            weights.put(category, category == only ? 100 : 0);
        }
        return new RunConfig(
            floors,
            new FloorMapGenerator.MapConfig(2, 2, 1, 1, 1, 1),
            weights,
            10,
            karmaPerNode,
            50,
            10,
            thresholds
        );
    }

    /** A restored run together with the meta-progression state it was restored against. */
    record Continued(RunSession session, MetaProgressionState meta) {}

    /** Saves a checkpoint, reloads it from disk, and continues the run (which must restore cleanly). */
    static Continued saveAndContinue(
        RunSaveCoordinator coordinator,
        Path saveFile,
        RunSession session,
        MetaProgressionState meta,
        RunHistory history,
        RunDependencies deps
    ) throws IOException {
        coordinator.saveCheckpoint(saveFile, session, meta, history);
        SaveDataSnapshot loaded = coordinator.store().load(saveFile).orElseThrow();
        MetaProgressionState restoredMeta = loaded.toMetaProgressionState(UpgradeTree.empty());
        RunSession restored = assertInstanceOf(
            ContinueRunResult.Restored.class,
            coordinator.tryContinueRun(saveFile, loaded, restoredMeta, deps)
        ).session();
        return new Continued(restored, restoredMeta);
    }

    /** Realm 2 session equipped with starter_slash, grow_strike, sublimity_palm and passive_turtle. */
    static RunSession newSimpleSession(
        String runId,
        long seed,
        RunConfig config,
        MetaProgressionState meta,
        RewardPoolCatalog rewardPools,
        Map<String, Ability> abilityCatalog,
        Map<Integer, List<NonCombatEncounterDefinition>> encounterPools
    ) {
        Map<Element, Integer> roots = new EnumMap<>(Element.class);
        for (Element element : Element.values()) {
            roots.put(element, 15);
        }
        InitializedRunState init = new InitializedRunState(
            seed,
            new Realm(2, 4, 1),
            90,
            100,
            12.0,
            roots,
            0,
            List.of(new Talent("t1", "T1", List.of())),
            List.of(),
            Set.of(),
            List.of("starter_slash", "grow_strike", "sublimity_palm"),
            List.of("passive_turtle"),
            List.of()
        );
        if (encounterPools != null) {
            return new RunSession(runId, init, meta, new GameRandom(seed), config, rewardPools, abilityCatalog, encounterPools);
        }
        return new RunSession(runId, init, meta, new GameRandom(seed), config, rewardPools, abilityCatalog);
    }

    static Map<String, Ability> buildAbilityCatalog() {
        Ability growStrike = new Ability(
            "grow_strike",
            "Growing Strike",
            AbilityType.ACTIVE,
            List.of(QiCostTerm.any(1)),
            Set.of(TargetingRule.TARGET_ENEMY),
            List.of(),
            null,
            1,
            Set.of(),
            SpiritGrowthSpec.individualPercent(List.of(
                new SpiritPercentTrigger(SpiritGrowthEvent.ON_COMBAT_COMPLETED, 5.0, null),
                new SpiritPercentTrigger(SpiritGrowthEvent.ON_ENEMY_DEFEATED_BY_ABILITY, 10.0, null),
                new SpiritPercentTrigger(SpiritGrowthEvent.ON_COMBAT_ENDED_ABOVE_HP_PERCENT, 7.5, 80.0)
            ))
        );
        Ability sublimityPalm = new Ability(
            "sublimity_palm",
            "Sublimity Palm",
            AbilityType.ACTIVE,
            List.of(QiCostTerm.any(1)),
            Set.of(TargetingRule.SELF),
            List.of(),
            null,
            1,
            Set.of(),
            SpiritGrowthSpec.global(SpiritCategory.SUBLIMITY, SpiritGrowthEvent.ON_NODE_COMPLETED, 1)
        );
        Ability passiveTurtle = new Ability(
            "passive_turtle",
            "Adamant Shell",
            AbilityType.PASSIVE,
            List.of(),
            Set.of(TargetingRule.SELF),
            List.of(),
            null,
            2,
            Set.of(),
            SpiritGrowthSpec.global(SpiritCategory.ADAMANCE, SpiritGrowthEvent.ON_FLOOR_COMPLETED, 1)
        );

        Map<String, Ability> map = new LinkedHashMap<>();
        map.put("starter_slash", damageCard("starter_slash", "Starter Slash"));
        map.put(growStrike.id(), growStrike);
        map.put(sublimityPalm.id(), sublimityPalm);
        map.put(passiveTurtle.id(), passiveTurtle);
        for (String id : List.of(
            "card_metal_1", "card_wood_1", "card_water_1", "card_fire_1", "card_earth_1",
            "card_metal_2", "card_wood_2", "card_water_2", "card_backup_1", "card_backup_2"
        )) {
            map.put(id, damageCard(id, id));
        }
        map.put("passive_wind", Ability.withEffectIds(
            "passive_wind", "Wind Mantra", AbilityType.PASSIVE, List.of(), Set.of(TargetingRule.SELF), List.of("gain_block")
        ));
        return Map.copyOf(map);
    }

    private static Ability damageCard(String id, String name) {
        return Ability.withEffectIds(
            id, name, AbilityType.ACTIVE, List.of(QiCostTerm.any(1)), Set.of(TargetingRule.TARGET_ENEMY), List.of("deal_damage")
        );
    }

    static RewardPoolCatalog buildRewardPools() {
        List<Reward> commonPool = List.of(
            new Reward("grow_strike", 12.0, Map.of(Element.FIRE, 0.2)),
            new Reward("sublimity_palm", 10.0, Map.of(Element.WOOD, 0.2)),
            new Reward("lotus_elixir", 9.0, ZERO_MODS),
            new Reward("card_metal_1", 10.0, Map.of(Element.METAL, 0.3)),
            new Reward("card_wood_1", 10.0, Map.of(Element.WOOD, 0.3)),
            new Reward("card_water_1", 10.0, Map.of(Element.WATER, 0.3)),
            new Reward("card_fire_1", 10.0, Map.of(Element.FIRE, 0.3)),
            new Reward("card_earth_1", 10.0, Map.of(Element.EARTH, 0.3)),
            new Reward("passive_turtle", 8.0, ZERO_MODS),
            new Reward("passive_wind", 8.0, ZERO_MODS)
        );
        RewardPoolCatalog.Builder builder = RewardPoolCatalog.builder();
        for (int realm = 1; realm <= 5; realm++) {
            builder.putPool(realm, RewardQuality.LOW, commonPool);
            builder.putPool(realm, RewardQuality.MEDIUM, commonPool);
        }
        builder.backupPool(List.of(
            new Reward("card_backup_1", 10.0, ZERO_MODS),
            new Reward("card_backup_2", 10.0, ZERO_MODS)
        ));
        return builder.build();
    }

    static Map<Integer, List<NonCombatEncounterDefinition>> buildEncounterPools(int floors) {
        Map<Integer, List<NonCombatEncounterDefinition>> pools = new LinkedHashMap<>();
        for (int floor = 1; floor <= floors; floor++) {
            pools.put(floor, List.of(
                encounterDef(1, "Ancient Shrine F" + floor),
                encounterDef(2, "Wandering Cultivator F" + floor),
                encounterDef(3, "Misty Gorge F" + floor),
                encounterDef(4, "Spirit Spring F" + floor)
            ));
        }
        return Map.copyOf(pools);
    }

    private static NonCombatEncounterDefinition encounterDef(int id, String name) {
        return new NonCombatEncounterDefinition(
            id,
            name,
            10,
            List.of(),
            new EncounterDecision(
                "Choose wisely at " + name,
                List.of(new EncounterOption(1, "Proceed", List.of(), List.of()))
            ),
            List.of()
        );
    }
}
