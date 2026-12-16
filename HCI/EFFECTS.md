# Combat Effects, Triggers & Conditions Reference

This document details every combat lifecycle trigger event, how inline hybrid lingering effects bind to them, how per-effect bonus conditions evaluate, and how built-in status and immediate effects resolve.

---

## 1. Lifecycle Trigger Events

All 17 lifecycle events below are supported as triggers for inline hybrid lingering effects. Unless noted otherwise, a hybrid lingering effect only triggers when its **owner** is alive and matches the event's owner rule.

| Event | When It Fires | Owner-Matching Rule | Payload Fields | `EVENT_SOURCE` | `EVENT_TARGET` |
|---|---|---|---|---|---|
| `ON_COMBAT_START` | Once at combat initialization, after passive abilities auto-activate. | Matches all active (living) participants. | `participantCount` | *(none)* | *(none)* |
| `ON_TURN_START` | During a participant's turn-start sequence, after statuses, Block halving, and Qi draw. | `actorEntityId == owner` | `actorEntityId` | `actorEntityId` | `actorEntityId` |
| `ON_TURN_END` | During a participant's turn-end sequence, after Qi discard and turn-end status decay. | `actorEntityId == owner` | `actorEntityId` | `actorEntityId` | `actorEntityId` |
| `ON_ABILITY_ACTIVATED` | When an ability is activated (after Qi payment, before effects execute). | `actorEntityId == owner` | `actorEntityId`, `ability`, `targetEntityIds` | `actorEntityId` | `targetEntityIds` |
| `ON_ABILITY_RESOLVED` | After an ability finishes resolving all its effects. | `actorEntityId == owner` | `actorEntityId`, `ability`, `performedAttack`, `attackEffectStacks` | `actorEntityId` | `actorEntityId` |
| `ON_BEFORE_ATTACK_CALC` | Immediately before 3-zone Attack damage calculation for each target. | `sourceEntityId == owner` | `sourceEntityId`, `targetEntityId`, `baseValue`, `zones` | `sourceEntityId` | `targetEntityId` |
| `ON_BEFORE_DEFEND_CALC` | Immediately before 3-zone Defend Block calculation for each target. | `targetEntityId == owner` | `sourceEntityId`, `targetEntityId`, `baseValue`, `zones` | `sourceEntityId` | `targetEntityId` |
| `ON_DAMAGE_DEALT` | After positive Attack or Effect damage is dealt by a source (not Status or Direct HP). | `sourceEntityId == owner` | `sourceEntityId`, `targetEntityId`, `kind`, `amount` | `sourceEntityId` | `targetEntityId` |
| `ON_DAMAGE_TAKEN` | After positive damage reaches HP (post-Block for Attack/Effect; also fired by Status and Direct HP loss). | `targetEntityId == owner` | `sourceEntityId`, `targetEntityId`, `kind`, `amount` | `sourceEntityId` | `targetEntityId` |
| `ON_DAMAGE_TAKEN_BLOCK` | When positive Attack or Effect damage is incoming, before Block absorption. | `targetEntityId == owner` | `sourceEntityId`, `targetEntityId`, `kind`, `amount` | `sourceEntityId` | `targetEntityId` |
| `ON_HEALED` | When a heal (positive Direct HP change) is attempted, including overheals at full HP. | `targetEntityId == owner` | `sourceEntityId`, `targetEntityId`, `attemptedAmount`, `actualHealed` | `sourceEntityId` | `targetEntityId` |
| `ON_BLOCK_GAINED` | After a participant gains positive Block. | `targetEntityId == owner` | `targetEntityId`, `amount` | `targetEntityId` | `targetEntityId` |
| `ON_STATUS_APPLIED` | After a status effect is applied to a target. | `sourceEntityId == owner` | `sourceEntityId`, `targetEntityId`, `statusId`, `polarity`, `addedStacks`, `totalStacks` | `sourceEntityId` | `targetEntityId` |
| `ON_QI_GAINED` | After `Gain Qi` (including overflow) or for each drawn element where stored Qi was below `max_qi_per_element`. | `participantEntityId == owner` | `participantEntityId`, `element`, `attemptedAmount`, `actualAdded`, `newTotal` | `participantEntityId` | `participantEntityId` |
| `ON_QI_DRAWN` | After a `Draw Qi` batch completes. | `participantEntityId == owner` | `participantEntityId`, `drawSequence`, `drawnCounts` | `participantEntityId` | `participantEntityId` |
| `ON_PARTICIPANT_DEFEATED` | When a participant is defeated (after revives fail). | `killerEntityId == owner` | `defeatedEntityId`, `killerEntityId` | `killerEntityId` | `defeatedEntityId` |
| `ON_ANY_PARTICIPANT_DEFEATED` | When any participant is defeated (after revives fail). | Matches **all** active (living) participants. | `defeatedEntityId`, `killerEntityId` | `killerEntityId` | `defeatedEntityId` |

