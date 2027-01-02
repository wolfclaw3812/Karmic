**Concept**
Each style will have its own specialties, and shift from more basic numerical effects to more advanced effects. 
Elemental styles will be split into Creation and Mono-element(shorted to Mono). 
Creation: the five elements will have the creation cycle, where if A is created by B, at a lower realm element A cards will share some concepts with element B cards, at at higher realms, element A cards will benefit either directly or indirectly from effects given by element B cards. The creation cycle, from Chinese elemental theory, is metal-water-wood-fire-earth-metal. 
Mono: most likely two or three abilities, used as often as possible. That's fine. 
Creation cards will have very powerful bonus effects, while mono cards will have weaker bonus effects. 
Creation cards will be less effective in mono decks, and mono cards will be less effective in creation decks. This is intentional, and clogging drafts is also intentional. 
> **[Review Note — Mono vs. Creation]** Consider how Mono avoids feeling repetitive compared to Creation, and how draft pools handle both sub-archetypes within the same element so Creation cards don't clog Mono drafts (and vice versa).
> **[Review Note — Glossary & Typos]** A short 3–4 line terminology note defining *attack* vs. *effect damage* vs. *health drain* (direct HP loss bypassing block, not lifesteal) vs. *net Qi* would prevent misinterpretation. Minor typos here: `shorted` → `shortened`, `at at` → `and at`.

The non-elemental styles, in general, don't demand specific elemental Qi to be used(with a few exceptions), while Elemental universally require their own elemental Qi to use, and probably a majority of the Qi cost to be its own element. 

**Terminology**
Health drain: reduces health,  ignoring block
Effect damage: flat damage dealt to block. Not affected by any modifiers
Attack damage: damage dealt to block. Affected by most of the modifiers in this game

**Numbers**
The sum of all modifiers = the realm target. + means spending budget, while - means gaining budget. 
This is a budget that does not have to be met, but definitely should not be passed. 
Realm 1 cards should have a numerical stat of 6. 
Realm 2 cards should have a numerical stat of 12. 
Realm 3 cards should have a numerical stat of 18, along with further non-numerical effects. 
There are no restrictions on Realm 4 or Realm 5 cards. They have scaled effects.
> **[Review Note — Sign Convention]** Add a one-line formula here (e.g., `Sum of all modifiers = Realm target`, where `+` spends budget and `-` refunds budget) so entries like `Being a Spirit card counts as +3` aren't misread as making Spirit cards stronger.
> **[Review Note — Steep Realm Scaling & Qi Efficiency]** With net Qi at `-2`, Elemental at `-1`, and the Qi ranges below, an elemental card's effective stat output is roughly:
> - Realm 1 (`2~3` Qi): `~11–13` stats (`~4.8` stats/Qi)
> - Realm 2 (`4~6` Qi): `~19–23` stats (`~4.2` stats/Qi)
> - Realm 3 (`6~8` Qi): `~29–33` stats (`~4.4` stats/Qi)
>
> Two things to watch with steep enemy scaling:
> 1. Per-card output grows `~1.75x` (R1→R2) and `~1.48x` (R2→R3). If enemy stats ramp faster (e.g., `2x–2.5x` per realm) to make a 1-realm gap a major threat/steamroll, `6 / 10 / 16` may lag behind—an exponential curve (e.g., `6 / 12 / 24`) would match a steep realm cliff more closely.
> 2. Unless hand size or plays-per-turn caps card spam, Realm 1 cards are still slightly more stats-per-Qi than Realm 2–3 cards, letting higher-realm players spam cheap R1 cards instead of replacing them.

Being an elemental card counts as -1. 
Every point of attack or effect damage counts as +1. 
Every point of enemy health drain counts as +1.25. 
Every point of healing counts as +1. 
Every point of self-damage, including self drain, counts as -1. 
Every point of block counts as +0.75. 
Every Qi an ability consumes is -2. 
Every Qi an ability generates is +2. 
> **[Review Note — Missing Priced Mechanics]** Consider explicitly pricing Strength, Ferocity, Vulnerable/Weak, Max HP gain/loss, and net Qi *generation* (presumably `+2` per net Qi gained, inverting `-2` per net Qi consumed).

Every bonus condition counts as -2. 
> **[Review Note — Condition Difficulty]** A trivial condition ("if you have block") and a strict condition ("if enemy has 3+ debuffs") have very different reliability; consider treating `-2` as a baseline (e.g., `-1` to `-3` by difficulty).

Every extra attack after the first counts as +2. 
> **[Review Note — Multi-hit Scaling]** Because Sharpness, Strength, and `next_attack_up` scale per hit, `+1` per extra attack can become underpriced on multi-hit Wood/Sword cards unless base damage is kept low or taxed elsewhere.

