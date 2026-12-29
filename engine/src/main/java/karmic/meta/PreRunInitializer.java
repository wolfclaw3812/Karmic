package karmic.meta;

import karmic.engine.EffectRegistries;
import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.RunStartEffectDefinition;
import karmic.engine.EngineContracts.RunStartEffectInvocation;
import karmic.engine.EngineContracts.Talent;
import karmic.engine.EngineContracts.UpgradeAndModifierDefinition;
import karmic.engine.GameRandom;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Executes pre-run initialization in strict specification order:
 * 1. Base player stats and Realm 1 defaults (2 Active slots, 0 Passive slots).
 * 2. The 3 active Talents via RunStartEffectRegistry.
 * 3. Active Permanent Upgrades via UpgradeAndModifierRegistry.
 */
public final class PreRunInitializer {
    public static final Realm REALM_1 = new Realm(1, 2, 0);

    private PreRunInitializer() {}

    public static InitializedRunState initialize(
        PreRunConfig config,
        GameRandom random,
        MetaProgressionState meta,
        EffectRegistries registries,
        Map<Element, Integer> rolledSpiritRoots,
        List<Talent> activeTalents
    ) {
        Objects.requireNonNull(config, "config must not be null");
        Objects.requireNonNull(random, "random must not be null");
        Objects.requireNonNull(meta, "meta must not be null");
        Objects.requireNonNull(registries, "registries must not be null");
        Objects.requireNonNull(rolledSpiritRoots, "rolledSpiritRoots must not be null");
        Objects.requireNonNull(activeTalents, "activeTalents must not be null");

        if (!registries.isInitialized()) {
            throw new IllegalStateException("Effect registries must be initialized before starting a run");
        }
        validateActiveTalents(activeTalents);

        // Step 1: Base player stats and Realm 1 defaults.
        RunInitializationContext context = new RunInitializationContext(
            random,
            config.maxSpiritRoot(),
            REALM_1,
            config.playerStartingMaxHp(),
            config.playerStartingSpeed(),
            rolledSpiritRoots
        );
        context.recordStep("BASE_STATS_AND_REALM_1");

        // Step 2: Execute the 3 active Talents via RunStartEffectRegistry.
        for (Talent talent : activeTalents) {
            for (RunStartEffectInvocation invocation : talent.effects()) {
                String effectId = invocation.effectId();
                RunStartEffectDefinition definition = registries.runStart().find(effectId)
                    .orElseThrow(() -> new IllegalStateException(
                        "Unregistered RunStartEffect '" + effectId + "' referenced by talent '" + talent.id() + "'"
                    ));
                String paramIssue = definition.validateParams(invocation.params());
                if (paramIssue != null) {
                    throw new IllegalArgumentException(
                        "Invalid parameters for RunStartEffect '" + effectId
                            + "' referenced by talent '" + talent.id() + "': " + paramIssue
                    );
                }
                context.recordStep("TALENT:" + talent.id() + ":" + effectId);
                if (definition instanceof ExecutableRunStartEffect executable) {
                    executable.apply(context, invocation.params());
                }
            }
        }

        // Step 3: Execute active Permanent Upgrades in deterministic topological order.
        List<PermanentUpgradeNode> activeUpgrades = meta.activeOwnedUpgradesInOrder();
        for (PermanentUpgradeNode upgrade : activeUpgrades) {
            for (UpgradeEffectInvocation invocation : upgrade.effects()) {
                String effectId = invocation.effectId();
                UpgradeAndModifierDefinition definition = registries.upgradeAndModifier().find(effectId)
                    .orElseThrow(() -> new IllegalStateException(
                        "Unregistered UpgradeEffect '" + effectId + "' referenced by upgrade '" + upgrade.id() + "'"
                    ));
                context.recordStep("UPGRADE:" + upgrade.id() + ":" + effectId);
                if (definition instanceof ExecutableUpgradeEffect executable) {
                    executable.apply(context, invocation.params());
                }
            }
        }

        return new InitializedRunState(
            random.seed(),
            context.realm(),
            context.currentHp(),
            context.maxHp(),
            context.speed(),
            context.spiritRoots(),
            context.cultivationPoints(),
            activeTalents,
            activeUpgrades,
            meta.activeDifficultyModifierIds(),
            context.activeAbilityIds(),
            context.passiveAbilityIds(),
            context.startingRewardIds(),
            context.executionLog()
        );
    }

    private static void validateActiveTalents(List<Talent> activeTalents) {
        if (activeTalents.size() != TalentRoller.OFFER_COUNT) {
            throw new IllegalArgumentException(
                "Pre-run initialization requires exactly " + TalentRoller.OFFER_COUNT + " active talents"
            );
        }
        Set<String> seenIds = new HashSet<>();
        for (Talent talent : activeTalents) {
            if (talent == null || !seenIds.add(talent.id())) {
                throw new IllegalArgumentException("Active talents must be non-null and mutually distinct");
            }
        }
    }
}
