# Feature: Card-Based Roguelite Core Engine & Meta-Progression

## 1. Overview & Goal
This specification defines the complete core game engine, combat resolution pipeline, run progression, and meta-progression systems for a card-based roguelite game. The architecture prioritizes deterministic, data-driven extensibility using external configuration files (`variables.json`, `abilities.json`, `talents.json`, and per-pool `.csv` files) and Strategy/Registry design patterns so new abilities, effects, statuses, talents, and upgrades can be added without altering core engine loops.

### Scope
- **In Scope:**
  - Global math, rounding, trigger recursion limits, and Strategy/Registry extensibility interfaces.
  - External data schemas (`variables.json`, `talents.json`, `abilities.json`, and reward pool `.csv` files).
  - Meta-progression currencies (Karma Points, Destiny Points), upgrade tree rules, post-tree Difficulty Modifiers, and pre-run Talent/Spirit Root rolling & locking.
  - Out-of-combat Floor DAG map generation (7 Floors), node resolution, Cultivation Points, Realm Breakthroughs (Realms 1–5), and fixed ability slot management.
  - Combat Action Value turn scheduler, turn start/end sequences, 3-zone Attack/Defend calculation, Qi resource pools, Spirit Weighting, and combat resolution.
- **Out of Scope:**
  - UI/UX layout, rendering, animations, and audio implementation.
  - Specific content authoring beyond reference test fixtures (e.g., full 50-row CSV tables or complete narrative event scripts).
  - Advanced Enemy AI target/ability priority heuristics (currently uses baseline random valid-ability selection).

---

## 2. Architecture & Data Touchpoints

### External Data Files
- `data/variables.json` — Game-wide numeric tuning constants and rules parameters (`"TODO"` placeholders for unspecified integer constants).
- `data/talents.json` — Definitions of run-start Talents composed of registered `RunStartEffect` primitives.
- `data/abilities.json` — Definitions of Active and Passive Abilities/Cards composed of registered `ImmediateEffect` and `LingeringEffect` primitives.
- `data/pools/pool_realm<1-5>_<low|medium|high|exceptional>.csv` — Standalone reward pool tables per Realm and quality tier.
- `logs/warnings.log` — Parser and data-validation diagnostics for external game data.

### Core Engine Modules & Registries (Strategy / Registry Pattern)
All registries are populated strictly at **application initialization**:
- `ImmediateEffectRegistry` — Synchronous ability effects (`Attack`, `Defend`, `ApplyStatus`, `RemoveStatus`, `EffectDamage`, `GainQi`, `DrawQi`, etc.).
- `LingeringEffectRegistry` — Event-subscribed effects and expiration rule evaluators (`Charges`, `Turns`, `CombatDuration`).
- `StatusEffectRegistry` — Stackable combat statuses supporting potency-scaling, duration-scaling, or hybrid behavior.
- `RunStartEffectRegistry` — Pre-run initialization primitives invoked by Talents.
- `UpgradeAndModifierRegistry` — Permanent Destiny Point tree upgrades and post-tree Difficulty Modifiers.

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
  "max_columns_per_floor": 8,
  "min_nodes_per_column": 1,
  "max_nodes_per_column": 4,
  "min_node_connections": 1,
  "max_node_connections": 3,
  "base_talent_reroll_cost": "TODO",
  "base_root_reroll_cost": "TODO",
  "base_cultivation_points_per_node": "TODO",
  "base_karma_points_per_node": "TODO",
  "karma_points_on_victory": "TODO",
  "karma_points_on_defeat": "TODO",
  "realm_breakthrough_thresholds": "TODO",
  "base_qi_drawn_by_realm": "TODO",
  "player_starting_max_hp": "TODO",
  "player_starting_speed": "TODO"
}
```

### 3.2 Reward Pool CSV Schema & Parser Contract
- **Header:** `reward_id,base_drop_rate,metal_mod,wood_mod,water_mod,fire_mod,earth_mod`
- **Validation & Parsing:**
  1. Resolve columns strictly by header name (never positional index).
  2. Skip the header row, empty/whitespace-only lines, and malformed/invalid lines.
  3. Enforce global uniqueness of `reward_id` across all `.csv` pool files.
  4. When a reward quality (`Low`, `Medium`, `High`, `Exceptional`) is requested without a Realm, default to the player's current Realm.

### 3.3 Configuration Parsing Warning Log
- Before parsing any external game data at startup, create or truncate `logs/warnings.log` so it contains only diagnostics from the current launch.
- Record every issue detected while parsing or validating external data, including skipped malformed CSV lines and invalid JSON sections. Include the source file, line or section when available, and a concise diagnostic.
- Log both recoverable warnings and fatal parsing/validation errors. Fatal errors must still be surfaced to the caller; logging must not turn a failed load into a success.
- If the warning log cannot be created or written, surface that failure explicitly rather than silently continuing.

### 3.4 Core Entity Interfaces

```typescript
export type Element = 'metal' | 'wood' | 'water' | 'fire' | 'earth';

