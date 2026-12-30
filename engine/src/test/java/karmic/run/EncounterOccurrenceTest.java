package karmic.run;

import karmic.engine.EngineContracts.Ability;
import karmic.engine.EngineContracts.NodeCategory;
import karmic.engine.GameRandom;
import karmic.map.FloorMapGenerator;
import karmic.meta.MetaProgressionState;
import karmic.meta.UpgradeTree;
import karmic.run.NonCombatEncounterModels.EncounterKey;
import karmic.run.NonCombatEncounterModels.NonCombatEncounterDefinition;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static karmic.run.EncounterTestSupport.STARTER;
import static karmic.run.EncounterTestSupport.countEncounterNodes;
import static karmic.run.EncounterTestSupport.poolBackedSession;
import static karmic.run.EncounterTestSupport.simpleEvent;
import static karmic.run.EncounterTestSupport.starterState;
import static org.junit.jupiter.api.Assertions.*;

/** Events occur at most once per run, are only recorded when entered, and cap ENCOUNTER nodes per floor. */
final class EncounterOccurrenceTest {

    private static final int DISABLED_EVENT_ID = 4;

    private static final List<NonCombatEncounterDefinition> FLOOR_1_POOL = List.of(
        simpleEvent(1, "Shrine", 50),
        simpleEvent(2, "Hermit", 50),
        simpleEvent(3, "Spring", 50),
        simpleEvent(DISABLED_EVENT_ID, "Disabled Event", 0)
    );
    private static final Map<Integer, List<NonCombatEncounterDefinition>> POOLS = Map.of(
        1, FLOOR_1_POOL,
        2, List.of(),
        3, List.of(simpleEvent(1, "Floor 3 Same Local ID", 50))
    );
    private static final RunConfig HEAVY_EVENT_CONFIG = new RunConfig(
        3,
        new FloorMapGenerator.MapConfig(6, 6, 2, 3, 1, 2),
        Map.of(
            NodeCategory.COMBAT, 10,
            NodeCategory.BOUNTY, 10,
            NodeCategory.ENCOUNTER, 200,
            NodeCategory.RECOVERY, 10
        ),
        10,
        5,
        50,
        0,
        List.of(100, 200, 300, 400)
    );

    // --- Pool counting and distinct selection ---

    @Test
    void possibleEncounterCountIgnoresWeightZeroAndAlreadyOccurredEvents() {
        assertEquals(3, NonCombatEncounterPoolLoader.countPossibleEncounters(FLOOR_1_POOL));
        assertEquals(1, NonCombatEncounterPoolLoader.countPossibleEncounters(FLOOR_1_POOL, Set.of(1, 3)));
        assertEquals(0, NonCombatEncounterPoolLoader.countPossibleEncounters(List.of()));
    }

    @Test
    void distinctWeightedSelectionReturnsEachPossibleEventOnce() {
        List<NonCombatEncounterDefinition> selected = NonCombatEncounterPoolLoader
            .selectDistinctWeighted(FLOOR_1_POOL, Set.of(), 3, new GameRandom(7L));

        assertEquals(Set.of(1, 2, 3), selected.stream().map(NonCombatEncounterDefinition::id).collect(Collectors.toSet()));
    }

    @Test
    void distinctWeightedSelectionRejectsMoreThanPossibleEvents() {
        assertThrows(
            IllegalArgumentException.class,
            () -> NonCombatEncounterPoolLoader.selectDistinctWeighted(FLOOR_1_POOL, Set.of(), 4, new GameRandom(7L))
        );
    }

    // --- Map generation caps ---

    @Test
    void generatedMapsCapEventNodesAtEachFloorsPossibleEvents() {
        for (long seed = 1L; seed <= 30L; seed++) {
            RunSession session = poolBackedSession(seed, HEAVY_EVENT_CONFIG, POOLS, Set.of());

            assertTrue(countEncounterNodes(session.floorMap(1)) <= 3, "Floor 1 has 3 possible events");
            assertEquals(0, countEncounterNodes(session.floorMap(2)), "Floor 2 has 0 possible events");
            assertTrue(countEncounterNodes(session.floorMap(3)) <= 1, "Floor 3 has 1 possible event");
        }
    }

    @Test
    void mapGenerationDoesNotMarkEventsOccurred() {
        RunSession session = poolBackedSession(5L, HEAVY_EVENT_CONFIG, POOLS, Set.of());

        assertTrue(session.occurredEncounters().isEmpty());
        assertEquals(3, session.possibleEncounterCount(1));
        assertEquals(0, session.possibleEncounterCount(2));
        assertEquals(1, session.possibleEncounterCount(3));
    }

