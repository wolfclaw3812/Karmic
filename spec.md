# Feature: Card-Based Roguelite Core Engine & Meta-Progression

## 1. Overview & Goal
This specification defines the complete core game engine, combat resolution pipeline, run progression, and meta-progression systems for a card-based roguelite game. The architecture prioritizes deterministic, data-driven extensibility using external configuration files (`variables.json`, `abilities.json`, `talents.json`, and per-pool `.csv` files) and Strategy/Registry design patterns so new abilities, effects, statuses, talents, and upgrades can be added without altering core engine loops.

### Scope
- **In Scope:**
  - Global math, rounding, trigger recursion limits, and Strategy/Registry extensibility interfaces.
  - External data schemas (`variables.json`, `talents.json`, `abilities.json`, and reward pool `.csv` files).
  - Meta-progression currencies (Karma Points, Destiny Points), upgrade tree rules, post-tree Difficulty Modifiers, and pre-run Talent/Spirit Root rolling & locking.
  - Out-of-combat Floor DAG map generation (7 Floors), node resolution, Cultivation Points, Realm Breakthroughs (Realms 1–5), and fixed ability slot management.
  - Combat Action Value turn scheduler, turn start/end sequences, 3-zone Attack/Defend calculation, Qi resource pools, Spirit Weighting, and combat resolution (including immutable snapshots and presentation events for animation).
  - Desktop graphical frontend built with **libGDX (Java, LWJGL3)** in a dedicated phase after core combat is complete, delivering polished 2D visuals, animations, shaders, and particle VFX on top of the headless engine.
- **Out of Scope:**
  - Specific content authoring beyond reference test fixtures (e.g., full 50-row CSV tables or complete narrative event scripts).

---

## 2. Architecture & Data Touchpoints

### External Data Files
- `data/variables.json` — Game-wide numeric tuning constants and rules parameters (`"TODO"` placeholders for unspecified integer constants).
- `data/talents.json` — Definitions of run-start Talents composed of registered parameterized `RunStartEffect` primitives (schema in `data/schemas/talents.schema.json`).
- `tools/talent-editor.html` — Local browser editor for `data/talents.json` and localized Talent names (`talent.<id>.name` via `tools/locale-editor.js`). Reads `tools/run-start-effects.js` (generated from `BuiltInRunStartEffects` when the engine compiles) and optionally loads `data/abilities.json` for `grant_ability_reward` autocomplete and validation.
- `data/abilities.json` — Definitions of Active and Passive Abilities/Cards composed of registered `ImmediateEffect` and `LingeringEffect` primitives (with optional logical `icon` asset key).
- `tools/ability-editor.html` — Local browser editor for ability JSON and localized names. It attempts to load `data/abilities.json` on startup. Open that file from the toolbar to enable direct saving where supported; otherwise, saving downloads a new copy. The lingering-effect and status-effect dropdowns read `tools/lingering-effects.js` and `tools/status-effects.js`, which are generated from the engine registries when the engine compiles. Tests check both catalogs against the registries. Effect IDs still need to be registered in the engine.
- `HCI/EFFECTS.md` — Authoritative reference detailing all 17 combat lifecycle trigger events, owner-matching rules, event-relative targeting, inline hybrid lingering effects, per-effect bonus conditions, and built-in status/immediate effects.
- `data/enemies.json` — Definitions of enemy templates (`id`, `name`, `maxHp`, `speed`, `spiritRoots`, `baseQiDrawCount`, `activeAbilities`, `passiveAbilities`, optional data-driven `ai` profile, and optional logical `sprite` / `portrait` asset keys).
- `tools/enemy-editor.html` — Local browser editor for enemy JSON and localized names. It attempts to load `data/enemies.json` and the ability catalog from `data/abilities.json` on startup; both files can also be opened manually.
- `tools/locale-editor.js` — Shared local locale editing component required alongside both editor HTML files.
- `data/localization/<locale>.json` — UTF-8 locale catalogs shared by the two editors and game.
- `data/pools/pool_realm<1-5>_<low|medium|high|exceptional>.csv` — Standalone reward pool tables per Realm and quality tier.
- `data/pools/enemy_encounters_floor<1-7>.json` — Per-Floor enemy encounter pools containing weighted enemy encounter entries (where `weight = 0` is permitted to disable selection); Floor 1 currently holds draft weight-0 placeholder entries while full pool contents and separate encounter definitions remain in progress.
- `data/pools/encounters_floor<1-7>.json` — Per-Floor non-combat encounter pools containing weighted single-decision encounter entries (where `weight = 0` is permitted to disable selection); Floor 1 currently holds a draft weight-0 placeholder entry while full pool contents, encounter effects, and separate encounter definitions remain in progress.
- `logs/warnings.log` — Parser and data-validation diagnostics for external game data.

### Core Engine Modules & Registries (Strategy / Registry Pattern)
All registries are populated strictly at **application initialization**:
- `ImmediateEffectRegistry` — Synchronous ability effects (`Attack`, `Defend`, `ApplyStatus`, `RemoveStatus`, `EffectDamage`, `GainQi`, `DrawQi`, etc.).
- `LingeringEffectRegistry` — Event-subscribed effects and expiration rule evaluators (`Charges`, `Turns`, `CombatDuration`).
- `StatusEffectRegistry` — Stackable combat statuses supporting potency-scaling, duration-scaling, or hybrid behavior.
- `RunStartEffectRegistry` — Pre-run initialization primitives invoked by Talents.
- `UpgradeAndModifierRegistry` — Permanent Destiny Point tree upgrades and post-tree Difficulty Modifiers.

### Frontend & Graphic Rendering Architecture (libGDX Desktop)
- **Tech Stack:** **libGDX (Java, LWJGL3 desktop)** calling the headless engine directly in-process within a multi-module Gradle build (headless core engine module + libGDX desktop client module).
- **2D Graphics, Placeholders & VFX:** Uses `SpriteBatch`, TextureAtlases (via libGDX TexturePacker), particle emitters (for 5-element Wu Xing Qi and combat effects), custom GLSL shaders (e.g., ink-wash, scroll, and elemental aura aesthetics), smooth tweened transitions, and audio. Until final art is authored, placeholder graphics (icons, sprites, and backgrounds) render as a **white box with text displaying the graphic's name**.
- **UI, Scaling, Fonts & Input:** Design screens against a fixed virtual resolution (e.g., `1920×1080` via `ExtendViewport`/`FitViewport`) with **`gdx-freetype`** (or MSDF) fonts for crisp text at any scale. Uses Scene2D (paired with VisUI, TypingLabel, and ShapeDrawer as needed) with disciplined `Stage`/`InputMultiplexer` modal input isolation so overlays block clicks underneath. Supports animation speed controls (e.g., 1× / 2× / Fast Mode), click-to-skip dialogue, a Title Screen **"Continue Run"** entry point wired to `InProgressRunRecord`, and a separate `settings.json` (windowed/fullscreen, resolution, audio volume, animation speed) persisted alongside save data.
- **Asset & Memory Management:** Route textures, atlases, fonts, shaders, and audio through a central libGDX `AssetManager` with explicit `.dispose()` lifecycle handling to prevent native OpenGL memory leaks.
- **Strict Engine/UI Separation:** Core engine packages remain completely headless, deterministic, and free of libGDX imports. The combat engine exposes immutable state snapshots and an ordered presentation event stream (e.g., turn changes, Qi draws, ability casts, damage/block, status updates, lingering triggers) so the frontend can animate step-by-step without affecting deterministic resolution.
- **Packaging & External Data:** Standalone native desktop builds (such as a zipped Windows `.exe` folder) with a bundled JRE via `jpackage` or Construo so end users do not need Java installed. Keep `data/` as loose external files next to the `.exe` (not buried inside the JAR) so configs and pools remain editable without recompiling. Runtime paths for save files and `logs/warnings.log` must resolve to a writable location (next to the `.exe` for portable zip builds or in an OS user-data directory such as `%APPDATA%\Karmic`) rather than assuming a Gradle project working directory. Note that unsigned Windows executables may trigger a first-run Windows SmartScreen prompt unless code-signed.