export type LifecycleEvent =
  | 'ON_COMBAT_START'
  | 'ON_TURN_START'
  | 'ON_TURN_END'
  | 'ON_ABILITY_ACTIVATED'
  | 'ON_BEFORE_ATTACK_CALC'
  | 'ON_BEFORE_DEFEND_CALC'
  | 'ON_DAMAGE_DEALT'
  | 'ON_DAMAGE_TAKEN'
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
1. **Precision & Rounding:** Retain full floating-point precision across all intermediate calculation steps. Apply `Math.floor()` **only once** at the final resolution step (e.g., final damage dealt, final Block gained, final healing applied), unless a specific rule explicitly specifies `Math.ceil()` (such as Action Value `ticksNeeded`).
2. **Terminology:** `Card` and `Ability` are synonymous. Abilities live in fixed player slots and are never drawn from a combat deck.
3. **Nested Trigger Depth:** Recursive lingering effect chains terminate at `max_nested_trigger_depth` (`10` nested activations).
4. **Single-Activation & Self-Trigger Guard:** Within a single discrete action, a lingering effect instance can activate at most once and cannot trigger itself. If a self-trigger would occur, the second activation silently cancels without decrementing remaining charges.
5. **Rule Precedence:** Specific interaction rules override conflicting global trigger rules; non-conflicting specific and global rules apply together.

### 4.2 Meta-Progression & Pre-Run Initialization
1. **Currencies:** Earning `1` Karma Point simultaneously grants `1` Destiny Point. Karma Points are spent permanently on pre-run rerolls; Destiny Points are spent in the permanent upgrade tree.
2. **Upgrade Tree & Full Refund:**
   - Single-rank nodes in a prerequisite tree; already-purchased nodes cannot be repurchased.
   - Outside a run, the player can perform a free, penalty-free full refund restoring 100% of spent Destiny Points.
3. **Difficulty Modifiers:**
   - Unlocking all nodes in the Destiny Point tree permanently unlocks optional `0`-cost Difficulty Modifiers (which remain unlocked even if the upgrade tree is later refunded).
   - Multiple modifiers can be active simultaneously, increasing run difficulty and Karma Point rewards.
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
   - Player may lock `0..2` talents before rerolling (reroll disabled if all 3 are locked). Unlocked slots are re-sampled without duplicating locked or newly rolled talents.
   - Cost: `talentRerollCost = baseTalentRerollCost * (2 ** lockedTalentCount)`.
   - Rerolls are blocked if the player lacks sufficient Karma Points; reroll base costs do not inflate with repeated rerolls.

### 4.3 Out-of-Combat Map, Nodes, Realms & Ability Slots
1. **Deterministic Seeded DAG Map:**
   - All RNG calls use a single `Game Seed`.
   - A run spans **7 sequential Floors** (`1..7`). Each Floor is a left-to-right DAG with `1` starting node (connected to all column-1 nodes), up to `8` intermediate columns (each containing `1..4` nodes), and `1` ending node (connected from all nodes in the final intermediate column).
   - Each intermediate node connects forward to `1..3` nodes in the next column; backward and same-column edges are forbidden.
   - Node categories (`Combat`, `Bounty`, `Encounter`, `Recovery`) are visible on map generation; exact node contents are generated with the Floor and revealed upon node entry.