### Trigger Guard Rules
- **Single-Activation & Self-Trigger Guard:** Each lingering effect instance can activate at most once per discrete action and cannot trigger itself. Cancelled activations do not lose stacks.
- **Nested Trigger Depth:** Recursive trigger chains terminate strictly at `max_nested_trigger_depth` (`10`), where the initial activation counts as depth `1`.
- **Combat Termination:** If combat ends mid-trigger, remaining child effects and triggers do not execute.
- **No Polarity:** Lingering effects are neither positive nor negative (they are not buffs or debuffs and cannot be targeted by debuff transfer).

---

## 2. Inline Hybrid Lingering Effects

Hybrid lingering effects are defined **inline** inside an ability's `effects` array and applied to the effect's resolved target(s) (inheriting the ability's targets unless overridden by `targeting: SELF | ALL_ENEMIES | ALL_ALLIES`).

### Components
- **`trigger`**: One of the 17 lifecycle events above.
- **`stacks`**: Initial positive integer stacks granted on application.
- **Stack Merging**: Re-applying an inline hybrid effect to an owner who already has an active instance with the exact same definition (same trigger, stack-loss rule, scaling mode, and child effects) merges stacks into that existing instance.
- **`scaling`** (how stacks affect child effects when triggered):
  - `FIXED`: Child effects run once with their configured values (stacks act as charges or duration).
  - `PER_STACK`: Child effect numeric parameters (`amount`, `stacks`) are multiplied by the hybrid effect's current stack count (evaluated **before** any `ON_TRIGGER` stack loss is subtracted).
- **`stackLoss`** (at most **one** rule per hybrid effect; expires immediately when stacks reach `0` or at combat end):
  - `NONE`: Never loses stacks during combat; expires only at combat end.
  - `ON_TRIGGER`: Loses `amount` stacks (or `ALL`) immediately after triggering.
  - `TURN_START`: Loses `amount` stacks (or `ALL`) at the owner's turn start (after any `ON_TURN_START` trigger executes).
  - `TURN_END`: Loses `amount` stacks (or `ALL`) at the owner's turn end (after any `ON_TURN_END` trigger executes).
  - `ON_EVENT`: Loses `amount` stacks (or `ALL`) when a specified separate lifecycle event fires for the owner.
- **`effects`** (child immediate effects executed in order on trigger):
  - **Targeting:** Supports `SELF` (owner, default when omitted), `ALL_ENEMIES`, `ALL_ALLIES`, `RANDOM_ENEMY`, `EVENT_SOURCE`, and `EVENT_TARGET`. If an event-relative target is absent or no longer alive (except where `defeatedEntityId` is non-living), that child effect has no valid target and does nothing.
  - **Bonus Conditions:** Child immediate effects may include optional bonus conditions, evaluated against the owner's live combat state (including `previousActiveAbilityId`) at the moment the child effect runs.

---

## 3. Extensible Per-Effect Bonus Conditions

Top-level `bonusEffects` blocks are removed. Instead, any standard effect invocation may specify an optional condition group:
- **Empty / omitted conditions:** The effect always executes.
- **Condition list & combinator:** Contains a non-empty list of conditions combined with either `OR` (any matches) or `AND` (all match).
- **Evaluation timing:** Evaluated **immediately before each effect executes** (in its listed position inside `effects`), allowing earlier effects in the same ability to satisfy later combat-state conditions.
- **Built-in previous-ability conditions** (case-sensitive against stable ability IDs; all evaluate to `false` when the combatant has not yet played an Active Ability in the current combat):
  - `ID_EQUALS`: `previousActiveAbilityId.equals(value)`
  - `ID_CONTAINS`: `previousActiveAbilityId.contains(value)`
  - `ID_NOT_EQUALS`: `!previousActiveAbilityId.equals(value)`
  - `ID_NOT_CONTAINS`: `!previousActiveAbilityId.contains(value)`
- **Extensibility:** Conditions use a typed polymorphic registry model so future condition kinds (with custom parameters) can be added without changing core ability resolution.
- **Passive abilities:** Top-level effects on `PASSIVE` abilities cannot have bonus conditions. However, a `PASSIVE` ability **can** apply a hybrid lingering effect whose child immediate effects have bonus conditions.

---

## 4. Built-in Status, Lingering & Immediate Effects

### Status Effects (`apply_status` / `remove_status`)
Status effects carry explicit `POSITIVE` or `NEGATIVE` polarity and are capped at `max_status_stacks` (`65535`).

| Status ID | Polarity | Behavior | Decay / Expiration |
|---|---|---|---|
| `poison` | `NEGATIVE` | At turn start, deals `1` Status damage per stack to owner (bypasses Block; fires `ON_DAMAGE_TAKEN` only). | Does not decay; expires at combat end. |
| `vulnerable` | `NEGATIVE` | While `stacks > 0`, incoming Attack damage is multiplied in `finalMult` by `vulnerable_attack_multiplier` (`1.4` in `variables.json`). Does not affect Effect damage or Direct HP. | Loses `1` stack at the end of owner's turn (including the turn it was applied). |
| `weak` | `NEGATIVE` | While `stacks > 0`, outgoing Attack damage is multiplied in `finalMult` by `weak_attack_multiplier` (`0.75` in `variables.json`). Multiplicative with Vulnerable. Does not affect Effect damage or Direct HP. | Loses `1` stack at the end of owner's turn (including the turn it was applied). |
| `strength` | `POSITIVE` | Adds `+1` per stack to `baseAdd` for all outgoing Attack damage (therefore scaled by `baseMult`, `bonusMult`, and `finalMult` such as Vulnerable/Weak). Always `>= 0`. Does not affect other effects. | Does not decay; expires at combat end. |

### Built-in Lingering Effects (`apply_lingering`)
- `next_attack_damage`: Adds `+1` per stack to **`baseAdd`** on outgoing Attacks (scaled by multipliers like Vulnerable/Weak). At the end of an ability that directly performs an Attack, consumes the stacks present for its last direct Attack.
- `next_heal_damage`: On `ON_HEALED` for owner, if a living opponent exists, consumes `1` stack and deals Effect damage equal to `attemptedAmount` to a random living opponent.
- `ferocity`: Multiplies outgoing Attack damage in **`bonusMult`** additively per stack (`1 + (ferocity_attack_multiplier - 1) * stacks`, with `ferocity_attack_multiplier: 1.1` in `variables.json`; e.g., 1 stack = `1.1×`, 2 stacks = `1.2×`). Does not affect Effect damage or Direct HP drain. Consumes `1` stack after an ability that directly performs an Attack resolves.
- `sharpness`: Adds `+1` per stack (unbounded stacking) to **`bonusAdd`** for the next singular outgoing Attack and expires immediately after that single attack (if a card has multiple attacks, only the first benefits). Does not decay across turns; expires only on attack (or combat end).

### Transfer Random Debuff (`transfer_random_debuff`)
- **Type:** Immediate effect with optional `stacks` parameter (defaults to `1`).
- **Debuff definition:** Only `NEGATIVE` Status Effects qualify (Lingering Effects have no polarity).
- **Resolution:** Repeats `stacks` times:
  1. Choose a random active `NEGATIVE` Status Effect on the source target. (If none exist, stop.)
  2. Remove `1` stack of that status from the source target.
  3. Determine the opposing-side recipient: if the card targeted an enemy and this effect's target is `SELF`, use the card's chosen enemy target (if alive); otherwise choose a random living combatant on the opposing side of the source target. (If no living opponent exists, do nothing.)
  4. Apply `1` stack of that status to the recipient (triggering `ON_STATUS_APPLIED`).