### Localization Architecture
- Prepare the frontend for future languages by keeping gameplay identifiers and rules independent of displayed text. Resolve user-facing text through a central localization service instead of hard-coding English in the UI.
- Use stable, namespaced keys derived from content IDs, such as `enemy.1.name` and `ability.basic_attack.name`. Store translations in UTF-8 locale files, with English as the fallback. Existing English `name` fields in content JSON remain the initial English source during migration; do not make translated names gameplay identifiers.
- Localize complete messages with parameters and language-appropriate plural handling rather than assembling translated sentence fragments. Apply the same approach to UI labels, descriptions, dialogue, and other player-visible text.
- Translation validation must flag missing keys. If a translation is missing, display the English fallback; report missing English source text rather than silently hiding it.
- Design layouts for text expansion and select fonts with the glyph coverage needed by supported languages. Adding a language should primarily require translations and any necessary font assets, not changes to gameplay logic.

#### Locale catalog and API
- Locale catalogs are flat UTF-8 JSON objects in `data/localization/`, named by the canonical Java locale language tag, for example `en.json`, `fr.json`, or `fr-CA.json`. `en.json` is required; a missing requested-locale file is treated as an empty translation. The exact requested locale is used first and English second; `fr-CA` does not implicitly load `fr`.
- English names for loaded enemies, abilities, and talents come from their existing content `name` fields, not `en.json`. Build that source map with `Localization.contentNames(enemies, abilities, talents)` and pass it to `Localization.load(directory, locale, names, warningLog)`. Do not duplicate those keys in `en.json`; pass all content whose names the catalog translates when loading it. Other English messages belong in `en.json`.
- Use `Localization.enemyNameKey(id)`, `abilityNameKey(id)`, and `talentNameKey(id)` to generate name keys. Use `text(key)` for content names and messages without parameters; for a parameterized message use `format(key, arguments)` with named arguments. Content names are literal strings; other catalog values use ICU MessageFormat syntax. For example:

  ```json
  {
    "ui.items": "{count, plural, one {# item} other {# items}}"
  }
  ```

- `validateTranslations()` logs keys missing from the requested locale and translated keys without an English source. Lookup also logs missing translations and falls back to English; if English source text is missing, it logs a warning and returns the key. Invalid catalog JSON, duplicate keys, invalid ICU patterns, formatting failures, and warning-log I/O errors are surfaced. When a message falls back, it is formatted using English rules.
- To add a language, provide its locale JSON with the same keys, validate it against the loaded English sources, and provide appropriate fonts during frontend development. Language settings, rendering, and authored dialogue migration remain future work.

#### Editing localized content names
- Open either editor HTML file directly in a browser. Each attempts to load its project JSON files on startup, but browser restrictions may block local-file reads. If this happens, use the editor's **Open** controls to select the named files from `data/`. Opening a gameplay file with a writable handle enables direct saving where supported; otherwise save by downloading a copy.
- Use the gameplay file's **Reload** button to reread it without restarting the editor. The enemy editor also has a separate reload button for its ability catalog. Unsaved gameplay changes require confirmation; if the browser did not provide a reusable file handle, select the file again using **Open**.
- Keep `tools/locale-editor.js` beside both editor HTML files. Open the appropriate gameplay JSON, then use **Open locale JSON** to select an existing locale file or **New locale** to create an in-memory draft by language tag. Browsers require explicit file selection; the editors do not automatically read files from `data/localization/`.
- Edit the English name in the gameplay file and the translated name separately. Each locale file uses `ability.<id>.name` or `enemy.<id>.name`; a blank translation removes that key and falls back to English. `en.json` is not used for content-name translations. A regional English locale such as `en-US.json` may contain them.
- Save gameplay JSON and the locale separately. **Save locale** writes to a selected writable file when the browser supports it; otherwise download the locale JSON and place it in `data/localization/`. Downloaded drafts remain marked unsaved because the browser cannot confirm where they were stored. Other locale entries are preserved.
- ID changes do not move translations, and deleting an item does not remove its translations. The editors warn about old keys; review orphaned entries in each locale file manually. Duplicate or invalid IDs cannot be used to edit a translated name.

---

## 3. Data Models & Contracts

### 3.1 `variables.json` Contract
- Must store all global rules constants, including integer constants and decimal attack multipliers (`vulnerable_attack_multiplier`, `weak_attack_multiplier`, `ferocity_attack_multiplier`). Explicit values from this spec are pre-populated; omitted global integer constants are initialized as `"TODO"`.
- Per-entity stats (individual enemy HP/Speed, individual card costs) must **not** be stored here.

```json
{
  "max_nested_trigger_depth": 10,
  "max_enemies_per_combat": 10,
  "max_qi_per_element": 1024,
  "max_spirit_root": 1024,
  "min_spirit_root": "TODO",
  "max_status_stacks": 65535,
  "vulnerable_attack_multiplier": 1.4,
  "weak_attack_multiplier": 0.75,
  "ferocity_attack_multiplier": 1.1,
  "total_floors": 7,
  "min_columns_per_floor": 8,
  "max_columns_per_floor": 8,
  "min_nodes_per_column": 1,
  "max_nodes_per_column": 4,
  "min_node_connections": 1,
  "max_node_connections": 3,
  "node_category_weights": {
    "combat": 20,
    "bounty": 20,
    "encounter": 20,
    "recovery": 20
  },
  "talent_rarity_weights": {
    "common": 60,
    "uncommon": 25,
    "rare": 12,
    "legendary": 3
  },
  "base_talent_reroll_cost": "TODO",
  "base_root_reroll_cost": "TODO",
  "base_cultivation_points_per_node": "TODO",
  "base_karma_points_per_node": "TODO",
  "karma_points_on_victory": "TODO",
  "karma_points_on_defeat": "TODO",
  "realm_2_breakthrough_threshold": "TODO",
  "realm_3_breakthrough_threshold": "TODO",
  "realm_4_breakthrough_threshold": "TODO",
  "realm_5_breakthrough_threshold": "TODO",
  "realm_1_base_qi_drawn": "TODO",
  "realm_2_base_qi_drawn": "TODO",
  "realm_3_base_qi_drawn": "TODO",
  "realm_4_base_qi_drawn": "TODO",
  "realm_5_base_qi_drawn": "TODO",
  "player_starting_max_hp": "TODO",
  "player_starting_speed": "TODO"
}
```

### 3.2 Reward Pool CSV Schema & Parser Contract
- **Header:** `reward_id,base_drop_rate,metal_mod,wood_mod,water_mod,fire_mod,earth_mod`
- **Validation & Parsing:**
  1. Resolve columns strictly by header name (never positional index).
  2. Skip the header row, empty/whitespace-only lines, and malformed/invalid lines.
  3. Enforce per-file uniqueness of `reward_id` across valid rows within each `.csv` pool file (the same `reward_id` may appear in multiple pool files); invalid rows are skipped before duplicate checking.
  4. A shared `data/pools/pool_backup.csv` using the same CSV header provides the always-valid backup pool across all Realms.
  5. Non-ability rewards (such as extra Cultivation Points, run-permanent Maximum HP increases, and HP healing) are defined in `data/rewards.json` (schema in `data/schemas/rewards.schema.json`), validated at startup, and applied via `CatalogRewardClaimHandler`. CSV `reward_id` entries are cross-validated against loaded abilities and non-ability rewards during startup.
  6. When a reward quality (`Low`, `Medium`, `High`, `Exceptional`) is requested without a Realm, default to the player's current Realm.
  7. Negative values are valid only where the field's meaning permits them (for example, elemental reward modifiers); otherwise the containing value or content entry is invalid.

