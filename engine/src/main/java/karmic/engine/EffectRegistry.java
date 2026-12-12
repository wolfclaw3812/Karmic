package karmic.engine;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class EffectRegistry<T extends EngineContracts.EffectDefinition> {
    private Map<String, T> definitions = Map.of();
    private boolean initialized;

    public synchronized void initialize(Collection<T> effectDefinitions) {
        if (initialized) {
            throw new IllegalStateException("Effect registry is already initialized");
        }
        if (effectDefinitions == null) {
            throw new IllegalArgumentException("Effect definitions must not be null");
        }
        Map<String, T> indexed = new HashMap<>();
        for (T definition : effectDefinitions) {
            if (definition == null || definition.id() == null || definition.id().isBlank()) {
                throw new IllegalArgumentException("Effect IDs must not be blank");
            }
            if (indexed.putIfAbsent(definition.id(), definition) != null) {
                throw new IllegalArgumentException("Duplicate effect ID: " + definition.id());
            }
        }
        definitions = Map.copyOf(indexed);
        initialized = true;
    }

    public synchronized Optional<T> find(String id) {
        requireInitialized();
        return Optional.ofNullable(definitions.get(id));
    }

    public synchronized Set<String> ids() {
        requireInitialized();
        return definitions.keySet();
    }

    public synchronized boolean isInitialized() {
        return initialized;
    }

    private void requireInitialized() {
        if (!initialized) {
            throw new IllegalStateException("Effect registry has not been initialized");
        }
    }
}