    @Test
    void preOccurredEventsOnlyReduceTheirOwnFloorsCap() {
        RunSession resumed = poolBackedSession(
            5L, HEAVY_EVENT_CONFIG, POOLS, Set.of(new EncounterKey(1, 1), new EncounterKey(1, 3))
        );

        assertEquals(1, resumed.possibleEncounterCount(1));
        assertEquals(1, resumed.possibleEncounterCount(3), "Identity is scoped per (floor, id)");
        assertTrue(countEncounterNodes(resumed.floorMap(1)) <= 1);
    }

    // --- Full traversal preferring ENCOUNTER nodes ---

    private record Traversal(RunSession session, List<EncounterKey> enteredKeys, List<Integer> enteredIds,
                             int floor1EventsEntered, long floor1EventsOnMap) {}

    private static Traversal traverseFullRunPreferringEvents() {
        RunSession session = poolBackedSession(5L, HEAVY_EVENT_CONFIG, POOLS, Set.of());
        long floor1EventsOnMap = countEncounterNodes(session.floorMap(1));
        List<EncounterKey> enteredKeys = new java.util.ArrayList<>();
        List<Integer> enteredIds = new java.util.ArrayList<>();
        int floor1EventsEntered = 0;

        while (session.phase() != RunPhase.COMPLETED) {
            List<String> nextIds = session.availableNextNodeIds();
            assertFalse(nextIds.isEmpty(), "Run stalled in phase " + session.phase() + " at " + session.currentNodeId());
            String chosenId = nextIds.stream()
                .filter(id -> session.currentFloorMap().findNode(id).orElseThrow().category() == NodeCategory.ENCOUNTER)
                .findFirst()
                .orElse(nextIds.get(0));
            NodeCategory category = session.currentFloorMap().findNode(chosenId).orElseThrow().category();
            int floor = session.currentFloor();
            NodeContent content = session.enterNode(chosenId);

            switch (category) {
                case ENCOUNTER -> {
                    int encounterId = content.encounterId().orElseThrow();
                    assertTrue(session.hasEncounterOccurred(floor, encounterId));
                    assertEquals(encounterId, session.revealedEncounter(chosenId).orElseThrow().id());
                    enteredKeys.add(new EncounterKey(floor, encounterId));
                    enteredIds.add(encounterId);
                    if (floor == 1) {
                        floor1EventsEntered++;
                    }
                    session.resolveEncounter(EncounterResolution.completed());
                }
                case COMBAT, BOSS -> session.resolveCombat(CombatResolution.victory(session.currentHp()));
                case BOUNTY, RECOVERY -> {
                    // Bounty offers rewards on entry; Recovery auto-completes.
                }
            }
            if (session.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
                session.declineRewards();
            }
        }
        return new Traversal(session, enteredKeys, enteredIds, floor1EventsEntered, floor1EventsOnMap);
    }

    @Test
    void fullRunReachesCompletionEnteringEveryReachableEventNode() {
        Traversal traversal = traverseFullRunPreferringEvents();

        assertEquals(RunPhase.COMPLETED, traversal.session().phase());
        assertFalse(traversal.enteredKeys().isEmpty());
    }

    @Test
    void sameEventNeverOccursTwiceInARun() {
        List<EncounterKey> keys = traverseFullRunPreferringEvents().enteredKeys();

        assertEquals(keys.size(), new HashSet<>(keys).size());
    }

    @Test
    void weightZeroEventIsNeverSelected() {
        assertFalse(traverseFullRunPreferringEvents().enteredIds().contains(DISABLED_EVENT_ID));
    }

    @Test
    void occurredEncountersAreExactlyTheEnteredEvents() {
        Traversal traversal = traverseFullRunPreferringEvents();

        assertEquals(Set.copyOf(traversal.enteredKeys()), traversal.session().occurredEncounters());
    }

    @Test
    void unvisitedFloor1EventNodesAreNotMarkedOccurred() {
        Traversal traversal = traverseFullRunPreferringEvents();

        long floor1Occurred = traversal.session().occurredEncounters().stream().filter(k -> k.floor() == 1).count();
        assertEquals(traversal.floor1EventsEntered(), floor1Occurred);
        assertTrue(floor1Occurred <= traversal.floor1EventsOnMap());
    }

    // --- Lazy event draw on entry ---

