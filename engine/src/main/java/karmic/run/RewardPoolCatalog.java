package karmic.run;

import karmic.engine.EngineContracts.Reward;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class RewardPoolCatalog {
    public record PoolKey(int realm, RewardQuality quality) {
        public PoolKey {
            if (realm < RealmProgression.MIN_REALM || realm > RealmProgression.MAX_REALM) {
                throw new IllegalArgumentException("realm must be in 1..5");
            }
            Objects.requireNonNull(quality, "quality must not be null");
        }
    }

    private final Map<PoolKey, List<Reward>> pools;
    private final List<Reward> backupPool;

    public RewardPoolCatalog(Map<PoolKey, List<Reward>> pools, List<Reward> backupPool) {
        Objects.requireNonNull(pools, "pools must not be null");
        Objects.requireNonNull(backupPool, "backupPool must not be null");
        Map<PoolKey, List<Reward>> copy = new LinkedHashMap<>();
        pools.forEach((key, rewards) -> {
            Objects.requireNonNull(key, "pool key must not be null");
            Objects.requireNonNull(rewards, "pool rewards must not be null");
            copy.put(key, List.copyOf(rewards));
        });
        this.pools = Map.copyOf(copy);
        this.backupPool = List.copyOf(backupPool);
    }

    public List<Reward> poolFor(int realm, RewardQuality quality) {
        return pools.getOrDefault(new PoolKey(realm, quality), List.of());
    }

    public List<Reward> backupPool() {
        return backupPool;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final Map<PoolKey, List<Reward>> pools = new LinkedHashMap<>();
        private List<Reward> backupPool = List.of();

        public Builder putPool(int realm, RewardQuality quality, List<Reward> rewards) {
            pools.put(new PoolKey(realm, quality), List.copyOf(rewards));
            return this;
        }

        public Builder backupPool(List<Reward> backupPool) {
            this.backupPool = List.copyOf(backupPool);
            return this;
        }

        public RewardPoolCatalog build() {
            return new RewardPoolCatalog(pools, backupPool);
        }
    }
}
