# Implementation Plan: Card-Based Roguelite Core Engine

This roadmap turns the requirements in [spec.md](./spec.md) into an incremental, testable core engine. It covers the specified engine and progression systems; UI, authored narrative content, and advanced enemy decision-making remain out of scope.

**Pause-and-ask rule:** Items marked as intentionally unresolved in [spec.md](./spec.md) or [QUESTION.md](./QUESTION.md) are implementation gates. Before implementing one, stop, alert the user with the specific decision needed, and wait. Do not invent defaults or proceed with the affected behavior. Deferred items are marked: “we will discuss this further when it is time to implement, or if the user asks.”

## Phase 1 — Confirm implementation constraints and close required gaps

- [x] Inspect the repository and establish its language, project structure, test runner, and existing conventions before choosing implementation details.
- [x] Deliver in small milestones rather than requiring the full engine in the first milestone.
- [x] Leave unresolved `variables.json` values as `"TODO"` for the user to fill manually; do not change them or implement dependent behavior without checking first.
- [x] Use the current equal node-category weights (`20` each) and eight intermediate columns; keep minimum/maximum column counts configurable.
- [x] Implement a map layout where every node is reachable from the start and can reach the end; algorithmically adjust layouts that fail the required edge constraints.
- [x] Confirm that the initial lingering-effect activation counts as depth 1 toward the nested-trigger limit.

**Repository baseline:** Initial inspection found no application language/runtime, source code, project manifest, or test runner. Java 25 was selected, and a minimal Gradle Java project now targets that toolchain. The local environment has JDK 21, so the Java 25 Gradle build requires a JDK 25 installation; the implementation and focused tests were compiled and run with JDK 21 for compatibility.

**Exit:** Existing decisions are documented, unresolved decisions are explicitly gated, and implementation/test conventions are known.

## Phase 2 — Establish engine foundations and data contracts

- [x] Define typed contracts for participants, abilities, statuses, lingering effects, nodes, rewards, realms, and registry-backed effect definitions.
- [x] Implement loading and validation for game variables, talents, abilities, and reward-pool CSVs. Resolve CSV columns by header, log and skip invalid rows, check duplicate IDs only among valid rows, and disable only affected non-critical content on data errors; invalid critical `variables.json` stops startup with an error.
- [x] Validate Talent/Ability definitions and effect IDs at startup; collect invalid entries and skip/log any Talent or Ability that references invalid content.
- [x] Provide one seeded random-number source for all run randomness, with a way to verify that the same seed and choices reproduce the same results.
- [x] Centralize modifier-zone math and final-step rounding. Initialize effect registries once at application startup.
- [x] Replace non-finite numeric values with their applicable maximum and log the correction; negative values are allowed only where field semantics permit them.
- [x] Create or truncate `logs/warnings.log` before loading external data; record parser and validation diagnostics with source/location, and surface fatal errors and log-write failures.
- [x] Implement event dispatch, per-action activation tracking, self-trigger prevention, charge preservation when activation is cancelled, and the depth-10 guard (initial activation is depth 1).

**Exit:** Valid data loads into usable engine models; invalid data produces explicit errors and diagnostics in the current-launch warning log; foundational deterministic and trigger behavior has focused tests.

## Phase 3 — Implement meta-progression and pre-run setup

- [x] Model Karma and Destiny Points, including their paired earning rule, spending rules, permanent upgrades, prerequisite purchases, and full refunds outside a run.
- [x] Persist permanent upgrade ownership, Karma, and Destiny in a flexible project-appropriate format.
- [x] Persist in-progress run details and the 100 most recent non-favorited completed runs; retain favorited runs outside that limit.
- [x] Add persistent unlock and activation state for optional Difficulty Modifiers; pause and ask before implementing their catalog or gameplay/reward effects.
- [x] Implement pre-run initialization in the specified order: base stats and Realm 1 slots, three active Talents, then active Permanent Upgrades.
- [x] Implement weighted Spirit Root rolls, lock-aware rerolls, clamping, and the specified cost formula.
- [x] Implement distinct Talent offers, lock-aware rerolls without replacement, sufficient-currency checks, and non-inflating base costs.

**Exit:** Pre-run state is reproducible from its seed, follows the required initialization order, and correctly handles locks, costs, and upgrade refunds.

## Phase 4 — Implement the out-of-combat run loop

