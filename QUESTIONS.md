# Questions & Assumptions for [EFFECTS.txt](./EFFECTS.txt)

Please write your answers in the `**Answer:**` lines below, and confirm or correct each assumption at the end.

---

## 1. Hybrid Effects (Flexible Lingering Effects)

1. **Where should hybrid effects be defined and stored?**
   - **Option A (Inline):** Defined directly inside an ability's `effects` array in `data/abilities.json` (e.g., an effect object containing `trigger`, `stacks`, stack-loss rules, and a nested `effects` array of immediate effects).
   - **Option B (Named/Reusable):** Defined in a separate lingering-effect catalog/file (or top-level section) with a unique ID and referenced from abilities via `apply_lingering`.
   - If **Option A (Inline)**, how should re-applying the same hybrid effect stack? Merge stacks when the hybrid effect has the same ID/definition, or create separate independent instances?

   **Answer:** 
   They should be inline. Merge stacks. 

2. **Which trigger events should hybrid effects support?**
   - The engine currently defines 16 events (`ON_COMBAT_START`, `ON_TURN_START`, `ON_TURN_END`, `ON_ABILITY_ACTIVATED`, `ON_ABILITY_RESOLVED`, `ON_BEFORE_ATTACK_CALC`, `ON_BEFORE_DEFEND_CALC`, `ON_DAMAGE_DEALT`, `ON_DAMAGE_TAKEN`, `ON_DAMAGE_TAKEN_BLOCK`, `ON_HEALED`, `ON_BLOCK_GAINED`, `ON_STATUS_APPLIED`, `ON_QI_GAINED`, `ON_QI_DRAWN`, `ON_PARTICIPANT_DEFEATED`).
   - Should hybrid effects expose a curated subset (e.g., turn start, turn end, on attack / ability played, on damage dealt, on damage taken, on healed, on block gained, on status applied) or all engine events?
   - Should triggers only fire when the **owner** of the lingering effect is the relevant actor/target (e.g., owner's turn start, owner's attack, owner taking damage), or should they also be able to trigger on other combatants' actions?

   **Answer:** 
   Hybrid effects should support all trigger events. They should trigger only when the owner is the relevant actor. 
   On that note, create an EFFECTS.md in a new folder named "HCI" in the root folder, detailing each event's trigger conditions and other details. 

3. **What stack-loss / expiration conditions should be supported?**
   - Which of these do you want configurable in the editor and engine?
     - Lose `N` stacks (or all stacks) **each time it triggers**
     - Lose `N` stacks (or all stacks) **at turn end** / **at turn start**
     - Lose `N` stacks (or all stacks) **on a separate event** (e.g., on taking damage, after attacking)
     - **Never lose stacks** (expires only at end of combat)
   - Can a hybrid effect have multiple stack-loss rules at once, or just one?

   **Answer:** 
   A hybrid effect can only have one stack-loss rule. 
   Implement all three of those conditions, please. 

4. **How do stacks affect the child immediate effects when a hybrid effect triggers?**
   - **Option A:** Child effects execute **once** with their configured values (stacks only act as charges/duration).
   - **Option B:** Child effects execute **once per stack** (`S` times).
   - **Option C:** Child effect numeric amounts scale by `S` (or a configurable option per hybrid effect, e.g., `FIXED` vs `PER_STACK`).

   **Answer:** 
   Do option C. Stacks may act as charges, duration, or potency. 

5. **How should child immediate effects inside a hybrid effect choose targets?**
   - Since a lingering trigger happens independently of card targeting, what targets should child effects support? For example: `SELF` (owner), `ALL_ENEMIES`, `ALL_ALLIES`, `RANDOM_ENEMY`, and/or event-relative targets (e.g., `EVENT_SOURCE` / `EVENT_TARGET` such as the attacker when triggered by `ON_DAMAGE_TAKEN`)?
   - If a child effect leaves its target blank, should it default to `SELF` (the owner of the lingering effect)?

   **Answer:** 
   Allow for SELF, ALL_ENEMIES, ALL_ALLIES, RANDOM_ENEMY, as well as both event-relative targets. 
   Yes, default to SELF. 

---

## 2. Reworking Bonus Effects & Negative Condition