2. **Node Resolution & Action Gating:**
   - Every completed node awards Cultivation Points and Karma Points (configured in `variables.json`).
   - Free management actions (e.g., triggering a Breakthrough) are **blocked** while resolving a node or between receiving and claiming rewards; they unlock only after the current node is fully resolved and claimed.
   - **Combat:** Mandatory victory against Floor-scaled enemies; grants a 1-of-3 choice from the current Realm's `Medium` reward pool.
   - **Bounty:** Grants a 1-of-3 choice from the current Realm's `Low` reward pool.
   - **Encounter:** Resolves a Floor-eligible event; all non-lethal outcomes complete the node.
   - **Recovery:** Heals `currentHP = Math.min(maxHP, currentHP + Math.floor(maxHP * 0.5))` (subject to Difficulty Modifiers).
3. **Reward Pool Selection Math:**
   - `finalWeight = Math.max(0, base_drop_rate + sum(element_mod * SpiritRoot_element))`.
   - **Zero-Weight Fallback:** If every eligible reward in the pool has `finalWeight === 0`, assign equal positive `baseWeight` with zero modifiers to all eligible rewards.
   - Duplicates cannot appear in the same 1-of-3 offering, and cards already owned by the player are excluded from offerings.
4. **Spirit Roots, Cultivation & Breakthroughs:**
   - Spirit Roots clamp to `[0, 1024]` and immediately update subsequent Qi draws and reward weights.
   - Cumulative Cultivation Points never reset upon Breakthrough.
   - When `cultivationPoints >= nextRealmThreshold` (outside active node resolution), the player may trigger one or multiple sequential Breakthroughs up to Realm 5:
     1. Increment `Realm += 1` (unlocking higher Realm reward pools).
     2. Trigger any active Breakthrough effects on the player.
     3. Update HP: `newMaxHP = oldMaxHP * 2`, then `currentHP = Math.min(newMaxHP, currentHP + Math.floor(newMaxHP * 0.5))`.
     4. Update slot capacities per `RealmSlotConfig` (`[2/0, 4/1, 6/2, 8/3, 8/4]`).
5. **Ability Slot Management:**
   - Offered abilities not slotted are permanently discarded.
   - When accepting a new ability, the player may overwrite any existing ability of the matching type (Active or Passive), even if empty slots exist.
   - Players cannot voluntarily unequip or delete slotted abilities, but may freely reorder equipped abilities at any time (including mid-combat).
6. **Run Win/Loss & Baseline Enemy AI:**
   - **Victory:** Complete the ending node of Floor 7.
   - **Defeat:** `currentHP <= 0` without a revive effect, voluntary abandonment, or an Encounter instant-defeat (sets `currentHP = 0` bypassing revives). Both Victory and Defeat award their configured Karma/Destiny Points.
   - **Enemy AI (Baseline):** Enemies use the same Qi and Spirit Weighting rules as the player and randomly activate affordable, legal abilities until none remain usable, then end their turn.

### 4.4 Combat Resolution, Turn Gauge & Qi System
1. **Participants:** `1` player vs. `1..10` enemies (`max_enemies_per_combat = 10`).
2. **Action Value / Time Gauge Turns:**
   - `threshold = Math.max(...activeParticipants.map(p => p.speed))`.
   - **Zero-Speed Rule:** Participants with `speed <= 0` gain `0` gauge and cannot act unless already at `accumulatedSpeed >= threshold`. If **all** active participants have `speed <= 0`, the player immediately loses combat.
   - **Direct Time-Jump Advancement:**
     1. For each participant with `speed > 0`, compute `ticksNeeded = Math.ceil((threshold - accumulatedSpeed) / speed)` (`Math.ceil` overrides global floor rounding).
     2. `minTicks = Math.min(...ticksNeeded)`.
     3. For every participant, `accumulatedSpeed += minTicks * Math.max(0, speed)`.
     4. Actors with `accumulatedSpeed >= threshold` take turns, subtracting `threshold` from `accumulatedSpeed` upon acting (allowing consecutive turns if overflow remains `>= threshold`).
   - **Tie-Breaking Order:** (1) Highest current `speed` -> (2) Player character -> (3) Lowest numeric entity ID.
   - **Mid-Combat Speed Changes:** Immediately recalculate `threshold` and `ticksNeeded` while preserving existing `accumulatedSpeed`.
