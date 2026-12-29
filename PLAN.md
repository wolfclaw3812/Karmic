# Implementation Plan: Card-Based Roguelite Core Engine & libGDX Frontend

This roadmap turns the requirements in [spec.md](./spec.md) into an incremental, testable core engine (Phases 1–4 and Phase 6), with a lightweight multi-module Gradle & libGDX setup step in Phase 5, localization foundations in Phase 7, a pre-GUI vertical-slice integration and content/test stabilization pass in Phase 7.5, a dedicated graphical frontend prototype using **libGDX (Java, LWJGL3 desktop)** in Phase 8, frontend polish and packaging in Phase 9, and final end-to-end integration and validation in Phase 10. Authored narrative content and advanced enemy decision-making remain out of scope.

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

## Phase 5 — Restructure Gradle and scaffold the libGDX desktop module

- [x] Split the project into a multi-module Gradle build with a headless `:engine` module (all existing `karmic.*` core code and JUnit tests, zero libGDX dependencies) and a `:desktop` module depending on `:engine` and libGDX (LWJGL3).
- [x] Verify `data/` and `logs/` path resolution across modules so `EngineDataBootstrap` and all existing unit/verification tests continue to pass unchanged.
- [x] Verify local JDK / Java 25 toolchain compatibility with Gradle and libGDX (LWJGL3).
- [x] Add a minimal libGDX desktop smoke-test launcher that opens a blank window and cleanly invokes engine bootstrap—keeping actual UI screens, art, shaders, and VFX deferred until Phase 8.

**Exit:** Multi-module Gradle builds cleanly, all existing engine tests pass in `:engine`, and `:desktop` launches a minimal libGDX window connected to `:engine` with the headless boundary enforced by Gradle.

## Phase 6 — Implement combat resolution

- [x] Instantiate combat encounters from weighted enemy encounter IDs (`spawns` by `slot` + `enemyID`, optional `preDialogue`/`postDialogue` hooks), keeping `slot` separate from runtime `entityId` (`0` = player, `1..N` = initial enemies in ascending `slot` order, monotonically increasing `entityId` for mid-combat summons/allies).
- [x] Build the Action Value scheduler: process ready actors before time jumps; order by accumulated gauge, Speed, player priority, and entity ID; preserve gauge and queue ready actors after Speed changes; handle zero-Speed actors per the spec.
- [x] Initialize every participant's accumulated gauge to `0`; whenever `threshold <= 0` (all active participants have `Speed <= 0`), skip readiness checks and immediately end combat as a player loss.
- [x] Implement Qi pools and caps, gain/draw events, batch-stable Spirit Weighting, uniform fallback when all weights are zero, and end-of-turn Qi discard rules.
- [x] Implement turn-start and turn-end sequences in their specified order, including status timing, Block halving, Qi draws, lingering effects, and early abort on defeat.
- [x] Add status stack limits and the specified potency/duration behaviors. Keep status damage distinct from Attack and Effect Damage; implement pre-Block `ON_DAMAGE_TAKEN_BLOCK` and post-Block `ON_DAMAGE_TAKEN` events.
- [x] Resolve Active and Passive abilities through registered effects; apply Attack/Defend modifier zones and final rounding, and implement Effect Damage and direct HP changes according to their separate rules.
- [x] Add optional ID-based previous-ability bonus effects to Active Ability content, validating their registered effect references. Track each combatant's last successfully activated Active Ability independently across turns within a combat; do not update it for passives or failed activations. Resolve normal effects before matching bonus effects and test turn boundaries, combat resets, and independent combatants.
- [x] Add lingering-effect stacking, conditions, expiration, charge/duration updates, combat cleanup, and trigger-chain safeguards.
- [x] Implement baseline enemy turns using legal affordable abilities and the defined random selection behavior; handle combat victory, defeat, revives, and explicit win conditions.
- [x] Implement the five defined ability targeting rules and data-driven enemy AI (`data/enemies.json` templates with optional `"ai"` state machines, `RANDOM`/`PRIORITY`/`WEIGHTED` selection, multi-card combos with sequential Qi payment planning, declarative `when` conditions, and targeting policies, falling back to baseline random selection when `"ai"` is empty).
- [x] Support per-effect target overrides without changing ability-level target selection, and consume `next_attack_damage` stacks according to their timing relative to direct Attacks; document the confirmed rules in [spec.md](./spec.md).
- [x] Emit immutable combat state snapshots and an ordered presentation event stream (e.g., turn shifts, Qi draws, ability activations, damage/block, status changes, lingering triggers) so the libGDX frontend can animate combat step-by-step while keeping core combat headless and deterministic.
- [ ] Pause and ask before implementing difficulty-modifier content/effects or behavior that depends on the remaining `"TODO"` tuning values.

