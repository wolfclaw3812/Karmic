package karmic.run;

import karmic.engine.EngineContracts.Reward;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RewardPoolCatalog {
    private static final Pattern REALM_POOL_REF = Pattern.compile(
        "^pool_realm([1-5])_(low|medium|high|exceptional)(?:\\.csv)?$",
        Pattern.CASE_INSENSITIVE
    );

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
    private final Map<String, List<Reward>> namedPools;

    public RewardPoolCatalog(Map<PoolKey, List<Reward>> pools, List<Reward> backupPool) {
        this(pools, backupPool, Map.of());
    }

    public RewardPoolCatalog(
        Map<PoolKey, List<Reward>> pools,
        List<Reward> backupPool,
        Map<String, List<Reward>> namedPools
    ) {
        Objects.requireNonNull(pools, "pools must not be null");
        Objects.requireNonNull(backupPool, "backupPool must not be null");
        Objects.requireNonNull(namedPools, "namedPools must not be null");
        Map<PoolKey, List<Reward>> copy = new LinkedHashMap<>();
        pools.forEach((key, rewards) -> {
            Objects.requireNonNull(key, "pool key must not be null");
            Objects.requireNonNull(rewards, "pool rewards must not be null");
            copy.put(key, List.copyOf(rewards));
        });
        Map<String, List<Reward>> namedCopy = new LinkedHashMap<>();
        namedPools.forEach((name, rewards) -> {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("named pool key must not be blank");
            }
            Objects.requireNonNull(rewards, "named pool rewards must not be null");
            namedCopy.put(name.trim().toLowerCase(java.util.Locale.ROOT), List.copyOf(rewards));
        });
        this.pools = Map.copyOf(copy);
        this.backupPool = List.copyOf(backupPool);
        this.namedPools = Map.copyOf(namedCopy);
    }

    public List<Reward> poolFor(int realm, RewardQuality quality) {
        return pools.getOrDefault(new PoolKey(realm, quality), List.of());
    }

    public List<Reward> backupPool() {
        return backupPool;
    }

    public List<Reward> namedPool(String name) {
        Objects.requireNonNull(name, "name must not be null");
        return namedPools.getOrDefault(name.trim().toLowerCase(Locale.ROOT), List.of());
    }

    public Map<String, List<Reward>> namedPools() {
        return namedPools;
    }

    public static boolean isBackupPoolReference(String poolRef) {
        if (poolRef == null) {
            return false;
        }
        String normalized = stripCsvExtension(poolRef);
        return "pool_backup".equals(normalized) || "backup".equals(normalized);
    }

    public static Optional<PoolKey> parseRealmQualityReference(String poolRef) {
        if (poolRef == null) {
            return Optional.empty();
        }
        Matcher matcher = REALM_POOL_REF.matcher(poolRef.trim());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        int realm = Integer.parseInt(matcher.group(1));
        RewardQuality quality = RewardQuality.valueOf(matcher.group(2).toUpperCase(Locale.ROOT));
        return Optional.of(new PoolKey(realm, quality));
    }

    /**
     * Resolves a reward pool by CSV filename or logical pool name across the backup pool,
     * Realm/Quality pools ({@code pool_realm<1-5>_<tier>.csv}), and named CSV pools
     * ({@code pool_<name>.csv} or {@code <name>}).
     */
    public List<Reward> resolvePool(String poolRef) {
        Objects.requireNonNull(poolRef, "poolRef must not be null");
        String trimmed = poolRef.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("poolRef must not be blank");
        }
        if (isBackupPoolReference(trimmed)) {
            return backupPool;
        }
        Optional<PoolKey> realmKey = parseRealmQualityReference(trimmed);
        if (realmKey.isPresent()) {
            return poolFor(realmKey.get().realm(), realmKey.get().quality());
        }
        String normalized = stripCsvExtension(trimmed);
        if (normalized.startsWith("pool_") && normalized.length() > "pool_".length()) {
            String stripped = normalized.substring("pool_".length());
            List<Reward> byStripped = namedPools.get(stripped);
            if (byStripped != null) {
                return byStripped;
            }
        }
        return namedPools.getOrDefault(normalized, List.of());
    }

    private static String stripCsvExtension(String raw) {
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.endsWith(".csv")) {
            normalized = normalized.substring(0, normalized.length() - 4);
        }
        return normalized;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final Map<PoolKey, List<Reward>> pools = new LinkedHashMap<>();
        private List<Reward> backupPool = List.of();
        private final Map<String, List<Reward>> namedPools = new LinkedHashMap<>();

        public Builder putPool(int realm, RewardQuality quality, List<Reward> rewards) {
            pools.put(new PoolKey(realm, quality), List.copyOf(rewards));
            return this;
        }

        public Builder backupPool(List<Reward> backupPool) {
            this.backupPool = List.copyOf(backupPool);
            return this;
        }

        public Builder putNamedPool(String name, List<Reward> rewards) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("named pool key must not be blank");
            }
            namedPools.put(name.trim().toLowerCase(java.util.Locale.ROOT), List.copyOf(rewards));
            return this;
        }

        public RewardPoolCatalog build() {
            return new RewardPoolCatalog(pools, backupPool, namedPools);
        }
    }
}
