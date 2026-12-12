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
  - Advanced Enemy AI target/ability priority heuristics (currently uses baseline random valid-ability selection).

---

## 2. Architecture & Data Touchpoints

### External Data Files
- `data/variables.json` — Game-wide numeric tuning constants and rules parameters (`"TODO"` placeholders for unspecified integer constants).
- `data/talents.json` — Definitions of run-start Talents composed of registered `RunStartEffect` primitives.
- `data/abilities.json` — Definitions of Active and Passive Abilities/Cards composed of registered `ImmediateEffect` and `LingeringEffect` primitives.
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

---

## 3. Data Models & Contracts

### 3.1 `variables.json` Contract
- Must store all global rules constants. Explicit values from this spec are pre-populated; omitted global integer constants are initialized as `"TODO"`.
- Per-entity stats (individual enemy HP/Speed, individual card costs) must **not** be stored here.

```json
{
  "max_nested_trigger_depth": 10,
  "max_enemies_per_combat": 10,
  "max_qi_per_element": 1024,
  "max_spirit_root": 1024,
  "min_spirit_root": "TODO",
  "max_status_stacks": 65535,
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
  3. Enforce global uniqueness of `reward_id` across all valid rows in all `.csv` pool files; invalid rows are skipped before duplicate checking.
  4. When a reward quality (`Low`, `Medium`, `High`, `Exceptional`) is requested without a Realm, default to the player's current Realm.
  5. Negative values are valid only where the field's meaning permits them (for example, elemental reward modifiers); otherwise the containing value or content entry is invalid.

### 3.3 Configuration Parsing Warning Log
- Before parsing any external game data at startup, create or truncate `logs/warnings.log` so it contains only diagnostics from the current launch.
- Record every issue detected while parsing or validating external data, including skipped malformed CSV lines and invalid JSON sections. Include the source file, line or section when available, and a concise diagnostic.
- At startup, validate Talent and Ability definitions and their effect IDs. Keep invalid definitions/effect references in an invalid-content list; skip any Talent or Ability that references an invalid entry and write the issue to the warning log.
- Log both recoverable warnings and parsing/validation errors. Invalid content disables only the affected content; errors must still be surfaced to the relevant loader/caller, and logging must not turn a failed content load into a success.
- An invalid critical global configuration such as `variables.json` stops game startup and surfaces an error.
- If the warning log cannot be created or written, surface that failure explicitly rather than silently continuing.
- For non-finite numeric values, use a field's explicit maximum when defined; otherwise use `Integer.MAX_VALUE` (`2^31 - 1`). Replace the value with that maximum and log the correction.

### 3.5 Initial Talent and Ability JSON Contracts
- `talents.json` contains a `talents` array. Each initial Talent entry has a front-facing `name`, unique `id`, and `effects` array of registered effect IDs.
- `abilities.json` contains an `abilities` array. Each initial Ability entry has a front-facing `name`, unique `id`, `cost`, `type` (`ACTIVE` or `PASSIVE`), `targetingRules`, and an `effects` array of registered effect IDs.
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
  - `options`: array of choices, each with `id`, `label`, `effects` (registered effect IDs), and optional choice-specific `outcomeDialogue` (using the same dialogue entry contract as `preDialogue`/`postDialogue`).
- Pool membership/weights and encounter definitions are conceptually separate so the same encounter can be reused across floors or bosses with different weights (the draft entries in `data/pools/enemy_encounters_floor1.json` and `data/pools/encounters_floor1.json` currently inline these fields while the final catalog split is finalized).

### 3.4 Core Entity Interfaces

```typescript
export type Element = 'metal' | 'wood' | 'water' | 'fire' | 'earth';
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
  | 'ON_BEFORE_ATTACK_CALC'
  | 'ON_BEFORE_DEFEND_CALC'
  | 'ON_DAMAGE_DEALT'
  | 'ON_DAMAGE_TAKEN'
  | 'ON_DAMAGE_TAKEN_BLOCK'
  | 'ON_BLOCK_GAINED'
  | 'ON_STATUS_APPLIED'
  | 'ON_QI_GAINED'
  | 'ON_QI_DRAWN'
  | 'ON_PARTICIPANT_DEFEATED'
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
   - Roll 3 mutually distinct talents (sampled without replacement) from `talents.json`.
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
   - High and Exceptional reward pool usage is intentionally unresolved; stop and ask before implementing it.
4. **Spirit Roots, Cultivation & Breakthroughs:**
   - Spirit Roots clamp to `[0, 1024]` and immediately update subsequent Qi draws and reward weights.
   - Cultivation thresholds are cumulative; Cultivation Points never reset upon Breakthrough. At run end (regardless of Realm), total cumulative Cultivation converts to Karma Points using `Math.floor(Math.cbrt(totalCultivation))` (and grants matching 1:1 Destiny Points).
   - When `cultivationPoints >= nextRealmThreshold` (outside active node resolution), the player may trigger one or multiple sequential Breakthroughs up to Realm 5:
     1. Increment `Realm += 1` (unlocking higher Realm reward pools).
     2. Update HP: `newMaxHP = oldMaxHP * 2`, then `currentHP = Math.min(newMaxHP, currentHP + Math.floor(newMaxHP * 0.5))`.
     3. Update slot capacities per `RealmSlotConfig` (`[2/0, 4/1, 6/2, 8/3, 8/4]`).
     4. After the Breakthrough state changes are complete, trigger any active Breakthrough effects on the player.
