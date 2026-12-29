package karmic.meta;

import java.util.Map;

public record UpgradeEffectInvocation(String effectId, Map<String, Object> params) {
    public UpgradeEffectInvocation {
        if (effectId == null || effectId.isBlank()) {
            throw new IllegalArgumentException("effectId must not be blank");
        }
        params = params == null ? Map.of() : Map.copyOf(params);
    }

    public UpgradeEffectInvocation(String effectId) {
        this(effectId, Map.of());
    }
}
