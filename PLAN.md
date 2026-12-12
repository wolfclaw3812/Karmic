# Implementation Plan: Card-Based Roguelite Core Engine

This roadmap turns the requirements in [spec.md](./spec.md) into an incremental, testable core engine. It covers the specified engine and progression systems; UI, authored narrative content, and advanced enemy decision-making remain out of scope.

## Phase 1 — Confirm implementation constraints and close required gaps

- [ ] Inspect the repository and establish its language, project structure, test runner, and existing conventions before choosing implementation details.
- [ ] Confirm the first delivery includes the full in-scope engine, rather than a smaller playable milestone.
- [ ] Resolve the required `variables.json` values: starting HP and Speed, reroll costs, node and run rewards, Realm thresholds, and per-Realm Qi draws.
- [ ] Define the map node-category distribution weights. Confirm how generated connections must preserve a valid route from the start to the ending node when adjacent columns have different sizes.
- [ ] Specify the counting convention for the maximum nested trigger depth and any remaining data-validation behavior needed for malformed configuration.

**Exit:** Required game-balance inputs and ambiguous generation/trigger rules are documented; implementation and test conventions are known.

## Phase 2 — Establish engine foundations and data contracts

- [ ] Define typed contracts for participants, abilities, statuses, lingering effects, nodes, rewards, realms, and registry-backed effect definitions.
- [ ] Implement loading and validation for game variables, talents, abilities, and reward-pool CSVs. Resolve CSV columns by header, ignore invalid rows as specified, and reject duplicate reward IDs across pools.
- [ ] Provide one seeded random-number source for all run randomness, with a way to verify that the same seed and choices reproduce the same results.
- [ ] Centralize modifier-zone math and final-step rounding. Initialize effect registries once at application startup.
- [ ] Create or truncate `logs/warnings.log` before loading external data; record parser and validation diagnostics with source/location, and surface fatal errors and log-write failures.
- [ ] Implement event dispatch with the nested-trigger limit, per-action activation tracking, self-trigger prevention, and charge preservation when activation is cancelled.

**Exit:** Valid data loads into usable engine models; invalid data produces explicit errors and diagnostics in the current-launch warning log; foundational deterministic and trigger behavior has focused tests.

## Phase 3 — Implement meta-progression and pre-run setup

- [ ] Model Karma and Destiny Points, including their paired earning rule, spending rules, permanent upgrades, prerequisite purchases, and full refunds outside a run.
- [ ] Add persistent unlocks for optional Difficulty Modifiers after the upgrade tree is completed; support multiple active modifiers and their run/reward effects.
- [ ] Implement pre-run initialization in the specified order: base stats and Realm 1 slots, three active Talents, then active Permanent Upgrades.
- [ ] Implement weighted Spirit Root rolls, lock-aware rerolls, clamping, and the specified cost formula.
- [ ] Implement distinct Talent offers, lock-aware rerolls without replacement, sufficient-currency checks, and non-inflating base costs.

**Exit:** Pre-run state is reproducible from its seed, follows the required initialization order, and correctly handles locks, costs, and upgrade refunds.

## Phase 4 — Implement the out-of-combat run loop

- [ ] Generate seven seeded floor DAGs with a start, intermediate columns, and ending node; enforce forward-only connections, degree limits, and start-to-end reachability.
- [ ] Assign visible node categories during map generation while deferring node contents until entry.
- [ ] Implement node entry/resolution/claim states so management actions remain blocked until rewards are claimed.
- [ ] Resolve Combat, Bounty, Encounter, and Recovery nodes; award configured node rewards and apply Difficulty Modifier behavior.
- [ ] Select reward offerings using Spirit Root-weighted drop rates, the all-zero fallback, current-Realm defaults, and exclusions for duplicate or already-owned cards.
- [ ] Add cumulative Cultivation and sequential Breakthroughs, including Realm unlocks, Breakthrough effects, HP updates, and slot-capacity changes.
- [ ] Add fixed Active/Passive ability slots, matching-type overwrite behavior, discard of unaccepted offers, and free reordering.

**Exit:** A seeded run can progress through nodes, claim valid rewards, and Breakthrough without violating action gating or progression rules.

## Phase 5 — Implement combat resolution

- [ ] Build the Action Value scheduler: threshold calculation, direct time jumps, overflow turns, tie-breaking, zero-Speed handling, and immediate recalculation after Speed changes.
- [ ] Implement Qi pools and caps, gain/draw events, batch-stable Spirit Weighting, uniform fallback when all weights are zero, and end-of-turn Qi discard rules.
- [ ] Implement turn-start and turn-end sequences in their specified order, including status timing, Block halving, Qi draws, lingering effects, and early abort on defeat.
- [ ] Add status stack limits and the specified potency/duration behaviors. Keep status damage distinct from Attack and Effect Damage for Block and event handling.
- [ ] Resolve Active and Passive abilities through registered effects; apply Attack/Defend modifier zones and final rounding, and implement Effect Damage and direct HP changes according to their separate rules.
- [ ] Add lingering-effect stacking, conditions, expiration, charge/duration updates, combat cleanup, and trigger-chain safeguards.
- [ ] Implement baseline enemy turns using legal affordable abilities and the defined random selection behavior; handle combat victory, defeat, revives, and explicit win conditions.

**Exit:** Combat outcomes, event order, resource changes, defeat conditions, and trigger behavior match the written rules and focused acceptance tests.

## Phase 6 — Integrate, validate, and document

- [ ] Connect pre-run setup, map progression, node rewards, Breakthroughs, loadouts, and combat into one run lifecycle.
- [ ] Cover every acceptance criterion in `spec.md`, including exact math, scheduling, turn ordering, reroll weighting/costs, reward fallback, and Breakthrough HP/slot updates.
- [ ] Test that parser diagnostics are logged with source/location, fatal parsing errors remain visible, and the warning log is reset at startup.
- [ ] Add integration tests for deterministic seeded runs and interactions across progression, rewards, combat, and registries.
- [ ] Run the repository’s targeted formatter, linter, type-check, and test commands; address regressions introduced by the engine work.
- [ ] Document configuration formats, resolved tuning values, registry extension points, and any remaining intentionally deferred scope.

**Exit:** The in-scope engine has a verified end-to-end run path, passing relevant checks, and documentation consistent with the implemented behavior.

## Key dependencies and risks

- [ ] Confirm the repository’s actual language and runtime before Phases 2–5; the TypeScript examples in the spec do not establish the project stack.
- [ ] Settle the required tuning constants and node-category weights before final gameplay acceptance.
- [ ] Route **all** random choices—including map generation, rolls, rewards, and enemy ability selection—through the same seeded RNG to ensure reproducibility.
- [ ] Implement trigger dispatch and the Action Value scheduler as explicit state transitions; test ordering and cancellation, not only final outcomes.