5. **Ability Slot Management:**
   - The player may decline an ability offer; declined or otherwise unaccepted abilities are permanently discarded.
   - When accepting a new ability, the player may overwrite any existing ability of the matching type (Active or Passive), even if empty slots exist.
   - Players cannot voluntarily unequip or delete slotted abilities, but may freely reorder equipped abilities at any time (including mid-combat).
   - Each ability stores one or more targeting rules from `SELF`, `TARGET_ENEMY`, `TARGET_ALLY`, `ALL_ENEMIES`, and `ALL_ALLIES`. No other targeting rules exist. Enemy ability priority remains deferred.
6. **Run Win/Loss & Baseline Enemy AI:**
   - **Victory:** Complete the ending node of Floor 7.
   - **Defeat:** `currentHP <= 0` without a revive effect, voluntary abandonment, or an Encounter instant-defeat (sets `currentHP = 0` bypassing revives). Both Victory and Defeat award their configured Karma Points and the corresponding one-to-one Destiny Points.
   - **Enemy AI (Baseline):** Enemies use the same Qi and Spirit Weighting rules as the player and randomly activate affordable, legal abilities until none remain usable, then end their turn. Ability priority and further AI behavior are deferred.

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
   3. Halve current Block: `block = Math.floor(block * 0.5)` (unless modified by an active effect).
   4. Draw Qi based on Spirit Weighting.
   5. Trigger `ON_TURN_START` Lingering Effects.
   - Update lingering-effect durations/charges immediately after each effect resolves. Status durations decrease after their trigger. If the participant is defeated mid-sequence, abort remaining steps immediately.
4. **Turn End Sequence (Strict Order):**
   1. Discard unspent Qi (except elements preserved by active lingering effects).
   2. Decay turn-end Status Effect stacks (e.g., Vulnerable `-1` stack).
   3. Trigger `ON_TURN_END` Lingering Effects and update their turn durations.
   4. Return control to the Action Value scheduler, which advances the gauge as needed to select the next actor.
5. **Abilities & Immediate Effects:**
   - **Active Abilities:** Manually activated during owner's turn by paying Qi cost; repeatable in the same turn unless restricted (e.g., once per turn, once per combat, first action only).
   - **Passive Abilities:** Auto-activate at `ON_COMBAT_START` for `0` cost.
   - **Attack:** Defaults to enemy target; deals modified damage absorbed by Block before HP.
   - **Defend:** Defaults to self target; grants modified Block. Block absorbs `Attack` and `Effect Damage`, but does **not** absorb Status Effect damage or direct HP-change effects.
   - **Status Effects:** Each status is explicitly marked positive or negative and is capped at `65535` (`2^16 - 1`) stacks. Supports potency-scaling (e.g., `Poison`: `1` HP damage per stack at turn start), duration-scaling (e.g., `Vulnerable`: `+40%` incoming Attack damage regardless of stack count, `-1` stack at turn end), or both. Status damage bypasses Block, triggers `ON_DAMAGE_TAKEN` only (not `ON_DAMAGE_DEALT`), and status duration decreases after the status triggers.
   - For Attack and Effect Damage, `ON_DAMAGE_TAKEN_BLOCK` reports positive incoming damage before Block absorption; `ON_DAMAGE_TAKEN` reports positive damage reaching HP after Block absorption. Zero amounts do not trigger their corresponding event. Resolve lethal damage, then a revive if available, then defeat if the participant remains at zero HP.
   - **Effect Damage:** Unmodified flat damage (bypasses all modifier zones and Vulnerable), absorbed by Block first.
6. **3-Zone Attack & Defend Formula:**
   $$\text{finalValue} = \max\Big(0, \Big\lfloor (((( \text{base} + \text{baseAdd} ) \times \text{baseMult} ) + \text{bonusAdd} ) \times \text{bonusMult} ) \times \text{finalMult} + \text{finalAdd} \Big\rfloor \Big)$$
   - For multi-target abilities (`ALL_ENEMIES` / `ALL_ALLIES`), `ON_BEFORE_ATTACK_CALC` and `ON_BEFORE_DEFEND_CALC` modifiers evaluate for every target in the AoE.