### 3.3 Configuration Parsing Warning Log
- Before parsing any external game data at startup, create or truncate `logs/warnings.log` so it contains only diagnostics from the current launch.
- Record every issue detected while parsing or validating external data, including skipped malformed CSV lines and invalid JSON sections. Include the source file, line or section when available, and a concise diagnostic.
- At startup, validate Talent and Ability definitions and their effect IDs. Keep invalid definitions/effect references in an invalid-content list; skip any Talent or Ability that references an invalid entry and write the issue to the warning log.
- Log both recoverable warnings and parsing/validation errors. Invalid content disables only the affected content; errors must still be surfaced to the relevant loader/caller, and logging must not turn a failed content load into a success.
- An invalid critical global configuration such as `variables.json` stops game startup and surfaces an error.
- If the warning log cannot be created or written, surface that failure explicitly rather than silently continuing.
- For non-finite numeric values, use a field's explicit maximum when defined; otherwise use `Integer.MAX_VALUE` (`2^31 - 1`). Replace the value with that maximum and log the correction.

### 3.5 Initial Talent and Ability JSON Contracts
- `talents.json` contains a `talents` array (minimum 3 distinct valid Talents). Each Talent entry has a front-facing `name`, unique `id`, `rarity` (`"common"`, `"uncommon"`, `"rare"`, or `"legendary"`, defaulting to `"common"` if omitted), optional non-empty `descriptionOverride` (replacing the description auto-generated from its effects), and an `effects` array of `RunStartEffect` invocations. Each entry in `effects` may be either a parameterized object `{ "id": "<registeredEffectId>", ...params }` (validated at startup via `RunStartEffectDefinition.validateParams`) or a bare registered effect ID string shorthand (`"<registeredEffectId>"`) for parameterless effects. Built-in `RunStartEffect` primitives in `BuiltInRunStartEffects` are `add_max_hp`, `add_speed`, `add_spirit_root` (`element` + `amount`), `add_all_spirit_roots`, `add_highest_spirit_root`, `add_lowest_spirit_root` (all allowing non-zero positive or negative trade-off amounts), `add_cultivation_points` (`amount >= 1`), `add_passive_slots` (`amount >= 1`, capped at 4 max passive slots across Realms `1..5`), `add_passive_ability` (`abilityId`, automatically equipped into a free passive slot or queued as a starting reward if full), and `grant_ability_reward` (`abilityId`, queued as sequential standalone 1-choice `RewardOffering`s on the Floor 1 start node). The starter catalog defines `sturdy_constitution` (`+5` starting Max HP), `balanced_affinity` (`+1` to all Spirit Roots), and `early_insight` (`+1` starting Cultivation Point), all at `"common"` rarity.
- `abilities.json` contains an `abilities` array. Each initial Ability entry has a front-facing `name`, unique `id`, `cost`, `type` (`ACTIVE` or `PASSIVE`), `targetingRules` (defaults to `["SELF"]` when omitted or empty), optional integer `realm`, optional `use_conditions` array (`"once_per_turn"`, `"once_per_combat"`, `"first_action_only"`; disallowed on `PASSIVE` abilities), and an `effects` array of effect invocations (`EffectInvocation[]`). Each entry in `effects` may be either a parameterized object `{ "id": "<registeredEffectId>", ...params }` (e.g., `{ "id": "attack", "amount": 3 }`, `{ "id": "apply_status", "statusId": "poison", "stacks": 2 }`) or a bare registered effect ID string shorthand (`"<registeredEffectId>"`) for parameterless effects. An optional non-empty `descriptionOverride` string may be provided to replace the auto-generated effect description when displayed.
- An effect object may specify `"targeting": "SELF"`, `"ALL_ENEMIES"`, or `"ALL_ALLIES"` to override the ability's resolved targets for that effect. Omission, including string shorthand, inherits the ability's targets. The override applies to all ability effects, including passive abilities; it does not change ability target selection or require a second selected target. The ability's own targeting rules still apply even if every effect has an override. Group overrides use the living participants when the effect resolves, and `ALL_ALLIES` includes the actor. Invalid override values invalidate the ability and are logged.
- For example, an enemy-targeted ability can use `"effects": [{"id":"attack","amount":3},{"id":"next_attack_damage","stacks":1,"targeting":"SELF"}]` to attack the selected enemy and grant the buff to its user.
- **Per-Effect Extensible Bonus Conditions:** Top-level `bonusEffects` blocks are not supported. Instead, any standard effect invocation may specify an optional bonus condition group (`bonusConditions`: `{ "combinator": "OR" | "AND", "conditions": [...] }`). If omitted or empty, the effect always activates. Conditions use an extensible typed model; built-in previous-ability conditions are `ID_EQUALS`, `ID_CONTAINS`, `ID_NOT_EQUALS`, and `ID_NOT_CONTAINS` (case-sensitive against stable ability IDs, all evaluating to `false` when no previous Active Ability exists in the current combat). Top-level effects on `PASSIVE` abilities cannot have bonus conditions, whereas child immediate effects inside an inline hybrid lingering effect may have bonus conditions (even when that hybrid lingering effect is applied by a `PASSIVE` ability). Every supplied condition must be valid; values are trimmed when loaded, and invalid definitions are skipped and logged.
- **Inline Hybrid Lingering Effects:** An effect invocation in `effects` may define an inline hybrid lingering effect specifying a `trigger` (any of the 17 `LifecycleEvent`s), initial `stacks`, `scaling` (`FIXED` or `PER_STACK`), a single `stackLoss` rule (`NONE`, `ON_TRIGGER`, `TURN_START`, `TURN_END`, or `ON_EVENT`, losing `amount` stacks or `ALL`), and a nested `effects` array of child immediate effects. Child immediate effects default to `SELF` (owner) and support `SELF`, `ALL_ENEMIES`, `ALL_ALLIES`, `RANDOM_ENEMY`, `EVENT_SOURCE`, and `EVENT_TARGET`, as well as optional per-effect bonus conditions. See `HCI/EFFECTS.md` for full trigger and targeting semantics.

```json
{
  "id": "attack",
  "amount": 2,
  "bonusConditions": {
    "combinator": "AND",
    "conditions": [
      { "type": "ID_CONTAINS", "value": "sword" },
      { "type": "ID_NOT_CONTAINS", "value": "basic" }
    ]
  }
}
```
- `cost` is an array of Qi cost terms (`QiCostTerm[]`, where an empty array `[]` represents `0` cost; `PASSIVE` abilities must have an empty `cost`). Each term has a positive integer `amount` (`>= 1`) and a `kind`:
  - `"ELEMENT"`: requires `amount` Qi of a specific `element` (`metal`, `wood`, `water`, `fire`, or `earth`).
  - `"SINGLE_ELEMENT"`: requires `amount` Qi all from a single chosen element. Multiple `"SINGLE_ELEMENT"` terms in the same ability cost must resolve to distinct elements from one another (e.g., `2` of one element and `1` of a different element), and optional `excludeElements` may forbid specific elements.
  - `"ANY"`: requires `amount` Qi of any element or combination of elements.
  - Terms compose freely to express a specific element (`2 Fire`), a specific combination (`1 Fire` + `1 Water`), a single unspecified element (`2` of one Qi), any combination (`3 Any`, or `1 Fire` + `1 Any`), or distinct unspecified elements (`2` of one Qi + `1` of a different Qi).
- The initial loaders validate these required fields and effect references. Additional JSON fields are permitted so the contracts can expand without making existing files invalid.
- Talent entries do not have a per-Talent cost in the initial contract; pre-run reroll costs are governed by the global variables.

