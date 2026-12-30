package karmic.run;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.GameRandom;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static karmic.run.EncounterTestSupport.ZERO_MODS;
import static org.junit.jupiter.api.Assertions.*;

/** Resolving CSV pool references in {@link RewardPoolCatalog} and selecting from them. */
final class RewardPoolCsvReferenceTest {

    private static final Reward BACKUP = new Reward("backup_cultivation", 5.0, ZERO_MODS);
    private static final Reward R1_LOW = new Reward("r1_low_card", 10.0, ZERO_MODS);
    private static final Reward FIRE_SPARK = new Reward("fire_spark", 10.0, ZERO_MODS);
    private static final Reward WATER_DROP = new Reward("water_drop", 10.0, ZERO_MODS);
    private static final Map<Element, Integer> ROOTS = Map.of(Element.FIRE, 10);

    private final RewardPoolCatalog catalog = RewardPoolCatalog.builder()
        .backupPool(List.of(BACKUP))
        .putPool(1, RewardQuality.LOW, List.of(R1_LOW))
        .putNamedPool("basic_elemental", List.of(FIRE_SPARK, WATER_DROP))
        .build();
    private final RewardSelector selector = new RewardSelector();

    @Test
    void resolvesBackupPoolCsv() {
        assertEquals(List.of(BACKUP), catalog.resolvePool("pool_backup.csv"));
    }

    @Test
    void resolvesRealmQualityPoolCsv() {
        assertEquals(List.of(R1_LOW), catalog.resolvePool("pool_realm1_low.csv"));
    }

    @Test
    void resolvesNamedPoolByCsvFileNameOrBareName() {
        assertEquals(List.of(FIRE_SPARK, WATER_DROP), catalog.resolvePool("pool_basic_elemental.csv"));
        assertEquals(List.of(FIRE_SPARK, WATER_DROP), catalog.resolvePool("basic_elemental"));
    }

    @Test
    void selectingFromBackupCsvIsReportedAsBackupOffering() {
        RewardSelector.RewardOffering offering = selector.selectRewardsFromPool(
            1, "pool_backup.csv", 3, ROOTS, Set.of(), catalog, new GameRandom(1L)
        );

        assertTrue(offering.usedBackupPool());
        assertEquals(List.of(BACKUP), offering.choices());
    }

    @Test
    void selectionFromNamedPoolHonorsRequestedCount() {
        RewardSelector.RewardOffering offering = selector.selectRewardsFromPool(
            1, "pool_basic_elemental.csv", 1, ROOTS, Set.of(), catalog, new GameRandom(2L)
        );

        assertFalse(offering.usedBackupPool());
        assertEquals(1, offering.choices().size());
    }

    @Test
    void fullyOwnedNamedPoolFallsBackToBackupPool() {
        RewardSelector.RewardOffering offering = selector.selectRewardsFromPool(
            1, "pool_basic_elemental.csv", 2, ROOTS, Set.of("fire_spark", "water_drop"), catalog, new GameRandom(3L)
        );

        assertTrue(offering.usedBackupPool());
        assertEquals(List.of(BACKUP), offering.choices());
    }
}
