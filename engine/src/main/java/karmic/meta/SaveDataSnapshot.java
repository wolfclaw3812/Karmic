package karmic.meta;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SaveDataSnapshot(
    int schemaVersion,
    int karmaPoints,
    int destinyPoints,
    List<String> ownedUpgradeIds,
    boolean difficultyModifiersUnlocked,
    List<String> activeDifficultyModifierIds,
    InProgressRunRecord inProgressRun,
    List<CompletedRunRecord> recentNonFavoritedRuns,
    List<CompletedRunRecord> favoritedRuns
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public SaveDataSnapshot {
        if (schemaVersion < 1) {
            throw new IllegalArgumentException("schemaVersion must be at least 1");
        }
        if (karmaPoints < 0) {
            throw new IllegalArgumentException("karmaPoints must be non-negative");
        }
        if (destinyPoints < 0) {
            throw new IllegalArgumentException("destinyPoints must be non-negative");
        }
        ownedUpgradeIds = ownedUpgradeIds == null ? List.of() : List.copyOf(ownedUpgradeIds);
        activeDifficultyModifierIds = activeDifficultyModifierIds == null
            ? List.of()
            : List.copyOf(activeDifficultyModifierIds);
        recentNonFavoritedRuns = recentNonFavoritedRuns == null
            ? List.of()
            : List.copyOf(recentNonFavoritedRuns);
        favoritedRuns = favoritedRuns == null ? List.of() : List.copyOf(favoritedRuns);
    }

    public static SaveDataSnapshot fromState(
        MetaProgressionState meta,
        InProgressRunRecord inProgressRun,
        RunHistory history
    ) {
        return new SaveDataSnapshot(
            CURRENT_SCHEMA_VERSION,
            meta.karmaPoints(),
            meta.destinyPoints(),
            List.copyOf(meta.ownedUpgradeIds()),
            meta.difficultyModifiersUnlocked(),
            List.copyOf(meta.activeDifficultyModifierIds()),
            inProgressRun,
            history.recentNonFavoritedRuns(),
            history.favoritedRuns()
        );
    }

    public MetaProgressionState toMetaProgressionState(UpgradeTree upgradeTree) {
        return new MetaProgressionState(
            upgradeTree,
            karmaPoints,
            destinyPoints,
            ownedUpgradeIds,
            difficultyModifiersUnlocked,
            activeDifficultyModifierIds,
            inProgressRun != null
        );
    }

    public RunHistory toRunHistory() {
        return new RunHistory(recentNonFavoritedRuns, favoritedRuns);
    }
}