### 3.6 Enemy & Non-Combat Encounter Pool Contracts
- Per-Floor enemy encounter pools (`data/pools/enemy_encounters_floor<1-7>.json`) and non-combat encounter pools (`data/pools/encounters_floor<1-7>.json`) select encounters by weighted encounter ID (`id`, `name`, `weight`). A non-negative `weight` is required; `weight = 0` is explicitly allowed for encounters that should never be rolled by normal weighted selection.
- Both encounter types share the same dialogue structure for optional `preDialogue` and `postDialogue` arrays (defaulting to empty; defeat-vs-victory trigger behavior for combat remains TBD):
  - `speakerID`: integer character/enemy template ID (`0` = player, `1..N` = enemy/character template ID, allowing off-screen characters to speak and keeping dialogue independent of `spawns` slot layout) or `null`/omitted for narrator. Portrait and default display name are resolved from `speakerID`.
  - `speakerName` (optional): display name override (e.g., `"???"` or an off-screen voice); when omitted or empty, the engine falls back to the default name for `speakerID`.
  - `text`: dialogue line text.
- **Enemy encounters** include `spawns`: a list of enemy spawns, each specifying a `slot` and an `enemyID` (enemy template ID). Runtime combat `entityId` (used on `Participant` for turn tie-breaking and combat identity) is **not** authored in encounter JSON; it is assigned by the engine at combat start (see Section 4.4), distinct from `enemyID`.
- **Non-combat encounters** replace `spawns` with a single `decision` (one decision per encounter):
  - `prompt`: decision prompt text.
  - `options`: array of choices, each with `id`, `label`, `effects` (registered effect IDs or parameterized effect objects), and optional choice-specific `outcomeDialogue` (using the same dialogue entry contract as `preDialogue`/`postDialogue`).
  - Built-in parameterized option effects inside `effects`:
    - `{ "id": "start_enemy_encounter", "enemyEncounterID": <positive int> }`: triggers a specific enemy encounter from the current floor's `enemy_encounters_floor<1-7>.json` pool (including `weight = 0` event-only entries).
    - `{ "id": "start_enemy_encounter_pool", "pool": "current_floor" | "enemy_encounters_floor<1-7>.json" }`: rolls a weighted (`weight > 0`) enemy encounter from the current floor or a specified floor pool, preserving `(floor, id)` identity.
    - `{ "id": "grant_reward", "rewardID": "<reward or ability ID>" }`: queues a 1-choice `AWAITING_REWARD_CLAIM` offering for that reward or ability (falling back to 1 choice from `pool_backup.csv` if `rewardID` is an already-owned Ability).
    - `{ "id": "grant_reward_pool", "realm": "current" | <1-5>, "quality": "LOW" | "MEDIUM" | "HIGH" | "EXCEPTIONAL", "count": <positive int, default 3> }` or `{ "id": "grant_reward_pool", "pool": "<pool_file.csv>", "count": <positive int, default 3> }`: queues a weighted reward pool offering of up to `count` choices (normalizing `pool_backup.csv`, `pool_realm<1-5>_<tier>.csv`, and `pool_<name>.csv` references and falling back to `pool_backup.csv` when no unowned positive-weight candidates exist).
  - **Single Combat Trigger & Effect Ordering Rules:**
    - Each option may contain **at most one** combat trigger total (`start_enemy_encounter` or `start_enemy_encounter_pool`).
    - Multiple reward effects on an option execute sequentially in `effects[]` order via a lazy reward queue (so claiming an Ability in an earlier offering updates owned-ability filtering before subsequent pools roll).
    - When an option includes a combat trigger, reward effects listed **before** the combat trigger are claimed before combat begins; reward effects listed **after** the combat trigger are awarded **only on combat victory**, queued **in addition to** (immediately after) the standard `MEDIUM` post-combat reward offering.
  - **Once-Per-Run Rule:** Every non-combat encounter (event) can occur at most once per run, scoped per floor pool file `(floor, id)`. An event is selected from the Floor's remaining non-occurred eligible events and marked as occurred only when the player actually enters an `Encounter` node, so unvisited `Encounter` nodes on skipped map branches never consume events.
- Pool membership/weights and encounter definitions are conceptually separate so the same encounter can be reused across floors or bosses with different weights (the draft entries in `data/pools/enemy_encounters_floor1.json` and `data/pools/encounters_floor1.json` currently inline these fields while the final catalog split is finalized).

### 3.4 Core Entity Interfaces

```typescript
export type Element = 'metal' | 'wood' | 'water' | 'fire' | 'earth';
export type QiCostTerm =
  | { kind: 'ELEMENT'; element: Element; amount: number }
  | { kind: 'SINGLE_ELEMENT'; amount: number; excludeElements?: Element[] }
  | { kind: 'ANY'; amount: number };
export type AbilityCost = QiCostTerm[]; // [] = 0 cost (required for PASSIVE abilities)
export type EffectInvocation =
  | string
  | { id: string; [param: string]: string | number | boolean };
export type TargetingRule =
  | 'SELF'
  | 'TARGET_ENEMY'
  | 'TARGET_ALLY'
  | 'ALL_ENEMIES'
  | 'ALL_ALLIES';

export type LifecycleEvent =
  | 'ON_COMBAT_START'
  | 'ON_TURN_START'
  | 'ON_TURN_END'
  | 'ON_ABILITY_ACTIVATED'
  | 'ON_ABILITY_RESOLVED'
  | 'ON_BEFORE_ATTACK_CALC'
  | 'ON_BEFORE_DEFEND_CALC'
  | 'ON_DAMAGE_DEALT'
  | 'ON_DAMAGE_TAKEN'
  | 'ON_DAMAGE_TAKEN_BLOCK'
  | 'ON_HEALED'
  | 'ON_BLOCK_GAINED'
  | 'ON_STATUS_APPLIED'
  | 'ON_QI_GAINED'
  | 'ON_QI_DRAWN'
  | 'ON_PARTICIPANT_DEFEATED'
  | 'ON_ANY_PARTICIPANT_DEFEATED'
  | string; // Extensible

export interface ModifierZones {
  baseAdd: number;   // default 0 (combines additively)
  baseMult: number;  // default 1 (combines multiplicatively)
  bonusAdd: number;  // default 0 (combines additively)
  bonusMult: number; // default 1 (combines multiplicatively)
  finalMult: number; // default 1 (combines multiplicatively)
  finalAdd: number;  // default 0 (combines additively)
}

export interface RealmSlotConfig {
  realm: 1 | 2 | 3 | 4 | 5;
  activeSlots: number;  // [2, 4, 6, 8, 8]
  passiveSlots: number; // [0, 1, 2, 3, 4]
}
```

---

## 4. Functional Requirements & Edge Cases

### 4.1 Global Math, Precision & Trigger Loop Guard
1. **Precision & Rounding:** Retain full floating-point precision across all intermediate calculation steps. Apply rounding only at final resolution. When a rule requires an integer but does not specify rounding, round down; a specific rule may explicitly specify `Math.ceil()` (such as Action Value `ticksNeeded`).
2. **Terminology:** `Card` and `Ability` are synonymous. Abilities live in fixed player slots and are never drawn from a combat deck.
3. **Nested Trigger Depth:** Recursive lingering effect chains terminate at `max_nested_trigger_depth` (`10` activations). The initial activation counts as depth `1`; every lingering effect activation caused by another effect, including an effect applying itself, increments the depth.
4. **Single-Activation & Self-Trigger Guard:** A discrete action is one participant action or one of the explicit turn-start/turn-end triggers. One ability activation includes all resulting events. Each separate lingering effect instance can activate at most once within that action and cannot trigger itself. If an activation is cancelled by this guard, it does not decrement remaining charges.
5. **Rule Precedence:** Specific interaction rules override conflicting global trigger rules; non-conflicting specific and global rules apply together.
6. **Non-Finite Numeric Values:** Replace a detected non-finite numeric value with its field's explicit maximum, or `Integer.MAX_VALUE` (`2^31 - 1`) when no field-specific maximum is defined, and record the correction in `logs/warnings.log`. Negative values are valid only where the field's meaning permits them; otherwise the containing value or content entry is invalid.

