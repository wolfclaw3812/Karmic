package karmic.run;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Reward;

import java.util.List;
import java.util.Map;

/**
 * Result of resolving an Encounter node via an injectable encounter handler.
 * Instant defeat sets currentHp = 0 bypassing revives; all non-lethal outcomes complete the node.
 */
public record EncounterResolution(
    boolean instantDefeat,
    boolean lethalDefeat,
    int hpDelta,
    Map<Element, Integer> spiritRootDeltas,
    int bonusCultivation,
    List<Reward> rewardChoices
) {
    public EncounterResolution {
        if (bonusCultivation < 0) {
            throw new IllegalArgumentException("bonusCultivation must be non-negative");
        }
        spiritRootDeltas = spiritRootDeltas == null ? Map.of() : Map.copyOf(spiritRootDeltas);
        rewardChoices = rewardChoices == null ? List.of() : List.copyOf(rewardChoices);
    }

    public static EncounterResolution completed() {
        return new EncounterResolution(false, false, 0, Map.of(), 0, List.of());
    }

    public static EncounterResolution completedWithDeltas(
        int hpDelta,
        Map<Element, Integer> spiritRootDeltas,
        int bonusCultivation
    ) {
        return new EncounterResolution(false, false, hpDelta, spiritRootDeltas, bonusCultivation, List.of());
    }

    public static EncounterResolution instantDefeatOutcome() {
        return new EncounterResolution(true, false, 0, Map.of(), 0, List.of());
    }

    public static EncounterResolution lethalDefeatOutcome() {
        return new EncounterResolution(false, true, 0, Map.of(), 0, List.of());
    }
}