7. **Lingering Effect Lifecycle:**
   - Defined by `triggerEvent`, optional `conditions` (if false, no activation and no charge consumed), `stacking` magnitude scaling, and `expirationRules` (`Charges`, `Turns`, or `CombatDuration`; if any rule is satisfied, the effect terminates). Turn-based lingering effects expire after their turn-end triggers.
   - Multiple applications of the same lingering effect increase its stacks; all lingering effects purge at combat end unless specified otherwise.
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
- [ ] **Given** a participant at turn start with `10` Block, `3` stacks of Poison, and an `ON_TURN_START` lingering effect, **when** turn upkeep executes, **then** Poison deals `3` HP damage bypassing Block (`ON_DAMAGE_TAKEN` fired, `ON_DAMAGE_DEALT` not fired), Block halves to `5`, Qi is drawn, and `ON_TURN_START` lingering effects execute in that exact sequence.
- [ ] **Given** `max_spirit_root = 100`, **when** Spirit Roots are rolled pre-run, **then** values `0..50` are sampled at twice the frequency of values `51..100`, and locking `2` Talents multiplies `baseTalentRerollCost` by `4` (`2^2`).
- [ ] **Given** a CSV reward pool where all eligible rows compute `finalWeight <= 0` after applying negative element modifiers, **when** generating a reward offering, **then** the always-valid backup pool is used, no duplicate rewards or already-owned cards appear, and the number offered is at most `3`.
- [ ] **Given** a player in Realm 1 with `100` max HP, `1` current HP, and sufficient Cultivation Points, **when** triggering a Breakthrough after completing a node, **then** Realm becomes `2`, `maxHP` becomes `200`, `currentHP` heals to `101`, slots update to `4` Active / `1` Passive, and cumulative Cultivation Points remain unspent.
- [ ] **Given** external data contains parser or validation issues, **when** the game starts, **then** each issue is written to `logs/warnings.log` with its source and location where available; the log is cleared before parsing on the next startup, and fatal errors are still surfaced.
- [ ] **Given** an invalid data file, **when** it is loaded, **then** only the affected content is disabled and unrelated content can still load.
- [ ] **Given** `variables.json` is invalid, **when** startup validates configuration, **then** the game stops and surfaces an error.
- [ ] **Given** a Talent or Ability references an invalid definition or unknown effect ID, **when** startup validates content, **then** that content is skipped and the issue is added to the warning log.
- [ ] **Given** a numeric value is non-finite, **when** it is validated, **then** it is replaced by the applicable configured/domain maximum and the correction is logged.
- [ ] **Given** more than 100 non-favorited completed runs are stored, **when** the next run is completed, **then** only the 100 most recent non-favorited runs are retained while favorited runs remain stored separately.

---

## 6. Open Questions & `[TBD]` Placeholders
**Implementation hold rule:** Items below are intentionally deferred. When implementation reaches one, stop before choosing behavior or adding the affected implementation, alert the user, and wait for a decision. Do not invent defaults.

1. **Manual numeric tuning:** Leave `"TODO"` values in `variables.json` unchanged for the user to fill in manually. Pause before implementing behavior that depends on an unset value. we will discuss this further when it is time to implement, or if the user asks.
2. **Enemy encounter pool contents and scaling:** The high-level contract is agreed (weighted encounter IDs with `weight = 0` permitted, `spawns` with `slot` + `enemyID`, optional `preDialogue`/`postDialogue` entries with `speakerID`, optional `speakerName`, and `text`, plus runtime combat `entityId` assignment separate from `slot`). Full pool contents, final catalog file split, defeat-vs-victory dialogue triggers, enemy definitions, and floor scaling rules remain deferred. we will discuss this further when it is time to implement, or if the user asks.
3. **Encounter pool contents:** The high-level single-decision contract is agreed (weighted encounter IDs with `weight = 0` permitted, optional `preDialogue`/`postDialogue`, and a single `decision` with `prompt` and `options` containing `id`, `label`, `effects`, and optional `outcomeDialogue`). Full pool contents, selection weights, final catalog file split, and specific encounter rewards/effects remain deferred. we will discuss this further when it is time to implement, or if the user asks.
4. **High and Exceptional rewards:** Their usage is undecided. we will discuss this further when it is time to implement, or if the user asks.
5. **Backup reward pool:** The runtime selector accepts an injectable backup reward pool; its external file source, contents, and validation remain undecided. we will discuss this further when it is time to implement, or if the user asks.
6. **Cultivation-to-Karma conversion (Resolved):** Applied generally across all Realms at run end as `Math.floor(Math.cbrt(totalCultivation))` (cumulative total, rounded down, granting 1:1 Destiny Points).
7. **Difficulty Modifier content:** The available modifiers and their exact difficulty and Karma-reward effects are undecided. we will discuss this further when it is time to implement, or if the user asks.
8. **All-zero-Speed readiness (Resolved):** Whenever `threshold <= 0` (all active participants have `speed <= 0`), skip readiness checks and immediately end combat as a player loss.
9. **Run history persistence:** In-progress run details and the last 100 non-favorited completed runs must be stored; favorites are retained separately. The exact run-record schema can be chosen to fit the project.
10. **Advanced enemy AI:** Each ability stores one or more targeting rules from the defined five-rule set. Ability priority and further enemy AI behavior are deferred. we will discuss this further when it is time to implement, or if the user asks.