**Exit:** Combat outcomes, event order, resource changes, defeat conditions, trigger behavior, and presentation events match the written rules and focused acceptance tests.

## Phase 7 — Establish localization foundations

- [x] Implement a central localization service using UTF-8 locale files and stable, namespaced content keys such as `enemy.1.name` and `ability.basic_attack.name`; keep gameplay identifiers and rules independent of displayed text.
- [x] Retain existing English content `name` fields as the initial English source during migration. Fall back to English for missing translations, flag missing translation keys, and report missing English source text.
- [x] Support parameterized complete messages and language-appropriate plural handling for future UI labels, descriptions, and dialogue.
- [x] Add focused tests for translated content lookup, English fallback, missing-key reporting, and unchanged gameplay IDs and behavior.
- [x] Prepare frontend integration for translated text expansion and language-appropriate font glyph coverage, so adding a language primarily requires translations and any necessary font assets.

**Exit:** Player-visible text can be resolved independently of gameplay IDs, with English fallback and diagnostics for missing text; the frontend can build on these foundations.

## Phase 7.5 — Wire vertical-slice integration and stabilize content/tests

- [x] Add a valid starter `data/talents.json` catalog with at least three distinct Talents and registered `RunStartEffect` definitions so `EngineDataBootstrap`, `PreRunSetupSession`, and `PreRunInitializer` can roll and start runs without missing-file startup warnings; pause and confirm starter Talent designs/effects with the user before authoring if not already specified.
- [x] Extend `EngineDataBootstrap` (and `KarmicDesktopApp` bootstrap definitions) to load `data/enemies.json`, per-Floor `data/pools/enemy_encounters_floor*.json` pools, `Localization`, `PreRunUpgradeEffects`, and `BuiltInCombatDifficultyEffects`, and replace `NodeContentGenerator.deferredPlaceholder()` on `COMBAT` nodes with weighted floor enemy-encounter selection and `CombatSession` handoff (with graceful fallback/gating while Floors 2–7 remain unauthored).
- [x] Align `NonCombatEncounterModels.EncounterEffect` and `NonCombatEncounterPoolLoader` with the parameterized option effects authored in `tools/event-editor.html` (including `grant_reward_pool` with `pool`/`realm`/`quality`/`count`, specific reward grants, and `start_enemy_encounter_pool`), and add a runtime resolver that executes a chosen `EncounterOption`'s effects into an `EncounterResolution`.
- [x] Implement two-way in-progress run persistence (`RunSession` restoration from `InProgressRunRecord`, including deterministic RNG/map progression and extra run state such as revealed nodes, discarded rewards, occurred encounters, and Spirit growth) so `SaveDataStore` snapshots can power the Title Screen **"Continue Run"** flow.
- [x] Fix data and test drift across the repository: update broken ability references in `data/enemies.json` (`"double_2_attack"` → `"basic_2_double_attack"`, `"basic_fire"`/`"basic_wood"`/`"basic_metal"`/`"basic_water"` → `"<element>_1_basic"`), update `"add_health"` → `"add_max_hp"` and allow empty `effects` on capstone upgrade nodes (`"ascension"`) in `data/upgrades.json`, reconcile drifted `:engine:test`, `:engine:verifyDataLoading`, and `tools/event-editor.test.js` assertions with the updated `data/` files, and split multi-system tests so each test covers one system at a time.
- [ ] Add a headless end-to-end Floor 1 vertical-slice smoke test covering Pre-Run Setup, node resolution, combat, non-combat encounters, rewards, and save/restore.

**Exit:** All Java and JS test suites pass cleanly against live `data/` files, `EngineDataBootstrap` loads without missing-file warnings, and a seeded Floor 1 vertical-slice run (including save/restore) executes end-to-end headlessly so Phase 8 UI screens can bind directly to live engine sessions.

## Phase 8 — Build the libGDX graphical frontend prototype (Desktop)

**Prototype status (white-box, per `ui design.md`):** every screen below is playable end-to-end with labeled placeholder boxes on a dark theme, bound to live engine sessions. English + Chinese catalogs ship in `data/localization/`. Art, animation, audio, and packaging work moved to Phase 10. `gradle :desktop:uiTour` writes a screenshot walkthrough to `desktop/build/ui-tour/`.