3. **Turn Start Sequence (Strict Order):**
   1. Trigger positive Status Effects (chronological order of application).
   2. Trigger negative Status Effects, e.g., Poison (chronological order of application).
   3. Halve current Block: `block = Math.floor(block * 0.5)` (unless modified by an active effect).
   4. Draw Qi based on Spirit Weighting.
   5. Trigger `ON_TURN_START` Lingering Effects.
   - Update durations/charges immediately after each effect resolves. If the participant is defeated mid-sequence, abort remaining steps immediately.
4. **Turn End Sequence (Strict Order):**
   1. Discard unspent Qi (except elements preserved by active lingering effects).
   2. Decay turn-end Status Effect stacks (e.g., Vulnerable `-1` stack).
   3. Trigger `ON_TURN_END` Lingering Effects and update their turn durations.
   4. Advance the Action Value turn gauge to the next actor.
5. **Abilities & Immediate Effects:**
   - **Active Abilities:** Manually activated during owner's turn by paying Qi cost; repeatable in the same turn unless restricted (e.g., once per turn, once per combat, first action only).
   - **Passive Abilities:** Auto-activate at `ON_COMBAT_START` for `0` cost.
   - **Attack:** Defaults to enemy target; deals modified damage absorbed by Block before HP.
   - **Defend:** Defaults to self target; grants modified Block. Block absorbs `Attack` and `Effect Damage`, but does **not** absorb Status Effect damage or direct HP-change effects.
   - **Status Effects:** Capped at `65535` (`2^16 - 1`) stacks. Supports potency-scaling (e.g., `Poison`: `1` HP damage per stack at turn start), duration-scaling (e.g., `Vulnerable`: `+40%` incoming Attack damage regardless of stack count, `-1` stack at turn end), or both. Status damage triggers `ON_DAMAGE_TAKEN` only (not `ON_DAMAGE_DEALT`).
   - **Effect Damage:** Unmodified flat damage (bypasses all modifier zones and Vulnerable), absorbed by Block first.
6. **3-Zone Attack & Defend Formula:**
   $$\text{finalValue} = \max\Big(0, \Big\lfloor (((( \text{base} + \text{baseAdd} ) \times \text{baseMult} ) + \text{bonusAdd} ) \times \text{bonusMult} ) \times \text{finalMult} + \text{finalAdd} \Big\rfloor \Big)$$
7. **Lingering Effect Lifecycle:**
   - Defined by `triggerEvent`, optional `conditions` (if false, no activation and no charge consumed), `stacking` magnitude scaling, and `expirationRules` (`Charges`, `Turns`, or `CombatDuration`; if multiple rules exist, the first satisfied rule terminates the effect).
   - Multiple applications of the same lingering effect increase its stacks; all lingering effects purge at combat end unless specified otherwise.
8. **Qi Pools & Spirit Weighting:**
   - Five pools (`metal`, `wood`, `water`, `fire`, `earth`), each independently capped at `1024` (overflow triggers `ON_QI_GAINED` without increasing stored Qi above `1024`).
   - `Gain Qi` grants fixed element/amount; `Draw Qi` samples `N` units sequentially (`N` from `variables.json` by Realm + lingering modifiers).
   - Spirit Weighting (`W_metal..W_earth`, non-negative integers combining Spirit Roots + lingering modifiers, without mutating Spirit Roots) is computed once at the start of a draw batch and held constant across all draws in that batch.
   - Probability for element $E$: $P(E) = W_E / \sum W_i$. If all five weights equal `0`, use uniform `20%` (`1/1/1/1/1`) for that draw; if a single element is `0` while others are `> 0`, its probability is `0%`.
