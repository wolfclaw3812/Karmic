package karmic.meta;

import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.map.FloorMapGenerator;
import karmic.run.RunConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Shared fixtures for the pre-run setup and initialization tests. */
final class PreRunTestSupport {
    private PreRunTestSupport() {}

    /** minRoot 0, maxRoot 100, root reroll 10, talent reroll 15, max HP 100, speed 50. */
    static PreRunConfig defaultConfig() {
        return new PreRunConfig(0, 100, 10, 15, 100, 50.0);
    }

    static List<Talent> sampleTalents(int count) {
        List<Talent> talents = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            talents.add(new Talent("talent_" + i, "Talent " + i, List.of("eff_" + i)));
        }
        return talents;
    }

    /** Talents t0..t(count-1) each referencing a same-named run-start effect. */
    static List<Talent> namedTalents(int count) {
        List<Talent> talents = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            talents.add(new Talent("t" + i, "Talent " + i, List.of("t" + i)));
        }
        return talents;
    }

    /** Registries with run-start stubs matching {@link #namedTalents(int)} and all pre-run upgrade effects. */
    static EffectRegistries namedTalentRegistries(int count) {
        List<karmic.engine.EngineContracts.RunStartEffectDefinition> runStart = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String id = "t" + i;
            runStart.add(() -> id);
        }
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(new EffectRegistries.Definitions(
            List.of(), List.of(), List.of(), runStart, PreRunUpgradeEffects.all()
        ));
        return registries;
    }

    static MetaProgressionState metaWithSingleUpgrade(PermanentUpgradeNode node, int karma) {
        MetaProgressionState meta = new MetaProgressionState(new UpgradeTree(List.of(node)));
        meta.earnKarma(karma);
        meta.purchaseUpgrade(node.id());
        return meta;
    }

    /** One combat node per floor so the run starts straight into reward handling. */
    static RunConfig singleCombatRunConfig(List<Integer> breakthroughCosts) {
        return new RunConfig(
            7,
            new FloorMapGenerator.MapConfig(2, 2, 1, 1, 1, 1),
            Map.of(
                NodeCategory.COMBAT, 1,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 0,
                NodeCategory.RECOVERY, 0
            ),
            1,
            1,
            10,
            2,
            breakthroughCosts
        );
    }
}