Every point of sharpness or next_attack_up counts as +1. 
Every stack of a potency-based stackable negative status effect counts as -2 if applied to self, or +2 if applied to enemy. 
Every stack of a duration-based stackable negative effect counts as -1 if applied to self, or +1 if applied to enemy. 
Being a Spirit card counts as +3. 

**Qi Costs**
Elemental cards will use more than 50% of their own element's qi for cost. Example: a Wood card costing 2 Qi must cost 2 Wood qi. Example: a Wood card costing 3 Qi must cost at least 2 Wood qi. Any non-primary Qi may be of any element, including its own element.
> **[Review Note — Duplicate Example]** The 2-Qi Wood example is repeated twice; consider changing the second example to a 3-Qi or 4-Qi card (e.g., "a Wood card costing 3 Qi must cost at least 2 Wood Qi").

Realm 1 cards should consume 2~3 qi.
Realm 2 cards should consume 3~6 qi. 
Realm 3 cards should consume 6~8 qi. 
Realm 4 cards should consume 8~10 qi. 
Realm 5 cards should consume 10~14 qi. 
If a card is meant to have absurdly powerful effects, or if the high cost is part of the flavor, then it may ignore the upper limits. 

**Realm Differences**
Realm 1 cards should be simple X of this, Y of that effects. Bonus effects are basic numerical changes. 
Realm 2 cards will be similar to Realm 1 cards, but with careful use of bonus effects that are more impactful. 
Realm 3 cards may begin to taken on the properties of higher realm cards. 
Realm 4 cards will all use scaling effects, but have low efficiency. 
Realm 5 cards are meant to be unique capstones that either fix the lower efficiency of lower realm cards, or are a powerful endpoint for the entire style. 
> **[Review Note — Realm 4 Power Trough]** With steep enemy scaling per realm, watch out for a painful power trough when entering Realm 4: Realm 3 flat cards will be outscaled by Realm 4 enemies, so if Realm 4 cards have "low efficiency" that relies on Realm 5 capstones to fix, Realm 4 could feel punishing. If "low efficiency" means *slow upfront / strong after ramping over a few turns*, make sure a Realm 4 deck can still comfortably steamroll Realm 3 enemies and hold its own against Realm 4 enemies without Realm 5 cards.

**Metal**
High, single-instance damage.
Low realm: higher base damage, and generate sharpness after the attack
> **[Review Note — Missing Low-Realm Earth Echo]** In the Creation cycle (`Earth → Metal`), low-realm Metal cards should share a concept with Earth, similar to how Water/Wood/Fire/Earth echo their predecessors. Currently low-realm Metal has no tie-in to Earth's block/counter-attack identity.

High realm creation: block conversion to sharpness
High realm mono: using Metal abilities generates extra sharpness
Restrictions: all low realm Metal cards have attack

**Water**
Healing and health manipulation.
Low realm specialty: gain flat health when dealing damage
High realm mono: use health and max health as a resource for dealing damage
High realm creation: gain health/max health based on the single biggest instance of health decrease any enemy has taken(continues on even if the enemy that took that damage was defeated)
> **[Review Note — Scales Great With Steep Realms]** This Creation payoff pairs naturally with steep realm scaling: fighting beefier/higher-realm enemies (especially with Metal burst) scales your HP gain up, while fighting weaker enemies prevents infinite HP farming.

**Wood**
Multi-hit and Strength status. 
Low realm specialty: healing
High realm creation: followup attacks based on conditions(negative statuses, amount of health healed)
> **[Review Note — Poison Overlap]** `amount of health healed` ties cleanly to Water (`Water → Wood`), whereas `negative statuses` overlaps with Poison's high-realm payoff. Fine if intentional cross-synergy, just make sure Wood doesn't step on Poison's niche.

High realm mono: Strength stacking

**Fire**
Direct health drain. 
Low realm specialty: attacks mixed with health drain, or drain self health
High realm mono: decrease maximum health when draining health
High realm creation: makes attacks along with health drain
Restriction: Fire cards do not have any form of surviveability, whether in healing or block
> **[Review Note — Glass Cannon Fit & Typo]** With steep enemy damage, Fire's no-survivability restriction creates a clean glass-cannon DPS race (with `Fire → Earth` offering a Creation escape valve). Clarify in the glossary that "health drain" is direct HP loss bypassing block (not lifesteal), so it doesn't sound like survivability. Minor typo: `surviveability` → `survivability`.