- [x] Generate seven seeded floor DAGs with a start, intermediate columns, and ending node; enforce forward-only connections, degree limits, and start-to-end reachability.
- [x] Assign visible node categories during map generation while deferring node contents until entry.
- [x] Implement node entry/resolution/claim states so management actions remain blocked until rewards are claimed.
- [x] Create per-Floor enemy and non-combat encounter pool placeholders marked `TODO` (shared encounter contract agreed: weighted encounter IDs with `weight = 0` permitted, `preDialogue`/`postDialogue` using `speakerID` + optional `speakerName` + `text`; enemy encounters use `spawns` with `slot` + `enemyID` and runtime `entityId` assigned at combat start; non-combat encounters use a single `decision` with `prompt` and `options` containing `id`, `label`, `effects`, and optional `outcomeDialogue`).
- [ ] Pause before finalizing the encounter catalog split, defeat-vs-victory dialogue triggers, enemy definitions, full pool contents, selection weights, scaling, or non-combat encounter rewards/effects. we will discuss this further when it is time to implement, or if the user asks.
- [x] Resolve Combat, Bounty, Encounter, and Recovery nodes; award currency before reward choices, then require claim before node completion. Pause at any unresolved encounter content or Difficulty Modifier effect.
- [x] Select up to three valid rewards without replacement, excluding owned cards; use an injectable backup reward pool while keeping the backup pool file format and High/Exceptional pool usage deferred.
- [ ] Pause and ask before populating per-Floor encounter pools, defining selection weights, or implementing encounter-specific rewards/effects. we will discuss this further when it is time to implement, or if the user asks.
- [x] Add cumulative Cultivation and sequential Breakthroughs, including Realm unlocks, Breakthrough effects, HP updates, and slot-capacity changes.
- [x] Implement the generalized cumulative cube-root Cultivation-to-Karma conversion at run end (`floor(cbrt(totalCultivation))` across all Realms, rounded down).
- [x] Add fixed Active/Passive ability slots, matching-type overwrite behavior, discard of unaccepted offers, and free reordering.

**Exit:** A seeded run can progress through nodes, claim valid rewards, and Breakthrough without violating action gating or progression rules.

## Phase 5 — Implement combat resolution

- [ ] Instantiate combat encounters from weighted enemy encounter IDs (`spawns` by `slot` + `enemyID`, optional `preDialogue`/`postDialogue` hooks), keeping `slot` separate from runtime `entityId` (`0` = player, `1..N` = initial enemies in ascending `slot` order, monotonically increasing `entityId` for mid-combat summons/allies).
- [ ] Build the Action Value scheduler: process ready actors before time jumps; order by accumulated gauge, Speed, player priority, and entity ID; preserve gauge and queue ready actors after Speed changes; handle zero-Speed actors per the spec.
- [ ] Initialize every participant's accumulated gauge to `0`; pause before implementing all-zero-Speed scheduling until its threshold-zero non-progress case is resolved.
- [ ] Implement Qi pools and caps, gain/draw events, batch-stable Spirit Weighting, uniform fallback when all weights are zero, and end-of-turn Qi discard rules.
- [ ] Implement turn-start and turn-end sequences in their specified order, including status timing, Block halving, Qi draws, lingering effects, and early abort on defeat.
- [ ] Add status stack limits and the specified potency/duration behaviors. Keep status damage distinct from Attack and Effect Damage; implement pre-Block `ON_DAMAGE_TAKEN_BLOCK` and post-Block `ON_DAMAGE_TAKEN` events.
- [ ] Resolve Active and Passive abilities through registered effects; apply Attack/Defend modifier zones and final rounding, and implement Effect Damage and direct HP changes according to their separate rules.
- [ ] Add lingering-effect stacking, conditions, expiration, charge/duration updates, combat cleanup, and trigger-chain safeguards.
- [ ] Implement baseline enemy turns using legal affordable abilities and the defined random selection behavior; handle combat victory, defeat, revives, and explicit win conditions.
- [ ] Implement the five defined ability targeting rules; pause before implementing ability priority or further enemy AI behavior. we will discuss this further when it is time to implement, or if the user asks.
- [ ] Pause and ask before implementing difficulty-modifier content/effects or behavior that depends on the remaining `"TODO"` tuning values.

**Exit:** Combat outcomes, event order, resource changes, defeat conditions, and trigger behavior match the written rules and focused acceptance tests.

## Phase 6 — Integrate, validate, and document

- [ ] Connect pre-run setup, map progression, node rewards, Breakthroughs, loadouts, and combat into one run lifecycle.
- [ ] Cover every acceptance criterion in `spec.md`, including exact math, scheduling, turn ordering, persistence/history, reroll weighting/costs, backup rewards when defined, warning logging, and Breakthrough HP/slot updates.
- [ ] Test that parser diagnostics are logged with source/location, fatal parsing errors remain visible, and the warning log is reset at startup.
- [ ] Add integration tests for deterministic seeded runs and interactions across progression, rewards, combat, and registries.
- [ ] Run the repository’s targeted formatter, linter, type-check, and test commands; address regressions introduced by the engine work.
- [ ] Document configuration formats, resolved tuning values, registry extension points, and any remaining intentionally deferred scope.

**Exit:** The in-scope engine has a verified end-to-end run path, passing relevant checks, and documentation consistent with the implemented behavior.

## Key dependencies and risks

- [ ] Confirm the repository’s actual language and runtime before Phases 2–5; the TypeScript examples in the spec do not establish the project stack.
- [ ] Do not replace unresolved tuning placeholders or other user-input gates with guessed defaults; stop and ask when implementation reaches them.
- [ ] Route **all** random choices—including map generation, rolls, rewards, and enemy ability selection—through the same seeded RNG to ensure reproducibility.
- [ ] Implement trigger dispatch and the Action Value scheduler as explicit state transitions; test ordering and cancellation, not only final outcomes.