- [X] Build the prototype rendering foundation: fixed `1920×1080` virtual resolution via `FitViewport`, incremental `gdx-freetype` CJK-capable fonts, a programmatic white-box Scene2D skin, and floating combat numbers / turn banners scaled by the animation-speed setting.
- [X] Integrate the localization service into player-visible UI and dialogue, add persistent language selection, and ensure layouts and fonts accommodate supported languages and text expansion.
- [X] Implement a reusable placeholder graphic renderer for unauthored icons, sprites, and backgrounds: a white box displaying the graphic's name as text, designed for drop-in replacement once final TextureAtlas art is added.
- [X] Set up disciplined Scene2D `Stage` / `InputMultiplexer` modal input isolation (so Reward, Breakthrough, Dialogue, Tooltip, and Pause overlays block clicks to the map/arena underneath) plus animation speed controls (1× / 2× / Fast Mode) and click-to-skip dialogue.
- [X] Implement prototype Title, Settings, Meta-Progression & Pre-Run Setup screens: Title Screen with a **"Continue Run"** entry point wired to `InProgressRunRecord`, persistent `settings.json` (window mode, resolution, volume sliders, animation speed, text speed, skip-all dialogue, language) stored alongside save data, a bottom-up one-screen Upgrade Tree with detail panel and Full Refund, Destiny display, Difficulty Modifier toggles, a 100-run + favorited Run History viewer with event timeline, and Wu Xing Spirit Root pentagon + Talent roll/lock UI.
- [X] Implement prototype Out-of-Combat Run screens: pannable left-to-right Floor DAG map with text-labeled nodes and reachability outlines, persistent Realm/HP/Info top bar, Cultivation/Breakthrough HUD, drag-to-reorder Loadout panel, visual-novel dialogue overlay (`speakerID` portraits, `speakerName`, instant text), Slay-the-Spire-style non-combat decision UI with outcome summary, and Reward / Breakthrough modals (including matching-type ability slot overwrite selection and hide/peek).
- [X] Implement the prototype Combat Arena screen: player + up to 10 enemy slots, Action Value turn-order timeline, 5-element Qi pool with auto-picked selected-Qi tray, fixed Active (2×4) / Passive (2×2) ability trays, targeting highlights with damage preview, status icons with keyword tooltips, live ability numbers, right-click inspect, keyboard shortcuts, and instant result application driven by Phase 6 presentation events.

**Exit:** The full game loop is playable in the white-box libGDX desktop client with zero rendering dependencies leaking into the headless core engine.

## Phase 9 — Polish and package the libGDX frontend

Art style, colors, fonts, and animation direction are deferred in `ui design.md`; ask the user about them before starting this phase.

- [ ] Build the final 2D asset and VFX foundation: central `AssetManager` with strict OpenGL resource `.dispose()` management, TextureAtlases replacing placeholder boxes, custom GLSL shaders (e.g., ink-wash / scroll / elemental aura styling), particle emitters (5-element Wu Xing Qi and hit effects), smooth tweening, bundled final fonts (e.g., `assets/fonts/ui.ttf`, or MSDF), and audio hooks wired to the existing volume settings.
- [ ] Polish meta screens: zoomable/pannable prerequisite Upgrade Tree (`ShapeDrawer` + Scene2D) if still wanted, and final art for Title, Settings, Pre-Run, Run History, and Run Summary.
- [ ] Polish Out-of-Combat Run screens: curved/ink map paths and node category icons, typewriter dialogue text honoring the text-speed setting (first click finishes the line), portraits, and event illustrations.
- [ ] Polish the Combat Arena: Qi draw animations and step-by-step animation playback of Phase 6 presentation events (attacks, hits, status application), combatant sprites, and status icons.
- [ ] Set up standalone desktop packaging (e.g., `jpackage` or Construo) producing a self-contained zipped folder with a native `.exe`, bundled JRE (no system Java required), and loose external `data/` files next to the `.exe`. Ensure save files and `logs/warnings.log` resolve to a writable location (next to the `.exe` or `%APPDATA%\Karmic`) rather than assuming a Gradle working directory, and document that unsigned `.exe` builds may show a Windows SmartScreen prompt unless code-signed.

**Exit:** The full game loop is playable in a polished, animated, self-contained libGDX desktop client.

## Phase 10 — Integrate, validate, and document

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