    @Test
    void skippedEarlierEventNodeDoesNotConsumeTheEventDrawnLater() {
        List<NonCombatEncounterDefinition> pool = List.of(
            simpleEvent(1, "The Beginning", 10_000_000),
            simpleEvent(2, "Follow-Up Event", 1)
        );
        RunConfig config = new RunConfig(
            1,
            new FloorMapGenerator.MapConfig(4, 4, 2, 2, 1, 2),
            Map.of(
                NodeCategory.COMBAT, 10,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 200,
                NodeCategory.RECOVERY, 0
            ),
            10,
            5,
            50,
            0,
            List.of(100, 200, 300, 400)
        );

        // Find a seed where a column-1 ENCOUNTER node can be skipped and a later ENCOUNTER node entered.
        boolean verified = false;
        for (long seed = 1L; seed <= 200L && !verified; seed++) {
            RunSession session = poolBackedSession(seed, config, Map.of(1, pool), Set.of());
            List<String> firstColumn = session.availableNextNodeIds();
            Optional<String> nonEvent = firstColumn.stream()
                .filter(id -> categoryOf(session, id) != NodeCategory.ENCOUNTER)
                .findFirst();
            boolean hasEvent = firstColumn.stream().anyMatch(id -> categoryOf(session, id) == NodeCategory.ENCOUNTER);
            if (nonEvent.isEmpty() || !hasEvent) {
                continue;
            }
            winCombatNode(session, nonEvent.get());
            assertTrue(session.occurredEncounters().isEmpty());

            while (session.phase() == RunPhase.BETWEEN_NODES) {
                List<String> nextIds = session.availableNextNodeIds();
                Optional<String> eventNext = nextIds.stream()
                    .filter(id -> categoryOf(session, id) == NodeCategory.ENCOUNTER)
                    .findFirst();
                if (eventNext.isPresent()) {
                    NodeContent entered = session.enterNode(eventNext.get());
                    assertEquals(1, entered.encounterId().orElseThrow(),
                        "Skipped earlier ENCOUNTER node must not steal the overwhelming-weight starter event");
                    verified = true;
                    break;
                }
                String next = nextIds.get(0);
                if (session.currentFloorMap().isEndNode(next)) {
                    break;
                }
                winCombatNode(session, next);
            }
        }
        assertTrue(verified, "Expected at least one seed with a skippable early event and reachable later event");
    }

    @Test
    void enteringNodeWhoseGeneratedEventAlreadyOccurredIsRejected() {
        RunConfig config = new RunConfig(
            1,
            new FloorMapGenerator.MapConfig(2, 2, 1, 1, 1, 1),
            Map.of(
                NodeCategory.COMBAT, 0,
                NodeCategory.BOUNTY, 0,
                NodeCategory.ENCOUNTER, 100,
                NodeCategory.RECOVERY, 0
            ),
            10,
            5,
            50,
            0,
            List.of(100, 200, 300, 400)
        );
        NonCombatEncounterDefinition repeated = simpleEvent(1, "Repeated Event", 10);
        NodeContentGenerator brokenDuplicateGenerator = (floor, node, rng) ->
            node.category() == NodeCategory.ENCOUNTER
                ? NodeContent.forNonCombatEncounter(node.id(), floor, repeated)
                : new NodeContent(node.id(), floor, node.category(), "combat-" + node.id(), Map.of());
        RunSession session = new RunSession(
            "run-dup-guard",
            starterState(1L, List.of(STARTER.id())),
            new MetaProgressionState(new UpgradeTree(List.of())),
            new GameRandom(1L),
            config,
            RewardPoolCatalog.builder().build(),
            Map.<String, Ability>of(STARTER.id(), STARTER),
            brokenDuplicateGenerator,
            RecoveryHealModifier.identity(),
            RewardClaimHandler.noOp(),
            List.of()
        );
        session.enterNode(session.availableNextNodeIds().get(0));
        session.resolveEncounter(EncounterResolution.completed());
        assertEquals(Set.of(new EncounterKey(1, 1)), session.occurredEncounters());

        String secondEventNode = session.availableNextNodeIds().get(0);
        assertThrows(IllegalStateException.class, () -> session.enterNode(secondEventNode));
    }

    private static NodeCategory categoryOf(RunSession session, String nodeId) {
        return session.currentFloorMap().findNode(nodeId).orElseThrow().category();
    }

    private static void winCombatNode(RunSession session, String nodeId) {
        session.enterNode(nodeId);
        session.resolveCombat(CombatResolution.victory(session.currentHp()));
        if (session.phase() == RunPhase.AWAITING_REWARD_CLAIM) {
            session.declineRewards();
        }
    }
}