6. **Backward compatibility / migration of existing `bonusEffects`:**
   - Several abilities in `data/abilities.json` (e.g., `sword_block`, `wood_fragrance`) currently use the top-level `bonusEffects` block.
   - Should we migrate existing abilities in `data/abilities.json` to the new per-effect condition format and remove the old top-level `bonusEffects` UI from the ability editor? Should the engine still accept legacy top-level `bonusEffects` or remove it cleanly?

   **Answer:** 
   Migrate existing abilities to the new method, and remove the old UI from the ability editor. Put the old bonusEffects as a standard effect with the bonus condition at the bottom of the effect activation order. The engine should not accept old bonusEffects, and should remove it cleanly. 

7. **Negative condition when there is NO previous ability (first active ability in combat):**
   - When a combatant plays their **first** active ability of the combat (`previousAbilityId` is absent/`null`), should *"previous card did NOT contain substring X"* evaluate to **`true`** (no previous card contained X) or **`false`** (there was no previous card at all)?

   **Answer:** 
   If there was no previous card, evaluate to false. 

8. **Condition types:**
   - Currently supported: `ID_EQUALS`, `ID_CONTAINS`.
   - Should we add only `ID_NOT_CONTAINS`, or also `ID_NOT_EQUALS` for symmetry?

   **Answer:** 
   Add both ID_NOT_CONTAINS as well as ID_NOT_EQUALS. 

9. **Single vs. multiple conditions per effect:**
   - Should each standard effect have a **single** optional condition, or a **list** of conditions (like `bonusEffects.conditions` had)?
   - If a list is allowed, should multiple conditions combine with **OR** (existing behavior), **AND**, or a selectable `ANY` (OR) / `ALL` (AND) mode? (Note: with negative conditions, `AND` is often useful, e.g. "contains `fire` AND does not contain `basic`".)

   **Answer:** 
   Each standard effect should have a list of conditions. 
   Multiple conditions may be selectable between AND or OR. 