9. **Combat Victory & Defeat:**
   - Player loses when `currentHP === 0` without a revive effect (or if all combatants have `speed <= 0`).
   - Player wins when all enemies reach `0` HP or via an explicit lingering effect win condition.

---

## 5. Acceptance Criteria (Definition of Done)

- [ ] **Given** a 3-zone calculation with `base = 5`, `baseAdd = 2`, `baseMult = 1.5`, `bonusAdd = 1`, `bonusMult = 1.2`, `finalMult = 1.4` (Vulnerable), and `finalAdd = 0`, **when** resolved, **then** intermediate floats (`10.5 -> 11.5 -> 13.8 -> 19.32`) are preserved and `Math.floor` produces `19` only at the final step.
- [ ] **Given** a lingering effect that triggers on `ON_DAMAGE_DEALT` and deals damage, **when** an attack lands, **then** the self-trigger guard silently cancels the recursive self-activation without consuming a charge, and any cross-effect chain terminates strictly at depth `10`.
- [ ] **Given** combatants with Speed `10`, `50`, and `100`, **when** the Action Value direct time-jump runs across `10` ticks, **then** Speed `100` acts `10` times, Speed `50` acts `5` times, Speed `10` acts `1` time, and simultaneous ties resolve in order `Speed 100 -> Speed 50 -> Speed 10`.
- [ ] **Given** a participant with `Speed = 0` alongside an active actor with `Speed = 50`, **when** the turn gauge advances, **then** the `Speed = 0` unit gains `0` gauge and never acts; if all units reach `Speed = 0`, combat immediately ends in player defeat.
- [ ] **Given** a participant at turn start with `10` Block, `3` stacks of Poison, and an `ON_TURN_START` lingering effect, **when** turn upkeep executes, **then** Poison deals `3` HP damage bypassing Block (`ON_DAMAGE_TAKEN` fired, `ON_DAMAGE_DEALT` not fired), Block halves to `5`, Qi is drawn, and `ON_TURN_START` lingering effects execute in that exact sequence.
- [ ] **Given** `max_spirit_root = 100`, **when** Spirit Roots are rolled pre-run, **then** values `0..50` are sampled at twice the frequency of values `51..100`, and locking `2` Talents multiplies `baseTalentRerollCost` by `4` (`2^2`).
- [ ] **Given** a CSV reward pool where all rows compute `finalWeight <= 0` after applying negative element modifiers, **when** generating a 1-of-3 reward choice, **then** weights clamp at `0`, the uniform fallback pool activates, and no duplicate rewards or already-owned cards appear.
- [ ] **Given** a player in Realm 1 with `100` max HP, `1` current HP, and sufficient Cultivation Points, **when** triggering a Breakthrough after completing a node, **then** Realm becomes `2`, `maxHP` becomes `200`, `currentHP` heals to `101`, slots update to `4` Active / `1` Passive, and cumulative Cultivation Points remain unspent.
- [ ] **Given** external data contains parser or validation issues, **when** the game starts, **then** each issue is written to `logs/warnings.log` with its source and location where available; the log is cleared before parsing on the next startup, and fatal errors are still surfaced.

---

## 6. Open Questions & `[TBD]` Placeholders
1. **`variables.json` Numeric Tuning:** Populate the `"TODO"` keys in `data/variables.json` (starting HP/Speed, reroll base costs, Cultivation/Karma rewards per node and run outcome, Realm 2–5 Cultivation thresholds, and Realm base Qi draw counts).
2. **Enemy AI Targeting & Priority (`Section 4.3.6`):** Currently stubbed to random selection among affordable, legal abilities. Define target selection rules (e.g., random vs. lowest HP) and ability priority logic when ready.
3. **Node Category Distribution Weights:** Specify the probability weights for assigning `Combat`, `Bounty`, `Encounter`, and `Recovery` categories during Floor DAG generation.