**Earth**
Block and counter-attacking. 
Low realm specialty: both attack and block on the same card
High realm mono: deal damage based on block, whether current, lost, or gaining
High realm creation: gain block based on difference in current health or maximum health
> **[Review Note — Clarify HP Difference Target]** Specify *whose* health difference this measures: player's missing HP (current vs. max, pairing with Fire's self-drain), or the gap between player HP and enemy HP (pairing with Fire's enemy drain/max-HP reduction)?

Restriction: low realm Earth cards cost 1 more qi than other elements
> **[Review Note — Harsh Realm 1 Tax]** At Realm 1 (`2~3` Qi baseline, `4` Qi drawn), `+1` Qi pushes Earth cards to `3~4` Qi—often locking Realm 1 Earth to 1 card/turn (even though `-2` per net Qi now gives `+2` budget = `+2.67` block for the extra Qi). By Realm 3 (`6~8` Qi out of `12`), `+1` Qi is minor. Make sure this doesn't make Realm 1 Earth feel overly clunky against early threats.

**Sword**
Has multiple distinct playstyles, which are not specifically higher or lower realm, but certainly have a bias in that direction. 
Lower realms: non-elemental burst damage, based around cards with high hit counts and next_attack_damage. Has fewer cards in higher realms. 
Higher realms: damage and effects based on amount of total qi, scaled effects consume qi for greater effects. Has fewer cards in lower realms. Example: for every X amount of next_attack_damage, gain some amount of qi
> **[Review Note — Framing as a Transition]** The high-realm example directly bridges both styles (`next_attack_damage → Qi`). Framing Sword as an early-to-late *transition* (burst → Qi engine) rather than two separate playstyles with sparse opposite-realm pools may feel cleaner for players.

**Body**
Revolves around self-damage, high base stats, and ferocity. Intentionally stronger early on, but is less effective as the primary power in the deck. 
Low realms: higher base attack but reduces self health on use, ferocity as a basic damage modifier
High realms: ferocity as a "spellcasting resource" which can be used to trigger new effects.
> **[Review Note — Steep Scaling & Ferocity Consumption]** Steep realm gaps make Body's early strength a great strategic lever for challenging tougher early fights and accelerating breakthroughs, though self-damage is risky when punching up-realm. Clarify whether high-realm Body *consumes* Ferocity stacks or checks thresholds, and ensure it reads clearly as a late-game splash/support engine so early Body drafters don't feel trapped.

**Poison**
Heavy focus on applying negative status effects. 
Intentionally weaker early on before cards come in. 
Low realms: apply negative effects(and wait, mostly)
High realms: bonus conditions based on target's negative effects, or forcefully triggering on-turn-start/end effects right away
> **[Review Note — Up-Realm Vulnerability & Flat DoT Falloff]** Under steep realm scaling, "apply and wait" is very dangerous against higher-realm enemies that can kill you in a few turns, and flat potency-based DoTs fall off against steeply scaling Realm 3–5 enemy HP unless stacks scale multiplicatively or forced triggers carry late-game damage. Fine if Poison is intentionally a "play safe early / avoid up-realm fights until Realm 3+" archetype.

**Spirit**
Abilities gain permanent stacks(in-game, per-run) for completing certain criteria. 
Low realm cards will have lower stats and lower scaling. A single high realm card should be game-changingly powerful. This is the gambler's deck with a high fail rate. 
Nodes, combats, and floors each stack separately. Nodes->Sublimity, Combats->Adamance, and Floors->Transcendance
Low realm: completing any node/combat/floor with a Sublimity/Adamance/Transcendance card in the deck grants +1 to that value, capped at one of each for one completion. one card of each category, existing primarily to provide bonuses, exists in realm 1. 
> **[Review Note — Realm 1 RNG Bottleneck]** Having only *one* Realm 1 card per category makes the whole archetype heavily dependent on Floor 1 draft RNG (especially for Transcendence, where missing Floors 1–2 permanently loses ~33% of max possible stacks). Even for a gambler's deck, ensure failure feels like risk-reward rather than "missed the 1 starter card on Floor 1."

High realm: completing any node/combat/floor/condition with the ability grants a permanent percentage bonus to that specific card. 
Sublimity: flat bonuses to healing and defending. mostly lower realm cards have this. 
Adamance: flat bonuses to dealing effect damage or attacks. lower realm covers the former, higher realm covers the latter. 
> **[Review Note — Flat vs. Steep Scaling]** With steep enemy scaling, flat Sublimity/Adamance bonuses will be very strong in Realms 1–2 but shrink to rounding errors by Realms 4–5 compared to percentage bonuses and Transcendence repeats. Consider letting high-realm cards multiply these stacks or convert them into percentage/scaling effects if they're meant to matter late.

Transcendance: repeating certain effects based on stacks of Transcendance. only high realm cards scale off Transcendance
None of these bonuses have to be 1:1, for instance a high realm Transcendance card may scale off 0.5x or even 0.25x of Transcendance, and Sublimity and Adamance may go down as far as 0.2x.
> **[Review Note — Transcendence Cap & Typo]** With `total_floors: 7` in `data/variables.json`, a player can earn at most **6** Transcendence stacks in a run. At `0.25x`, even at Floor 7 that's only `1` extra repeat (`floor(1.5)`). Consider a higher scaling floor (e.g., `0.5x–1x`) or additional ways to earn Transcendence stacks. Minor typo: `Transcendance` → `Transcendence`.
