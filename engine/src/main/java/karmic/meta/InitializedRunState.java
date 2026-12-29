package karmic.meta;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Realm;
import karmic.engine.EngineContracts.Talent;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record InitializedRunState(
    long seed,
    Realm realm,
    int currentHp,
    int maxHp,
    double speed,
    Map<Element, Integer> spiritRoots,
    int cultivationPoints,
    List<Talent> activeTalents,
    List<PermanentUpgradeNode> activeUpgrades,
    Set<String> activeDifficultyModifierIds,
    List<String> activeAbilityIds,
    List<String> passiveAbilityIds,
    List<String> startingRewardIds,
    List<String> initializationOrder
) {
    public InitializedRunState {
        spiritRoots = Map.copyOf(spiritRoots);
        activeTalents = List.copyOf(activeTalents);
        activeUpgrades = List.copyOf(activeUpgrades);
        activeDifficultyModifierIds = Set.copyOf(activeDifficultyModifierIds);
        activeAbilityIds = List.copyOf(activeAbilityIds);
        passiveAbilityIds = List.copyOf(passiveAbilityIds);
        startingRewardIds = startingRewardIds == null ? List.of() : List.copyOf(startingRewardIds);
        initializationOrder = List.copyOf(initializationOrder);
    }

    public InitializedRunState(
        long seed,
        Realm realm,
        int currentHp,
        int maxHp,
        double speed,
        Map<Element, Integer> spiritRoots,
        int cultivationPoints,
        List<Talent> activeTalents,
        List<PermanentUpgradeNode> activeUpgrades,
        Set<String> activeDifficultyModifierIds,
        List<String> activeAbilityIds,
        List<String> passiveAbilityIds,
        List<String> initializationOrder
    ) {
        this(
            seed,
            realm,
            currentHp,
            maxHp,
            speed,
            spiritRoots,
            cultivationPoints,
            activeTalents,
            activeUpgrades,
            activeDifficultyModifierIds,
            activeAbilityIds,
            passiveAbilityIds,
            List.of(),
            initializationOrder
        );
    }

    public InProgressRunRecord toInProgressRunRecord(String runId) {
        return new InProgressRunRecord(
            runId,
            seed,
            1,
            0,
            null,
            realm.level(),
            currentHp,
            maxHp,
            speed,
            spiritRoots,
            cultivationPoints,
            0,
            activeTalents.stream().map(Talent::id).toList(),
            activeUpgrades.stream().map(PermanentUpgradeNode::id).toList(),
            List.copyOf(activeDifficultyModifierIds),
            activeAbilityIds,
            passiveAbilityIds,
            List.of(),
            Map.of()
        );
    }
}