### 4.2 Meta-Progression & Pre-Run Initialization
1. **Currencies:** Earning `1` Karma Point simultaneously grants `1` Destiny Point. Run outcomes configure Karma rewards; Destiny Points are derived one-to-one and are not configured independently. Karma Points are spent permanently on pre-run rerolls; Destiny Points are spent in the permanent upgrade tree.
2. **Upgrade Tree & Full Refund:**
   - Single-rank nodes in a prerequisite tree; already-purchased nodes cannot be repurchased.
   - Outside a run, the player can perform a free, penalty-free full refund restoring 100% of spent Destiny Points.
3. **Difficulty Modifiers:**
   - Unlocking all nodes in the Destiny Point tree permanently unlocks optional `0`-cost Difficulty Modifiers (which remain unlocked even if the upgrade tree is later refunded). If the tree has no nodes, modifiers unlock immediately.
   - Multiple modifiers can be active simultaneously, increasing run difficulty and Karma Point rewards.
   - The modifier catalog and exact modifier effects are intentionally unresolved; stop and ask before implementing modifier content or effect values.
4. **Pre-Run Initialization Order (Before Floor 1, Node 1):**
   1. Initialize base player stats and Realm 1 defaults (`2` Active slots, `0` Passive slots).
   2. Execute the 3 active **Talents** via `RunStartEffectRegistry`.
   3. Execute active **Permanent Upgrades**.
5. **Spirit Root Rolling & Locking:**
   - Roll 5 independent integers in `[min_spirit_root, max_spirit_root]`.
   - Values `<= Math.floor(max_spirit_root / 2)` have selection weight `2`; values `> Math.floor(max_spirit_root / 2)` have weight `1`.
   - Player may lock `0..4` roots before rerolling (reroll disabled if all 5 are locked).
   - Cost: `rootRerollCost = Math.floor(baseRootRerollCost * (1 + 0.5 * lockedRootCount))`.
6. **Talent Rolling & Locking:**
   - Roll 3 mutually distinct talents (sampled without replacement) from `talents.json`, weighted by each Talent's rarity tier using `talent_rarity_weights` (`common`, `uncommon`, `rare`, `legendary`) from `variables.json` (each slot rolls an available positive-weight rarity tier proportional to its weight, then selects uniformly among remaining Talents of that tier, falling back to uniform selection if no positive-weight tiers remain).
   - The talent content pool is assumed to always contain at least 3 distinct valid talents.
   - Player may lock `0..2` talents before rerolling (reroll disabled if all 3 are locked). Unlocked slots are re-sampled without duplicating locked or newly rolled talents.
   - Cost: `talentRerollCost = baseTalentRerollCost * (2 ** lockedTalentCount)`.
   - Rerolls are blocked if the player lacks sufficient Karma Points; reroll base costs do not inflate with repeated rerolls.
7. **Persistent Data:** Persist permanent upgrade ownership, Karma Points, and Destiny Points using a flexible save-data format appropriate to the project. Persist in-progress run details. Retain the 100 most recent non-favorited completed runs, including at minimum the game seed, abilities, talents, final/current and maximum health, and names of nodes entered. Favorited runs retain their data and do not count toward the 100-run limit.