10. **Where are bonus conditions allowed?**
    - Previously, bonus effects were disallowed on `PASSIVE` abilities. Now that any standard effect can have optional bonus conditions, there are three places to clarify:
      1. **`PASSIVE` abilities:** Can effects on a `PASSIVE` ability have bonus conditions? (Already answered below: disallowed.)
      2. **Applying a hybrid lingering effect on an `ACTIVE` ability:** Can the hybrid effect *itself* have a bonus condition (meaning the lingering effect is only applied when the card is played if the previous active ability matches)?
      3. **Child immediate effects *inside* a hybrid lingering effect:** Because hybrid effects trigger later on an independent event (e.g., turn start, taking damage, or attacking) rather than directly when the card is played:
         - **Option A (Disallowed on child effects):** Child immediate effects inside a hybrid lingering effect cannot have bonus conditions (only top-level effects on `ACTIVE` abilities can).
         - **Option B (Allowed on child effects):** Child immediate effects inside a hybrid lingering effect *can* have bonus conditions, evaluated at the moment the hybrid effect triggers against the lingering effect owner's `previousActiveAbilityId` (the last active ability the owner successfully played).

    **Answer:** 
    Bonus effects remain disallowed on PASSIVE abilities. 
    *(Please add your answer for #2 and #3 here:)* 
    Yes, hybrid effects contain standard effects, which also may have bonus conditions. 
    Option B, child immediate effects can have bonus conditions, and will trigger upon any standard bonusEffect 

10a. **Line 5 (`allow for new bonus conditions`) — extensibility only, or specific new condition types now?**
    - Currently, bonus conditions are hardcoded to `PreviousAbilityCondition` (`{ "type": "ID_EQUALS" | "ID_CONTAINS" | "ID_NOT_EQUALS" | "ID_NOT_CONTAINS", "value": "<string>" }`).
    - Do you want specific **new condition kinds implemented now** (for example: self/target has a status or lingering effect, HP/Block threshold, Qi amount, element played, etc. — if so, please list them), **or** do you mainly want the engine and ability editor refactored to an **extensible condition registry/polymorphic model** (similar to how effects have per-type fields in `ability-editor.html`) so future condition types with custom parameters can be plugged in cleanly?

    **Answer:** 
    Refactor it to be more extensible. 

10b. **Evaluation timing for general bonus conditions:**
    - Should per-effect bonus conditions be evaluated **immediately before each effect executes** (so an earlier effect in the same ability — such as applying Poison or gaining Block — can satisfy a later effect's condition), or evaluated once at the start of the ability activation?
    - *(Note: `previousActiveAbilityId` only updates after the entire ability resolves, so previous-ability checks behave the same either way; this mainly matters for combat-state conditions.)*

    **Answer:** 
    Evaluate before the effect executes. 

---

## 3. Status Effects vs. Lingering Effects Architecture

11. **Should Poison, Vulnerable, Weak, and Strength be Status Effects or Lingering Effects?**
    - In the current engine (`BuiltInCombatEffects.java` and `spec.md`), **`poison`** and **`vulnerable`** are already implemented as **`CombatStatusEffect`**s (applied with `apply_status`, carrying `StatusPolarity.POSITIVE` / `NEGATIVE`, capped at `max_status_stacks`, and stored in `CombatParticipant.statuses()`).
    - Meanwhile, `EFFECTS.txt` groups Poison, Vulnerable, Weak, Strength, and Transfer Random Debuffs under *"Implement the following Lingering effects."*
    - Which architecture do you want?
      - **Option A (Keep Status Effects for Poison/Vulnerable/Weak/Strength):** Implement `weak` (`NEGATIVE`) and `strength` (`POSITIVE`) alongside existing `poison` and `vulnerable` as `CombatStatusEffect`s (applied via `apply_status`), and add a status catalog/dropdown to the ability editor (just like `lingering-effects.js`).
      - **Option B (Make them Lingering Effects):** Implement them as `CombatLingeringEffect`s (applied via `apply_lingering`, listed in `lingering-effects.js`) — and if so, should we remove/replace the existing `poison` and `vulnerable` `CombatStatusEffect`s, and add a `POSITIVE`/`NEGATIVE` (buff/debuff) polarity to lingering effects so debuff transfer can identify them?

    **Answer:** 
    Keep option A. I made a mistake in my wording, they are status effects, not lingering effects. 

12. **What counts as a "debuff" for Transfer Random Debuffs?**
    - Only `NEGATIVE` Status Effects, only `NEGATIVE` Lingering Effects, or both?

    **Answer:** 
    Only negative Status Effects. Negative Lingering Effects do not exist, as Lingering Effects are neither nor positive/negative. This is a rule, and you may safely assume Lingering Effects are not positive nor negative. 

---

## 4. Specific Effect Details

### Poison
13. **Block interaction:** The existing `poison` status deals Status damage (1 HP per stack at turn start, **bypassing Block**, triggering `ON_DAMAGE_TAKEN` only). Is bypassing Block still the intended behavior?

    **Answer:** 
    Yes, this is intended behaviour. 

### Vulnerable & Weak
14. **`variables.json` keys, format, and default values:**
    - `data/variables.json` does not currently have keys for Vulnerable or Weak, and `VariablesConfig` currently only parses integer keys.
    - What exact key names, format, and default values should we add to `data/variables.json`?
      - For example, integer percentages like `"vulnerable_damage_increase_percent": 40` and `"weak_damage_decrease_percent": 25`, **or** decimal multipliers like `"vulnerable_attack_multiplier": 1.4` and `"weak_attack_multiplier": 0.75`?

    **Answer:** 
    Use the decimal multiplier, and set the variable names to match. 

15. **Modifier zone and stacking:**
    - Existing `vulnerable` applies `zones.multiplyFinal(1.4)` whenever `stacks > 0` (stacks represent duration in turns, not potency).
    - Should `weak` work the same way on the attacker's outgoing Attacks (`zones.multiplyFinal(multiplier)` whenever `stacks > 0`), so Vulnerable and Weak multiply together in `finalMult` (e.g. `1.4 * 0.75 = 1.05`)?
    - If Vulnerable or Weak is applied to a combatant during their **own** turn, should it still lose 1 stack at the end of that same turn?

    **Answer:** 
    Yes, vulnerable stacks represent duration, not potency. 
    Weak is in the same modifier zone as Vulnerable, and as according to the specification, they are multiplicative. 
    Yes, they lose 1 stack at the end of the same turn.

### Strength
16. **Modifier zone (interaction with Vulnerable / Weak):**
    - The 3-zone formula is `(((base + baseAdd) * baseMult + bonusAdd) * bonusMult) * finalMult + finalAdd`.
    - Should Strength add `+1` per stack to **`baseAdd`** (or `bonusAdd`) so it **is** affected by Vulnerable/Weak multipliers, or to **`finalAdd`** (like `next_attack_damage`) so it is added **after** Vulnerable/Weak?

    **Answer:** 
    Strength should be baseAdd. In addition, make sure that next_attack_damage is also baseAdd. 

17. **Configurable stacks & negative values:**
    - Should the effect accept a configurable `stacks` amount (defaulting to `1`) rather than being hardcoded to 1?
    - Can Strength ever go negative, or is it always `>= 0` (and persists until end of combat with no decay)?

    **Answer:** 
    Allow a configurable amount of stacks that default to 1. 
    Strength is always greater >=0. Strength cannot go negative. 

### Transfer Stacks of Random Debuffs
18. **Immediate effect vs. Lingering effect:**
    - Is *"Transfer stacks of random debuffs"* an **immediate effect** (e.g. `transfer_random_debuff` with a `stacks` parameter, which can also be placed inside a hybrid lingering effect), or is it itself a lingering effect with its own trigger?

    **Answer:** 
    The transfer is an immediate effect with a stacks parameter. Remember that each stack means repeating the process of "choose random negative status effect, remove one stack of chosen negative status effect, apply one stack of chosen negative status effect to enemy" once. Try to reuse existing effects. 

19. **Source and opposing-side target selection:**
    - *"Choose a random debuff on the target. Reduce one stack of that debuff. Apply one stack of the chosen debuff to another target, who is on the opposing side of the original target."*
    - How should the opposing-side recipient be chosen?
      - **Option A:** A **random** living combatant on the opposing side of the original target.
      - **Option B:** If the card targeted an enemy (and the effect's target is `SELF`), transfer to the card's chosen enemy target; otherwise pick a random opposing combatant.

    **Answer:** 
    Option B. 

20. **Behavior when transferring multiple stacks (`stacks > 1`):**
    - **Option A:** Repeat the atomic 1-stack transfer `N` times (each iteration independently picks a random remaining debuff on the source target—and if recipient is random, independently picks a random opposing combatant).
    - **Option B:** Pick one random debuff once and transfer up to `N` stacks of that single debuff to one opposing combatant.

    **Answer:** 
    Option A. 

---

## 5. Assumptions (Please Confirm or Correct)

- **Hybrid effect targeting:** Applying a hybrid effect uses the same targeting rules as other effects (inherits card targets unless overridden by `targeting: SELF | ALL_ENEMIES | ALL_ALLIES`).
  - **Confirm / Correction:** 
  Confirm

- **Hybrid effect limits:** Hybrid effects obey the existing single-activation/self-trigger guard and `max_nested_trigger_depth` (`10`) rules.
  - **Confirm / Correction:** 
  Confirm

- **Reworked bonus effects:** Conditional effects run in their listed position within the ability's `effects` array (not forced after unconditional effects). An ability may contain only conditional effects (which simply do nothing if none of their conditions match).
  - **Confirm / Correction:** 
  Confirm

- **Transfer debuffs edge cases:** If the source target has no debuffs or there is no living combatant on the opposing side, the transfer does nothing. Transferring a debuff via atomic remove + apply triggers `ON_STATUS_APPLIED` on the recipient.
  - **Confirm / Correction:** 
  Confirm

- **Documentation & tests:** After your answers, we will update `spec.md`, the engine, `data/variables.json`, `tools/ability-editor.html`, and add/update tests accordingly.
  - **Confirm / Correction:** 
  Confirm

---

## 6. Additional Confirmed Decisions

1. **Inline hybrid stack merging:** Re-applying an inline hybrid effect merges stacks with an existing active instance on the same owner when their definitions match (same trigger, stack-loss rule, scaling mode, and child effects).
2. **`NONE` stack-loss option:** Alongside the 3 stack-loss rules (on trigger, at turn start/end, on a separate event), a `NONE` option leaves the hybrid effect active until the end of combat.
3. **`PER_STACK` scaling with `ON_TRIGGER` loss:** Child effects scale using the stack count **before** the trigger's stack loss is subtracted.
4. **Defeat triggers:**
   - `ON_PARTICIPANT_DEFEATED` matches when `killerEntityId == ownerEntityId`.
   - Add `ON_ANY_PARTICIPANT_DEFEATED`, which triggers for all active (living) participants whenever any participant is defeated.
5. **Passive abilities + hybrid child bonus conditions:**
   - Top-level effects on `PASSIVE` abilities cannot have bonus conditions, but a `PASSIVE` ability **can** apply a hybrid lingering effect whose child immediate effects have bonus conditions.




