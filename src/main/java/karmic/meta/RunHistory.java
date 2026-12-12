package karmic.meta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Retains the 100 most recent non-favorited completed runs while preserving all favorited runs
 * separately outside that limit.
 */
public final class RunHistory {
    public static final int MAX_NON_FAVORITED_RUNS = 100;

    private final List<CompletedRunRecord> recentNonFavoritedRuns = new ArrayList<>();
    private final List<CompletedRunRecord> favoritedRuns = new ArrayList<>();
    private final Set<String> knownRunIds = new HashSet<>();

    public RunHistory() {}

    public RunHistory(
        Collection<CompletedRunRecord> nonFavoritedRuns,
        Collection<CompletedRunRecord> favoritedRuns
    ) {
        if (nonFavoritedRuns != null) {
            for (CompletedRunRecord run : nonFavoritedRuns) {
                recordCompletedRun(run.favorited() ? run.withFavorited(false) : run);
            }
        }
        if (favoritedRuns != null) {
            for (CompletedRunRecord run : favoritedRuns) {
                recordCompletedRun(run.favorited() ? run : run.withFavorited(true));
            }
        }
    }

    public void recordCompletedRun(CompletedRunRecord run) {
        Objects.requireNonNull(run, "run must not be null");
        if (!knownRunIds.add(run.runId())) {
            throw new IllegalArgumentException("Duplicate completed run ID: " + run.runId());
        }
        if (run.favorited()) {
            favoritedRuns.add(run);
        } else {
            recentNonFavoritedRuns.add(run);
            trimNonFavorited();
        }
    }

    public void favoriteRun(String runId) {
        Objects.requireNonNull(runId, "runId must not be null");
        for (CompletedRunRecord run : favoritedRuns) {
            if (run.runId().equals(runId)) {
                return;
            }
        }
        for (int i = 0; i < recentNonFavoritedRuns.size(); i++) {
            CompletedRunRecord run = recentNonFavoritedRuns.get(i);
            if (run.runId().equals(runId)) {
                recentNonFavoritedRuns.remove(i);
                favoritedRuns.add(run.withFavorited(true));
                return;
            }
        }
        throw new IllegalArgumentException("Unknown completed run ID: " + runId);
    }

    public void unfavoriteRun(String runId) {
        Objects.requireNonNull(runId, "runId must not be null");
        for (CompletedRunRecord run : recentNonFavoritedRuns) {
            if (run.runId().equals(runId)) {
                return;
            }
        }
        for (int i = 0; i < favoritedRuns.size(); i++) {
            CompletedRunRecord run = favoritedRuns.get(i);
            if (run.runId().equals(runId)) {
                favoritedRuns.remove(i);
                recentNonFavoritedRuns.add(run.withFavorited(false));
                recentNonFavoritedRuns.sort(Comparator.comparingLong(CompletedRunRecord::completedAtEpochMillis));
                trimNonFavorited();
                return;
            }
        }
        throw new IllegalArgumentException("Unknown completed run ID: " + runId);
    }

    public Optional<CompletedRunRecord> findById(String runId) {
        for (CompletedRunRecord run : favoritedRuns) {
            if (run.runId().equals(runId)) {
                return Optional.of(run);
            }
        }
        for (CompletedRunRecord run : recentNonFavoritedRuns) {
            if (run.runId().equals(runId)) {
                return Optional.of(run);
            }
        }
        return Optional.empty();
    }

    public List<CompletedRunRecord> recentNonFavoritedRuns() {
        return List.copyOf(recentNonFavoritedRuns);
    }

    public List<CompletedRunRecord> favoritedRuns() {
        return List.copyOf(favoritedRuns);
    }

    public List<CompletedRunRecord> allCompletedRuns() {
        List<CompletedRunRecord> combined = new ArrayList<>(
            recentNonFavoritedRuns.size() + favoritedRuns.size()
        );
        combined.addAll(recentNonFavoritedRuns);
        combined.addAll(favoritedRuns);
        return List.copyOf(combined);
    }

    private void trimNonFavorited() {
        while (recentNonFavoritedRuns.size() > MAX_NON_FAVORITED_RUNS) {
            CompletedRunRecord evicted = recentNonFavoritedRuns.removeFirst();
            knownRunIds.remove(evicted.runId());
        }
    }
}