### 4.3 Out-of-Combat Map, Nodes, Realms & Ability Slots
1. **Deterministic Seeded DAG Map:**
   - All RNG calls use a single `Game Seed`.
   - A run spans **7 sequential Floors** (`1..7`). Each Floor is a left-to-right DAG with `1` starting node (connected to all column-1 nodes), exactly `8` intermediate columns for now (minimum and maximum are configurable in `variables.json`), each containing `1..4` nodes, and `1` ending node (connected from all nodes in the final intermediate column).
   - Each intermediate node connects forward to `1..3` nodes in the next column; backward and same-column edges are forbidden.
   - Every node must be reachable from the starting node and must be able to reach the ending node. Every non-start node has at least one incoming edge, and every non-end node has at least one outgoing edge. The generator must produce a valid layout; if a generated layout cannot satisfy these rules, adjust the layout algorithmically.
   - Node categories (`Combat`, `Bounty`, `Encounter`, `Recovery`) are visible on map generation; exact node contents are generated with the Floor and revealed upon node entry.
   - **Per-Floor Event Node Cap:** A Floor may not generate more `Encounter` (event) nodes than it has possible events (`weight > 0` and not yet occurred in the current run for that Floor; `0` when the Floor's event pool has no eligible entries). When initial weighted category sampling produces more `Encounter` nodes than that Floor's possible event count, the excess `Encounter` nodes are selected uniformly at random across the Floor and re-rolled using the remaining non-`Encounter` category weights.
   - Initial category weights are `20` for each category, configured in `variables.json`.
2. **Node Resolution & Action Gating:**
   - Every completed node awards Cultivation Points and Karma Points (configured in `variables.json`); the matching Destiny Points are granted automatically.
   - Reward resolution order is automatic currency awards, reward choices, player claim, then node completion.
   - Free management actions (e.g., triggering a Breakthrough) are **blocked** while resolving a node or between receiving and claiming rewards; they unlock only after the current node is fully resolved and claimed.
   - **Combat:** Mandatory victory against an encounter selected from that Floor's enemy encounter pool; grants up to 3 choices from the current Realm's `Medium` reward pool.
   - **Bounty:** Grants up to 3 choices from the current Realm's `Low` reward pool.
   - For both reward types, the number offered is `min(valid eligible rewards, 3)`, sampled without replacement. If no valid rewards are available, use a backup pool containing only always-valid rewards. If all eligible rewards have zero final weight, use the backup pool. The backup pool's contents and data contract are intentionally unresolved; stop and ask before implementing it.
   - **Encounter:** Resolves an event selected from that Floor's encounter pool; all non-lethal outcomes complete the node. Encounter pools, selection weights, contents, rewards, and effects are intentionally unresolved; stop and ask before implementing them.
   - **Recovery:** Heals `currentHP = Math.min(maxHP, currentHP + Math.floor(maxHP * 0.5))` (subject to Difficulty Modifiers).
3. **Reward Pool Selection Math:**
   - `finalWeight = Math.max(0, base_drop_rate + sum(element_mod * SpiritRoot_element))`.
   - **Zero-Weight Fallback:** If every eligible reward in the pool has `finalWeight === 0`, use the always-valid backup reward pool.
   - Duplicates cannot appear in the same offering, and cards already owned by the player are excluded from offerings.
   - Exceptional reward pools are offered on Realm Breakthrough (see below). High reward pool usage is intentionally unresolved; stop and ask before implementing it.
4. **Spirit Roots, Cultivation & Breakthroughs:**
   - Spirit Roots clamp to `[0, 1024]` and immediately update subsequent Qi draws and reward weights.
   - Cultivation thresholds are cumulative; Cultivation Points never reset upon Breakthrough. At run end (regardless of Realm), total cumulative Cultivation converts to Karma Points using `Math.floor(Math.cbrt(totalCultivation))` (and grants matching 1:1 Destiny Points).
   - When `cultivationPoints >= nextRealmThreshold` (outside active node resolution), the player may trigger one or multiple sequential Breakthroughs up to Realm 5:
     1. Increment `Realm += 1` (unlocking higher Realm reward pools).
     2. Update HP: `newMaxHP = oldMaxHP * 2`, then `currentHP = Math.min(newMaxHP, currentHP + Math.floor(newMaxHP * 0.5))`.
     3. Update slot capacities per `RealmSlotConfig` (`[2/0, 4/1, 6/2, 8/3, 8/4]`).
     4. After the Breakthrough state changes are complete, trigger any active Breakthrough effects on the player.
     5. Offer up to 3 choices (1-in-3) from the new Realm's `Exceptional` reward pool (same selection math and backup-pool fallback as node rewards). If a Breakthrough effect already opened a reward offering, this offering follows it. Further Breakthroughs are blocked until it is claimed or declined.
5. **Ability Slot Management:**
   - The player may decline an ability offer; declined or otherwise unaccepted abilities are permanently discarded.
   - When accepting a new ability, the player may overwrite any existing ability of the matching type (Active or Passive), even if empty slots exist.
   - Players cannot voluntarily unequip or delete slotted abilities, but may freely reorder equipped abilities at any time (including mid-combat).
   - Each ability stores one or more targeting rules from `SELF`, `TARGET_ENEMY`, `TARGET_ALLY`, `ALL_ENEMIES`, and `ALL_ALLIES`. No other targeting rules exist.
6. **Run Win/Loss & Enemy AI:**
   - **Victory:** Complete the ending node of Floor 7.
   - **Defeat:** `currentHP <= 0` without a revive effect, voluntary abandonment, or an Encounter instant-defeat (sets `currentHP = 0` bypassing revives). Both Victory and Defeat award their configured Karma Points and the corresponding one-to-one Destiny Points.
   - **Enemy AI:** Enemies use the same Qi and Spirit Weighting rules as the player and support an optional data-driven `"ai"` profile in `data/enemies.json`:
     - Empty or omitted `"ai"` falls back to baseline random selection of affordable, legal abilities until none remain usable.
     - Named states (`initialState`, `states`) with `TURN_START`, `AFTER_ACTION` (including optional `afterAbility`), and `TURN_END` transitions support multi-turn patterns and boss phases.
     - Within each state, `mode` (`RANDOM`, `PRIORITY`, `WEIGHTED`) evaluates single-ability rules (`ability`) and 2+ card combo sequences (`combo`) with upfront combined-Qi checks (plus optional `requireFullQiUpfront: false` for generator→spender combos and `reserveQi: true` to bank Qi for higher-priority moves).
     - Rules and transitions support declarative `when` conditions (self/target HP thresholds, status stacks, missing statuses, negative statuses, block, actor turn number, living allies, per-turn/per-combat usage caps, cooldowns, and `maxConsecutive`) and targeting policies (`RANDOM`, `PLAYER`, `LOWEST_HP`, `HIGHEST_HP`, `SELF`), with all random choices routed through `GameRandom`.

### 4.4 Combat Resolution, Turn Gauge & Qi System
1. **Participants, Slots & Runtime Entity IDs:**
   - `1` player vs. `1..10` enemies (`max_enemies_per_combat = 10`).
   - `slot` (combat position) and `entityId` (unique runtime identity) are tracked separately.
   - At combat start, the engine assigns `entityId = 0` to the player and assigns `entityId = 1, 2, 3, ...` to initial enemy spawns in ascending `slot` order (matching slot order for initial Ready-Actor Order tie-breaking).
   - Any mid-combat summons, reinforcements, or allies receive the next unused monotonically increasing `entityId` (`nextEntityId++`) so IDs never collide when a vacated slot is reused or allies are present (`TARGET_ALLY` / `ALL_ALLIES`). Summoned player-side allies act under the same baseline AI rules as enemies.
   - Encounters may include optional `preDialogue` and `postDialogue` hooks around combat resolution.
2. **Action Value / Time Gauge Turns:**
   - Each participant starts combat with `accumulatedSpeed = 0`.
   - `threshold = Math.max(...activeParticipants.map(p => p.speed))`.
   - **Ready actors:** Process any actor with `accumulatedSpeed >= threshold` before advancing time. If Speed changes put an actor at or above the recalculated threshold, queue that actor to act next. A zero or negative `ticksNeeded` means the actor is ready; do not advance time by a non-positive amount.
   - **Zero-Speed Rule:** Participants with `speed <= 0` gain `0` gauge and cannot act unless already at `accumulatedSpeed >= threshold` while `threshold > 0`. If `threshold <= 0` (all active participants have `speed <= 0`), skip readiness checks and immediately end combat as a player loss.
   - **Direct Time-Jump Advancement:**
     1. For each participant with `speed > 0`, compute `ticksNeeded = Math.ceil((threshold - accumulatedSpeed) / speed)` (`Math.ceil` overrides global floor rounding).
     2. After handling ready actors, `minTicks = Math.min(...ticksNeeded)` over participants with positive Speed.
     3. For every participant, `accumulatedSpeed += minTicks * Math.max(0, speed)`.
     4. Actors with `accumulatedSpeed >= threshold` take turns, subtracting `threshold` from `accumulatedSpeed` upon acting (allowing consecutive turns if overflow remains `>= threshold`).
   - **Ready-Actor Order:** (1) Highest `accumulatedSpeed` -> (2) Highest current `speed` -> (3) Player character -> (4) Lowest numeric entity ID.
   - **Mid-Combat Speed Changes:** Immediately recalculate `threshold` and `ticksNeeded` while preserving existing `accumulatedSpeed`. The scheduler alone advances the gauge; turn-end processing returns control to it.
3. **Turn Start Sequence (Strict Order):**
   1. Trigger positive Status Effects (chronological order of application).
   2. Trigger negative Status Effects, e.g., Poison (chronological order of application).
   3. Decay Block above current HP: if `block > currentHp`, halve the excess (`block = currentHp + Math.floor((block - currentHp) * 0.5)`, unless modified by an active effect); Block at or below `currentHp` does not decay.
   4. Draw Qi based on Spirit Weighting.
   5. Trigger `ON_TURN_START` Lingering Effects.
   - Update lingering-effect durations/charges immediately after each effect resolves. Status durations decrease after their trigger. If the participant is defeated mid-sequence, abort remaining steps immediately.
4. **Turn End Sequence (Strict Order):**
   1. Discard unspent Qi (except elements preserved by active lingering effects).
   2. Decay turn-end Status Effect stacks (e.g., Vulnerable `-1` stack).
   3. Trigger `ON_TURN_END` Lingering Effects and update their turn durations.
   4. Return control to the Action Value scheduler, which advances the gauge as needed to select the next actor.
5. **Abilities & Immediate Effects:**
   - **Active Abilities:** Manually activated during owner's turn by paying their Qi cost; repeatable in the same turn unless restricted (e.g., once per turn, once per combat, first action only).
   - **Passive Abilities:** Auto-activate at `ON_COMBAT_START` for `0` cost (`cost: []`).
   - If combat ends during an ability, its remaining normal and bonus effects do not run.
   - **Per-Effect Bonus Conditions:** Each combatant separately tracks the ID of their last successfully activated Active Ability, initially absent for each new combat. The value persists across turns until that combatant successfully activates another Active Ability; other combatants' actions, Passive Abilities, and failed activations do not change it. For each effect in `effects` (in order), evaluate its optional `bonusConditions` immediately before that effect executes; if empty/omitted or satisfied (combining conditions via `OR` or `AND`), execute the effect, otherwise skip it. All previous-ability conditions (including negative conditions `ID_NOT_EQUALS` and `ID_NOT_CONTAINS`) evaluate to `false` when no previous Active Ability exists in the current combat. An ability may consist entirely of conditional effects.
   - **Qi Cost Forms & Payment:** An ability's `cost` is a list of Qi cost terms (`ELEMENT`, `SINGLE_ELEMENT`, and/or `ANY`), supporting a specific type of Qi, a specific combination of Qi (e.g., `1 Fire` + `1 Water`), any amount of a single type of Qi, any combination of Qi (e.g., `1 Fire` + `1 Any`), or distinct single-element groups (e.g., `2` of one Qi + `1` of a different Qi). An ability is affordable if and only if the participant's current Qi pools admit a valid assignment satisfying all terms simultaneously without exceeding any pool's stored Qi. For flexible terms (`SINGLE_ELEMENT`, `ANY`), the player chooses which stored Qi to spend upon activation (and baseline Enemy AI selects any valid payment).
   - **Attack:** Defaults to enemy target; deals modified damage absorbed by Block before HP.
   - **Defend:** Defaults to self target; grants modified Block. Block absorbs `Attack` and `Effect Damage`, but does **not** absorb Status Effect damage or direct HP-change effects.
   - **Status Effects:** Each status is explicitly marked `POSITIVE` or `NEGATIVE` and is capped at `65535` (`2^16 - 1`) stacks. Supports potency-scaling (`Poison`: `1` HP Status damage per stack at turn start, no decay; `Strength`: `+1` `baseAdd` outgoing Attack damage per stack, always `>= 0`, no decay), duration-scaling (`Vulnerable`: `finalMult` multiplied by `vulnerable_attack_multiplier` from `variables.json` while `stacks > 0`, `-1` stack at turn end; `Weak`: outgoing Attack `finalMult` multiplied by `weak_attack_multiplier` from `variables.json` while `stacks > 0`, multiplicative with Vulnerable, `-1` stack at turn end), or both. Vulnerable and Weak decay by `1` at the end of the owner's turn (including the turn applied) and do not affect Effect Damage or Direct HP changes. Status damage bypasses Block, triggers `ON_DAMAGE_TAKEN` only (not `ON_DAMAGE_DEALT`), and status duration decreases after the status triggers.
   - **Transfer Random Debuff (`transfer_random_debuff`):** Immediate effect with optional `stacks` (default `1`). Repeats `stacks` times: chooses a random active `NEGATIVE` Status Effect on the source target (lingering effects have no polarity and are excluded), removes `1` stack from the source target, and applies `1` stack to an opposing-side recipient (if the card targeted an enemy and this effect's target is `SELF`, uses the card's chosen enemy target if alive; otherwise picks a random living combatant on the opposing side). No-op if the source has no negative statuses or no living opponent exists; triggers `ON_STATUS_APPLIED` on the recipient.
   - For Attack and Effect Damage, `ON_DAMAGE_TAKEN_BLOCK` reports positive incoming damage before Block absorption; `ON_DAMAGE_TAKEN` reports positive damage reaching HP after Block absorption. Zero amounts do not trigger their corresponding event. Resolve lethal damage, then a revive if available, then defeat if the participant remains at zero HP.
   - **Effect Damage:** Unmodified flat damage (bypasses all modifier zones and Vulnerable), absorbed by Block first.
6. **3-Zone Attack & Defend Formula:**
   $$\text{finalValue} = \max\Big(0, \Big\lfloor (((( \text{base} + \text{baseAdd} ) \times \text{baseMult} ) + \text{bonusAdd} ) \times \text{bonusMult} ) \times \text{finalMult} + \text{finalAdd} \Big\rfloor \Big)$$
   - For multi-target abilities (`ALL_ENEMIES` / `ALL_ALLIES`), `ON_BEFORE_ATTACK_CALC` and `ON_BEFORE_DEFEND_CALC` modifiers evaluate for every target in the AoE.
7. **Lingering Effect Lifecycle:**
   - Defined by `triggerEvent`, optional `conditions` (if false, no activation and no charge consumed), `stacking` magnitude scaling, and `expirationRules` (`Charges`, `Turns`, or `CombatDuration`; if any rule is satisfied, the effect terminates). Turn-based lingering effects expire after their turn-end triggers.
   - Multiple applications of the same lingering effect increase its stacks (for inline hybrid lingering effects, re-applying an identical definition merges stacks); all lingering effects purge at combat end unless specified otherwise. Lingering effects have no positive/negative polarity.
   - Inline hybrid lingering effects bind to any of the 17 lifecycle events (firing when the owner matches the event's owner rule, or for all active participants on `ON_COMBAT_START` and `ON_ANY_PARTICIPANT_DEFEATED`), scale child immediate effects as `FIXED` or `PER_STACK` (evaluated before `ON_TRIGGER` stack loss), apply a single `stackLoss` rule (`NONE`, `ON_TRIGGER`, `TURN_START`, `TURN_END`, or `ON_EVENT`), and support child targeting (`SELF`, `ALL_ENEMIES`, `ALL_ALLIES`, `RANDOM_ENEMY`, `EVENT_SOURCE`, `EVENT_TARGET`, defaulting to `SELF`) and child per-effect bonus conditions.
   - `next_attack_damage` adds 1 **`baseAdd`** damage per stack to each outgoing Attack (so it is scaled by multipliers such as Vulnerable and Weak). At the end of an ability that directly performs an Attack, consume the stacks present for its last direct Attack; stacks added after that Attack persist. Stacks added between hits affect subsequent hits and are consumed if another direct Attack follows. Eligible stacks remain effective across all hits and targets until ability resolution; non-Attack abilities and other participants' actions do not consume them. Attacks independently caused by lingering triggers do not consume the effect.
   - `next_heal_damage` triggers on `ON_HEALED` for its owner (including overheals at full HP). On trigger, if at least one living enemy exists on the opposite side, it consumes `1` stack and deals Effect damage equal to the attempted heal amount to a random living enemy.
   - `ferocity` multiplies outgoing Attack damage in the `bonusMult` zone additively per stack (`1 + (ferocity_attack_multiplier - 1) * stacks`, where `ferocity_attack_multiplier` defaults to `1.1` in `variables.json`). It does not affect Effect Damage or Direct HP changes. At the end of an ability that directly performs an Attack while `ferocity` is active, it consumes `1` stack.
   - `sharpness` adds `+1` per stack (unbounded stacking) to the `bonusAdd` zone of the next singular outgoing Attack and expires immediately after that single attack (so only the first hit of a multi-hit card benefits). It does not decay on turn end and only expires on attack (or at combat end).
8. **Qi Pools & Spirit Weighting:**
   - Five pools (`metal`, `wood`, `water`, `fire`, `earth`), each independently capped at `1024` (overflow on `Gain Qi` triggers `ON_QI_GAINED` once with the attempted amount, without increasing stored Qi above `1024`; the per-effect activation guard prevents recursive reactivation in the same chain).
   - `Gain Qi` grants fixed element/amount; `Draw Qi` samples `N` units sequentially (`N` from `variables.json` by Realm + lingering modifiers), firing `ON_QI_DRAWN` plus `ON_QI_GAINED` for each drawn element where stored Qi was below the `1024` limit.
   - Spirit Weighting (`W_metal..W_earth`, non-negative integers combining Spirit Roots + lingering modifiers, without mutating Spirit Roots) is computed once at the start of a draw batch and held constant across all draws in that batch.
   - Probability for element $E$: $P(E) = W_E / \sum W_i$. If all five weights equal `0`, use uniform `20%` (`1/1/1/1/1`) for that draw; if a single element is `0` while others are `> 0`, its probability is `0%`.
9. **Combat Victory & Defeat:**
   - Player loses when `currentHP === 0` without a revive effect, or when all active participants have `speed <= 0` and no participant is already ready to act under the Action Value scheduler rules.
   - Player wins when all enemies reach `0` HP or via an explicit lingering effect win condition.

---

## 5. Acceptance Criteria (Definition of Done)

- [ ] **Given** a 3-zone calculation with `base = 5`, `baseAdd = 2`, `baseMult = 1.5`, `bonusAdd = 1`, `bonusMult = 1.2`, `finalMult = 1.4` (Vulnerable), and `finalAdd = 0`, **when** resolved, **then** intermediate floats (`10.5 -> 11.5 -> 13.8 -> 19.32`) are preserved and `Math.floor` produces `19` only at the final step.
- [ ] **Given** a lingering effect that triggers on `ON_DAMAGE_DEALT` and deals damage, **when** an attack lands, **then** the self-trigger guard silently cancels the recursive self-activation without consuming a charge, and any cross-effect chain terminates strictly at depth `10`.
- [ ] **Given** combatants with Speed `10`, `50`, and `100`, **when** the Action Value direct time-jump runs across `10` ticks, **then** Speed `100` acts `10` times, Speed `50` acts `5` times, Speed `10` acts `1` time, and simultaneous ties resolve in order `Speed 100 -> Speed 50 -> Speed 10`.
- [ ] **Given** a participant with `Speed = 0` alongside an active actor with `Speed = 50`, **when** the turn gauge advances, **then** the `Speed = 0` unit gains `0` gauge and acts only if already ready; if all units have `Speed <= 0` (`threshold <= 0`), readiness is skipped and combat immediately ends in player defeat.
- [ ] **Given** multiple ready actors, **when** the scheduler chooses the next actor, **then** it orders them by accumulated gauge descending, Speed descending, player priority, and entity ID ascending; it processes ready actors before advancing time.
- [ ] **Given** a participant at turn start with `50` HP, `57` Block, `3` stacks of Poison, and an `ON_TURN_START` lingering effect, **when** turn upkeep executes, **then** Poison deals `3` HP damage bypassing Block (`ON_DAMAGE_TAKEN` fired, `ON_DAMAGE_DEALT` not fired, HP becomes `47`), excess Block above current HP (`10`) halves so Block becomes `52`, Qi is drawn, and `ON_TURN_START` lingering effects execute in that exact sequence.
- [ ] **Given** a combatant successfully activates `basic_attack`, **when** they later activate an ability whose effects include `basic_attack` per-effect bonus conditions, including on a later turn, **then** each effect resolves in its listed order when its conditions are satisfied; other combatants' actions, passive activations, and failed activations do not break the match.
- [ ] **Given** a combatant has no previous Active Ability in a new combat or last successfully activated a different ability, **when** they activate an ability with per-effect previous-ability conditions (including negative conditions `ID_NOT_EQUALS` / `ID_NOT_CONTAINS`), **then** those conditional effects do not run when there is no previous ability; a successful activation becomes that combatant's new previous ability.
- [ ] **Given** multiple per-effect conditions combined with `OR` or `AND`, **when** evaluated immediately before the effect executes, **then** `OR` triggers if any condition matches and `AND` triggers only if all match; matching is case-sensitive.
- [ ] **Given** an ability that targets an enemy and applies a self-targeted effect, **when** it resolves, **then** the effect applies to the user while effects without overrides use the selected enemy.
- [ ] **Given** an Attack ability that grants `next_attack_damage`, **when** stacks are granted before an Attack they boost that and later hits and are consumed at resolution; stacks granted after the last Attack remain for a later ability.
- [ ] **Given** `max_spirit_root = 100`, **when** Spirit Roots are rolled pre-run, **then** values `0..50` are sampled at twice the frequency of values `51..100`, and locking `2` Talents multiplies `baseTalentRerollCost` by `4` (`2^2`).
- [ ] **Given** a CSV reward pool where all eligible rows compute `finalWeight <= 0` after applying negative element modifiers, **when** generating a reward offering, **then** the always-valid backup pool is used, no duplicate rewards or already-owned cards appear, and the number offered is at most `3`.
- [ ] **Given** a player in Realm 1 with `100` max HP, `1` current HP, and sufficient Cultivation Points, **when** triggering a Breakthrough after completing a node, **then** Realm becomes `2`, `maxHP` becomes `200`, `currentHP` heals to `101`, slots update to `4` Active / `1` Passive, and cumulative Cultivation Points remain unspent.
- [ ] **Given** external data contains parser or validation issues, **when** the game starts, **then** each issue is written to `logs/warnings.log` with its source and location where available; the log is cleared before parsing on the next startup, and fatal errors are still surfaced.
- [ ] **Given** an invalid data file, **when** it is loaded, **then** only the affected content is disabled and unrelated content can still load.
- [ ] **Given** `variables.json` is invalid, **when** startup validates configuration, **then** the game stops and surfaces an error.
- [ ] **Given** a Talent or Ability references an invalid definition or unknown effect ID, **when** startup validates content, **then** that content is skipped and the issue is added to the warning log.
- [ ] **Given** a numeric value is non-finite, **when** it is validated, **then** it is replaced by the applicable configured/domain maximum and the correction is logged.
- [ ] **Given** more than 100 non-favorited completed runs are stored, **when** the next run is completed, **then** only the 100 most recent non-favorited runs are retained while favorited runs remain stored separately.
- [ ] **Given** a translated name for a content ID, **when** the UI displays it in that language, **then** the translated name appears without changing the content ID or gameplay behavior.
- [ ] **Given** a missing translation, **when** the UI displays that text, **then** the English fallback appears and translation validation flags the missing key; missing English source text is reported.

---

## 6. Open Questions & `[TBD]` Placeholders
**Implementation hold rule:** Items below are intentionally deferred. When implementation reaches one, stop before choosing behavior or adding the affected implementation, alert the user, and wait for a decision. Do not invent defaults.

1. **Manual numeric tuning:** Leave `"TODO"` values in `variables.json` unchanged for the user to fill in manually. Pause before implementing behavior that depends on an unset value. we will discuss this further when it is time to implement, or if the user asks.
2. **Enemy encounter pool contents and scaling:** The high-level contract is agreed (weighted encounter IDs with `weight = 0` permitted, `spawns` with `slot` + `enemyID`, optional `preDialogue`/`postDialogue` entries with `speakerID`, optional `speakerName`, and `text`, plus runtime combat `entityId` assignment separate from `slot`). Full pool contents, final catalog file split, defeat-vs-victory dialogue triggers, enemy definitions, and floor scaling rules remain deferred. we will discuss this further when it is time to implement, or if the user asks.
3. **Encounter pool contents:** The high-level single-decision contract is agreed (weighted encounter IDs with `weight = 0` permitted, optional `preDialogue`/`postDialogue`, and a single `decision` with `prompt` and `options` containing `id`, `label`, `effects`, and optional `outcomeDialogue`). Full pool contents, selection weights, final catalog file split, and specific encounter rewards/effects remain deferred. we will discuss this further when it is time to implement, or if the user asks.
4. **High and Exceptional rewards:** Their usage is undecided. we will discuss this further when it is time to implement, or if the user asks.
5. **Backup reward pool (Resolved):** Loaded from `data/pools/pool_backup.csv` (shared across all Realms using the standard pool CSV schema) and populated with always-valid non-ability rewards from `data/rewards.json`.
6. **Cultivation-to-Karma conversion (Resolved):** Applied generally across all Realms at run end as `Math.floor(Math.cbrt(totalCultivation))` (cumulative total, rounded down, granting 1:1 Destiny Points).
7. **Difficulty Modifier content:** The available modifiers and their exact difficulty and Karma-reward effects are undecided. we will discuss this further when it is time to implement, or if the user asks.
8. **All-zero-Speed readiness (Resolved):** Whenever `threshold <= 0` (all active participants have `speed <= 0`), skip readiness checks and immediately end combat as a player loss.
9. **Run history persistence:** In-progress run details and the last 100 non-favorited completed runs must be stored; favorites are retained separately. The exact run-record schema can be chosen to fit the project.
10. **Enemy AI content authoring:** The data-driven enemy AI engine contract is agreed and implemented in `data/enemies.json` (state machine transitions, `RANDOM`/`PRIORITY`/`WEIGHTED` selection, 2+ card combos with combined-Qi checks, declarative `when` conditions, and targeting policies; empty `"ai": {}` falls back to baseline random selection). Individual enemy AI profiles remain to be authored as enemy content is filled in.