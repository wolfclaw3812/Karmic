# Temporary Abilities Design Reference (`temp_abilities.json`)

This document describes all **91 prototype abilities** in [`temp_abilities.json`](./temp_abilities.json) — **2 cards per Realm (Realms 1–5) across all 9 styles** defined in [`style design.md`](./style%20design.md), plus the **3rd Realm 1 Spirit seed card** so each of Spirit's three permanent-growth categories (`Sublimity`, `Adamance`, and `Transcendance`) has its dedicated Realm 1 enabler.

---

## `Numbers` Budget Alignment (Realms 1–3) & Qi Floor (Realms 4–5)

Every Realm 1–3 card in [`temp_abilities.json`](./temp_abilities.json) hits the exact stat target from [`style design.md`](./style%20design.md):
- **Targets:** Realm 1 = **`6`**, Realm 2 = **`10`**, Realm 3 = **`16`**
- **Realm 4–5 Qi Rules:** Realm 4 consumes **`>= 3`** total Qi; Realm 5 consumes **`>= 4`** total Qi.
- **Explicit Weights from `style design.md`:**
  - Elemental card: **`-1`** | Spirit card: **`+3`** | Net Qi consumed (`spent - drawn`): **`-1`** per Qi | Condition / trigger gate: **`-2`**
  - Attack: **`+1`** per point | Extra Attack hit after the first: **`+1`** | Healing: **`+1`** per point | Self-damage / self-drain: **`-1`** per point | Block: **`+0.75`** per point
  - `sharpness` or `next_attack_damage`: **`+1`** per stack
  - Potency-based negative status (`poison`): **`+2`** on enemy, **`-2`** on self
  - Duration-based negative status (`weak`, `vulnerable`): **`+1`** on enemy, **`-1`** on self
- **Supplementary Weights Used for Unlisted Primitives in Realms 1–3:**
  - `effect_damage`: **`+1`** per point
  - Enemy Direct HP drain (`direct_hp < 0` on enemy, bypasses Block): **`+1.5`** per point
  - `strength` (combat-long positive potency status): **`+2`** per stack
  - `ferocity` (`1.1×` outgoing Attack multiplier): **`+2`** per stack (spending `ferocity` refunds `-2` per stack spent)

---

## Engine & Editor Compatibility

All **91** abilities in [`temp_abilities.json`](./temp_abilities.json) use registered primitives and conditions in [`BuiltInCombatEffects.java`](./engine/src/main/java/karmic/combat/BuiltInCombatEffects.java), [`EngineContracts.java`](./engine/src/main/java/karmic/engine/EngineContracts.java), [`ContentLoader.java`](./engine/src/main/java/karmic/data/ContentLoader.java), and [`tools/ability-editor.html`](./tools/ability-editor.html):
- **Core & Scaled Primitives:** `scaled_effect` (handling HP/Block/Qi/status/lingering/event/Spirit scaling, `consumeMetric`, and `repeatMetric` / `repeatMultiplier`), `attack`, `defend`, `direct_hp`, `modify_max_hp`, `effect_damage`, `apply_status`, `remove_status`, `remove_block`, `gain_qi`, `draw_qi`, `apply_lingering` (`sharpness`, `next_attack_damage`, `next_heal_damage`, `ferocity`, `pierce`, `guardbreak`, `attack_to_drain`), `remove_lingering`, `transfer_random_debuff`, `trigger_turn_effects`, and `hybrid_lingering` (including `ON_BLOCK_LOST` and `ON_HP_DRAINED`).
- **Bonus Conditions & Spirit Metadata:** `ID_*`, `ABILITY_ELEMENT_IS`, `HEALED_THIS_TURN_AT_LEAST`, `TARGET_HAS_NEGATIVE_STATUS`, `SELF_HAS_LINGERING`, `SELF_HAS_MORE_BLOCK_THAN_TARGET`, and `runGrowth` (`GLOBAL` and `INDIVIDUAL_PERCENT`).

---

## 1. Metal
*Identity: High single-instance damage; Low Realm mixes high base damage with Earth-adjacent Block + `sharpness`; High Realm Creation (`Earth → Metal`) converts Block to `sharpness`; High Realm Mono generates extra `sharpness` when playing Metal abilities.*

| Realm | ID | Name | Cost | Target | Archetype | Description |
|---|---|---|---|---|---|---|
| 1 | `metal_r1_iron_cleave` | Iron Cleave | 1 Metal | Single Enemy | Low | Deal **8** Attack damage. *(Score: `8 - 1 Qi - 1 Elem = 6`)* |
| 1 | `metal_r1_tempered_guard` | Tempered Guard | 1 Metal | Self | Low (Creation) | Gain **4** Block and **5** `sharpness`. *(Score: `3 + 5 - 1 Qi - 1 Elem = 6`)* |
| 2 | `metal_r2_piercing_lance` | Piercing Lance | 2 Metal | Single Enemy | Low | Deal **13** Attack damage. *(Score: `13 - 2 Qi - 1 Elem = 10`)* |
| 2 | `metal_r2_honed_bastion` | Honed Bastion | 1 Metal, 1 Any | Self | Low (Creation) | Gain **8** Block and **7** `sharpness`. *(Score: `6 + 7 - 2 Qi - 1 Elem = 10`)* |
| 3 | `metal_r3_forged_cleaver` | Forged Cleaver | 2 Metal, 1 Any | Single Enemy | Bridge | Gain **8** Block and **4** `sharpness`, then deal **10** Attack damage. *(Score: `6 + 4 + 10 - 3 Qi - 1 Elem = 16`)* |
| 3 | `metal_r3_keen_resonance` | Keen Resonance | 2 Metal | Self | Bridge | Gain **13** `sharpness`. If your previous active ability ID contains `"metal"`, gain **8** more `sharpness`. *(Score: `13 + 8 - 2 Cond - 2 Qi - 1 Elem = 16`)* |
| 4 | `metal_r4_earth_tempered_edge` | Earth-Tempered Edge | 2 Metal, 1 Earth | Self | Creation | Gain **12** Block, then consume all current Block via `scaled_effect` (`consumeMetric: true`) to gain `sharpness` at a **1:1** ratio. |
| 4 | `metal_r4_silver_resonance` | Silver Resonance | 3 Metal | Self | Mono | Gain **8** `sharpness`. Apply a lingering effect (3 turns): whenever you activate a Metal ability (`ABILITY_ELEMENT_IS`), gain **6** `sharpness`. |
| 5 | `metal_r5_bastion_recast` | Bastion Recast | 3 Metal, 1 Earth | Single Enemy | Creation | Consume all current Block via `scaled_effect` to gain `sharpness` at a **1.5×** ratio, then deal **22** Attack damage. |
| 5 | `metal_r5_severing_zenith` | Severing Zenith | 4 Metal | Single Enemy | Mono | Gain **14** `sharpness` (plus **10** more if your previous active ability ID contains `"metal"`), then deal **26** Attack damage. |

---

## 2. Water
*Identity: Healing & health manipulation; Low Realm gains flat HP when dealing damage and shares Metal's single-hit focus; High Realm Creation (`Metal → Water`) gains HP / Max HP from the single biggest HP decrease any enemy has suffered in combat (persisting after defeat); High Realm Mono spends HP and Max HP as an offensive resource.*

| Realm | ID | Name | Cost | Target | Archetype | Description |
|---|---|---|---|---|---|---|
| 1 | `water_r1_dew_strike` | Dew Strike | 1 Water | Single Enemy | Low | Gain a lingering buff (2 triggers): whenever you deal damage, heal **3** HP. Then deal **4** Attack damage. *(Score: `6 + 4 - 2 Cond - 1 Qi - 1 Elem = 6`)* |
| 1 | `water_r1_tidal_lance` | Tidal Lance | 1 Water | Single Enemy | Low (Creation) | Gain **2** `sharpness`, deal **4** Attack damage, and heal **2** HP. *(Score: `2 + 4 + 2 - 1 Qi - 1 Elem = 6`)* |
| 2 | `water_r2_siphon_wave` | Siphon Wave | 2 Water | Single Enemy | Low | Gain a lingering buff (1 trigger): when you deal damage, heal **7** HP. Then deal **8** Attack damage. *(Score: `7 + 8 - 2 Cond - 2 Qi - 1 Elem = 10`)* |
| 2 | `water_r2_surging_spring` | Surging Spring | 1 Water, 1 Any | Self | Low | Heal **7** HP and gain **8** Block. *(Score: `7 + 6 - 2 Qi - 1 Elem = 10`)* |
| 3 | `water_r3_crimson_undertow` | Crimson Undertow | 2 Water | Single Enemy | Bridge (Mono) | Lose **4** HP, then deal **23** Attack damage. *(Score: `23 - 4 SelfHP - 2 Qi - 1 Elem = 16`)* |
| 3 | `water_r3_mirror_tide` | Mirror Tide | 2 Water, 1 Any | Single Enemy | Bridge | Gain a lingering buff (2 triggers): whenever you deal damage, heal **5** HP. Then deal **12** Attack damage. *(Score: `10 + 12 - 2 Cond - 3 Qi - 1 Elem = 16`)* |
| 4 | `water_r4_echo_of_ruin` | Echo of Ruin | 2 Water, 1 Metal | Self | Creation | Increase your Max HP by **50%** of `MAX_ENEMY_HP_LOSS` (even if defeated), then heal **100%** of that amount. |
| 4 | `water_r4_blood_tide_surge` | Blood Tide Surge | 3 Water | Single Enemy | Mono | Lose **15%** of your Max HP, then deal Attack damage equal to **40%** of your Max HP. |
| 5 | `water_r5_oceanic_imprint` | Oceanic Imprint | 3 Water, 1 Metal | Self | Creation | Gain **1** `next_heal_damage`, then increase your Max HP by **100%** of `MAX_ENEMY_HP_LOSS` and heal **100%** of that amount. |
| 5 | `water_r5_abyssal_sacrifice` | Abyssal Sacrifice | 4 Water | All Enemies | Mono | Permanently reduce your Max HP for this combat by **20%**, then deal Attack damage to all enemies equal to **60%** of your Max HP. |

---

## 3. Wood
*Identity: Multi-hit & `strength`; Low Realm features healing (`Water → Wood`); High Realm Creation triggers conditional follow-up attacks based on healing or enemy negative statuses; High Realm Mono stacks `strength`.*

| Realm | ID | Name | Cost | Target | Archetype | Description |
|---|---|---|---|---|---|---|
| 1 | `wood_r1_sprout_salve` | Sprout Salve | 1 Wood | Self | Low (Creation) | Heal **8** HP. *(Score: `8 - 1 Qi - 1 Elem = 6`)* |
| 1 | `wood_r1_triple_thorns` | Triple Thorns | 1 Wood | Single Enemy | Low | Deal **2** Attack damage **3 times**. *(Score: `6 + 2 Hits - 1 Qi - 1 Elem = 6`)* |
| 2 | `wood_r2_ironbark_sap` | Ironbark Sap | 1 Wood, 1 Any | Self | Low | Heal **9** HP and gain **2** `strength`. *(Score: `9 + 4 - 2 Qi - 1 Elem = 10`)* |
| 2 | `wood_r2_briar_flurry` | Briar Flurry | 2 Wood | Single Enemy | Low | Heal **2** HP, then deal **3** Attack damage **3 times**. *(Score: `2 + 9 + 2 Hits - 2 Qi - 1 Elem = 10`)* |
| 3 | `wood_r3_verdant_vigor` | Verdant Vigor | 2 Wood, 1 Any | Single Enemy | Bridge (Mono) | Gain **3** `strength`, then deal **4** Attack damage **3 times**. *(Score: `6 + 12 + 2 Hits - 3 Qi - 1 Elem = 16`)* |
| 3 | `wood_r3_dew_blossom_lash` | Dew-Blossom Lash | 2 Wood | Single Enemy | Bridge (Creation) | Heal **7** HP and deal **6** Attack damage. If your previous active ability ID contains `"water"`, deal **7** bonus Attack damage. *(Score: `7 + 6 + 7 + 1 Hit - 2 Cond - 2 Qi - 1 Elem = 16`)* |
| 4 | `wood_r4_nourishing_vine` | Nourishing Vine | 2 Wood, 1 Water | Single Enemy | Creation | Deal **7** Attack damage **2 times**. Deal **7** follow-up Attack damage if you healed `>= 6` HP this turn, and **7** follow-up Attack damage if the target has `>= 1` negative status type. |
| 4 | `wood_r4_ancestral_growth` | Ancestral Growth | 3 Wood | Self | Mono | Gain **6** `strength`. Apply a lingering effect (3 turns): at turn start, gain **3** `strength`. |
| 5 | `wood_r5_worldtree_cascade` | Worldtree Cascade | 3 Wood, 1 Water | Single Enemy | Creation | Heal **12** HP and deal **8** Attack damage **2 times**. Deal **8** follow-up Attack damage for each met condition: healed `>= 10` HP this turn, target has `>= 1` negative status type, target has `>= 2` negative status types. |
| 5 | `wood_r5_thousand_boughs` | Thousand Boughs | 4 Wood | Single Enemy | Mono | Gain **6** `strength`, then deal **5** Attack damage **5 times**. |

---

## 4. Fire
*Identity: Direct HP drain; Low Realm mixes attacks with enemy HP drain or self-HP drain (`Wood → Fire` multi-hit overlap); High Realm Creation converts outgoing Attacks into Direct HP drain; High Realm Mono shrinks enemy Max HP when draining HP.*

| Realm | ID | Name | Cost | Target | Archetype | Description |
|---|---|---|---|---|---|---|
| 1 | `fire_r1_cinder_siphon` | Cinder Siphon | 1 Fire | Single Enemy | Low | Deal **5** Attack damage and drain **2** HP directly from the target. *(Score: `5 + 3 - 1 Qi - 1 Elem = 6`)* |
| 1 | `fire_r1_bloodspark_twin` | Bloodspark Twin | 1 Fire | Single Enemy | Low (Creation) | Drain **3** HP from yourself, then deal **5** Attack damage **2 times**. *(Score: `10 + 1 Hit - 3 SelfHP - 1 Qi - 1 Elem = 6`)* |
| 2 | `fire_r2_searing_leech` | Searing Leech | 2 Fire | Single Enemy | Low | Deal **4** Attack damage, drain **4** HP from the target, and heal **3** HP. *(Score: `4 + 6 + 3 - 2 Qi - 1 Elem = 10`)* |
| 2 | `fire_r2_immolating_lash` | Immolating Lash | 1 Fire, 1 Any | Single Enemy | Low | Drain **4** HP from yourself, deal **5** Attack damage, and drain **8** HP from the target. *(Score: `5 + 12 - 4 SelfHP - 2 Qi - 1 Elem = 10`)* |
| 3 | `fire_r3_crimson_pyre` | Crimson Pyre | 2 Fire, 1 Any | Single Enemy | Bridge | Drain **5** HP from yourself, deal **6** Attack damage **2 times**, and drain **8** HP from the target. *(Score: `12 + 1 Hit + 12 - 5 SelfHP - 3 Qi - 1 Elem = 16`)* |
| 3 | `fire_r3_blazing_siphon` | Blazing Siphon | 2 Fire | Single Enemy | Bridge | Deal **7** Attack damage, drain **6** HP from the target, and heal **3** HP. *(Score: `7 + 9 + 3 - 2 Qi - 1 Elem = 16`)* |
| 4 | `fire_r4_heartfire_brand` | Heartfire Brand | 2 Fire, 1 Wood | Single Enemy | Creation | Gain **4** stacks of `attack_to_drain` (converting outgoing calculated Attacks into Direct HP drain), then deal **5** Attack damage **3 times**. |
| 4 | `fire_r4_wither_marrow` | Wither Marrow | 3 Fire | Single Enemy | Mono | Drain **14** HP from the target, reduce their Max HP by **14**, and heal **7** HP. |
| 5 | `fire_r5_ashen_incarnation` | Ashen Incarnation | 3 Fire, 1 Wood | Single Enemy | Creation | Gain **6** stacks of `attack_to_drain` and **4** `strength`, then deal **6** Attack damage **4 times**. |
| 5 | `fire_r5_soul_incineration` | Soul Incineration | 4 Fire | Single Enemy | Mono | Gain a combat-long `ON_HP_DRAINED` hybrid lingering aura: whenever you drain enemy HP, reduce their Max HP by **100%** of `EVENT_AMOUNT`. Then drain **20** HP from the target and heal **10** HP. |

---

## 5. Earth
*Identity: Block & counter-attacking; Low Realm deals bonus damage when self Block exceeds target Block; High Realm Creation (`Fire → Earth`) gains Block from current HP or Max HP difference; High Realm Mono deals damage from current, gained, or lost Block.*

| Realm | ID | Name | Cost | Target | Archetype | Description |
|---|---|---|---|---|---|---|
| 1 | `earth_r1_stone_bulwark` | Stone Bulwark | 1 Earth | Single Enemy | Low | Gain **8** Block and deal **2** Attack damage. *(Score: `6 + 2 - 1 Qi - 1 Elem = 6`)* |
| 1 | `earth_r1_heavy_slam` | Heavy Slam | 1 Earth | Single Enemy | Low | Deal **5** Attack damage. If you have more Block than the target, deal **4** bonus Attack damage. *(Score: `5 + 4 + 1 Hit - 2 Cond - 1 Qi - 1 Elem = 6`)* |
| 2 | `earth_r2_crag_crush` | Crag Crush | 1 Earth, 1 Any | Single Enemy | Low | Gain **4** Block and deal **6** Attack damage. If you have more Block than the target, deal **5** bonus Attack damage. *(Score: `3 + 6 + 5 + 1 Hit - 2 Cond - 2 Qi - 1 Elem = 10`)* |
| 2 | `earth_r2_thorned_bastion` | Thorned Bastion | 2 Earth | Self | Low | Gain **12** Block. Apply a lingering counter (2 triggers): when hit before Block, deal **3** Effect damage to the attacker. *(Score: `9 + 6 - 2 Cond - 2 Qi - 1 Elem = 10`)* |
| 3 | `earth_r3_granite_counter` | Granite Counter | 2 Earth, 1 Any | Self | Bridge | Gain **16** Block. Apply a lingering counter (2 triggers): when hit before Block, deal **5** Effect damage to the attacker. *(Score: `12 + 10 - 2 Cond - 3 Qi - 1 Elem = 16`)* |
| 3 | `earth_r3_faultline_smash` | Faultline Smash | 2 Earth | Single Enemy | Bridge | Gain **8** Block and deal **8** Attack damage. If you have more Block than the target, deal **6** bonus Attack damage. *(Score: `6 + 8 + 6 + 1 Hit - 2 Cond - 2 Qi - 1 Elem = 16`)* |
| 4 | `earth_r4_tectonic_equilibrium` | Tectonic Equilibrium | 2 Earth, 1 Fire | Single Enemy | Creation | Gain **8** Block, plus Block equal to **100%** of `CURRENT_HP_DIFF` between you and the target. |
| 4 | `earth_r4_avalanche_stance` | Avalanche Stance | 3 Earth | Self | Mono | Gain **14** Block. For **3** turns (`ON_BLOCK_GAINED` & `ON_BLOCK_LOST`), whenever you gain or lose Block, deal **50%** of `EVENT_AMOUNT` as Effect damage to a random enemy. |
| 5 | `earth_r5_cinderstone_citadel` | Cinderstone Citadel | 3 Earth, 1 Fire | Single Enemy | Creation | Drain **10** HP from the target and reduce their Max HP by **10**, then gain Block equal to **100%** of `MAX_HP_DIFF` plus **100%** of `CURRENT_HP_DIFF`. |
| 5 | `earth_r5_continental_shatter` | Continental Shatter | 4 Earth | Single Enemy | Mono | Gain **16** Block, then consume all current Block via `scaled_effect` (`consumeMetric: true`) to deal **150%** of that Block as Attack damage. |

---

## 6. Sword
*Identity: Non-elemental; Low Realm focuses on high hit counts + `next_attack_damage`; Bridge converts `next_attack_damage` into Qi; High Realm scales damage and defense off total stored Qi.*

| Realm | ID | Name | Cost | Target | Archetype | Description |
|---|---|---|---|---|---|---|
| 1 | `sword_r1_triple_thrust` | Triple Thrust | 2 Any | Single Enemy | Low | Deal **2** Attack damage **3 times**. *(Score: `6 + 2 Hits - 2 Qi = 6`)* |
| 1 | `sword_r1_sheathed_poise` | Sheathed Poise | 1 Any | Self | Low | Gain **4** `next_attack_damage` and **4** Block. *(Score: `4 + 3 - 1 Qi = 6`)* |
| 2 | `sword_r2_gale_flurry` | Gale Flurry | 1 Any | Single Enemy | Low | Deal **2** Attack damage **4 times**. *(Score: `8 + 3 Hits - 1 Qi = 10`)* |
| 2 | `sword_r2_edge_focus` | Edge Focus | 1 Any | Self | Low | Gain **8** `next_attack_damage` and **4** Block. *(Score: `8 + 3 - 1 Qi = 10`)* |
| 3 | `sword_r3_intent_siphon` | Intent Siphon | 1 Any | Self | Bridge | Gain **6** `next_attack_damage` and **12** Block, then draw **1** Qi per **3** stacks of `next_attack_damage` on yourself via `scaled_effect` (baseline draws `2` Qi). *(Score: `6 + 9 - (-1 NetQi) = 16`)* |
| 3 | `sword_r3_phantom_barrage` | Phantom Barrage | 2 Any | Single Enemy | Bridge | Gain **4** Block, then deal **3** Attack damage **4 times**. *(Score: `3 + 12 + 3 Hits - 2 Qi = 16`)* |
| 4 | `sword_r4_qi_condensation_cut` | Qi Condensation Cut | 3 Any | Single Enemy | Bridge / High | Consume all `next_attack_damage` (`consumeMetric: true`) to draw **1** Qi per **2** stacks consumed, then deal Attack damage equal to **3×** your `TOTAL_QI`. |
| 4 | `sword_r4_reservoir_aegis` | Reservoir Aegis | 3 Any | Self | High | Draw **3** Qi, gain Block equal to **2×** your `TOTAL_QI`, and gain **1** `next_attack_damage` per stored Qi. |
| 5 | `sword_r5_myriad_qi_cleave` | Myriad Qi Cleave | 4 Any | All Enemies | High | Deal Attack damage to all enemies equal to **4×** your `TOTAL_QI`. |
| 5 | `sword_r5_celestial_sword_array` | Celestial Sword Array | 4 Any | Single Enemy | High | Draw **4** Qi, then deal Attack damage equal to **2×** your `TOTAL_QI` **3 times**. |

---

## 7. Body
*Identity: Non-elemental; strong early tempo via self-HP loss trading into high base stats and `ferocity`; High Realm spends `ferocity` (`SELF_HAS_LINGERING` + `remove_lingering`) as a spellcasting resource to trigger bonus effects.*

| Realm | ID | Name | Cost | Target | Archetype | Description |
|---|---|---|---|---|---|---|
| 1 | `body_r1_reckless_tackle` | Reckless Tackle | 1 Any | Single Enemy | Low | Lose **3** HP, then deal **10** Attack damage. *(Score: `10 - 3 SelfHP - 1 Qi = 6`)* |
| 1 | `body_r1_boiling_blood` | Boiling Blood | 1 Any | Self | Low | Lose **2** HP, gain **3** `ferocity`, and gain **4** Block. *(Score: `6 + 3 - 2 SelfHP - 1 Qi = 6`)* |
| 2 | `body_r2_bloodied_haymaker` | Bloodied Haymaker | 2 Any | Single Enemy | Low | Lose **4** HP, gain **1** `ferocity`, and deal **14** Attack damage. *(Score: `2 + 14 - 4 SelfHP - 2 Qi = 10`)* |
| 2 | `body_r2_savage_temper` | Savage Temper | 1 Any | Self | Low | Lose **3** HP, gain **4** `ferocity`, and gain **8** Block. *(Score: `8 + 6 - 3 SelfHP - 1 Qi = 10`)* |
| 3 | `body_r3_marrow_crush` | Marrow Crush | 2 Any | Single Enemy | Bridge | Lose **6** HP, gain **2** `ferocity`, and deal **20** Attack damage. *(Score: `4 + 20 - 6 SelfHP - 2 Qi = 16`)* |
| 3 | `body_r3_feral_discharge` | Feral Discharge | 2 Any | Single Enemy | Bridge | Deal **14** Attack damage. If you have `>= 2` `ferocity`, spend **2** `ferocity` to apply **2** `vulnerable` and deal **8** Effect damage. *(Score: `14 + (2 + 8 - 4 Ferocity - 2 Cond) - 2 Qi = 16`)* |
| 4 | `body_r4_primal_invocation` | Primal Invocation | 3 Any | Self | High | Lose **5** HP and gain **4** `ferocity`. If you have `>= 5` `ferocity`, spend **5** `ferocity` to draw **4** Qi and gain **18** Block. |
| 4 | `body_r4_crimson_shockwave` | Crimson Shockwave | 3 Any | Single Enemy | High | Lose **6** HP and deal **20** Attack damage. If you have `>= 3` `ferocity`, spend **3** `ferocity` to deal **16** Effect damage to all enemies and apply **2** `vulnerable` to the target. |
| 5 | `body_r5_asura_mantra` | Asura Mantra | 4 Any | Self | High | Gain **5** `ferocity`. If you have `>= 6` `ferocity`, spend **6** `ferocity` to heal **20** HP, gain **5** `strength`, and draw **3** Qi. |
| 5 | `body_r5_titan_cataclysm` | Titan Cataclysm | 4 Any | All Enemies | High | Lose **8** HP and deal **26** Attack damage to all enemies. If you have `>= 4` `ferocity`, spend **4** `ferocity` to deal **26** Attack damage to all enemies again and apply **3** `weak`. |

---

## 8. Poison
*Identity: Non-elemental; intentionally slow early game applying negative statuses (`poison`, `weak`, `vulnerable`); High Realm cashes in on negative-status conditions and immediately triggers turn-start / turn-end effects via `trigger_turn_effects`.*

| Realm | ID | Name | Cost | Target | Archetype | Description |
|---|---|---|---|---|---|---|
| 1 | `poison_r1_venom_needle` | Venom Needle | 1 Any | Single Enemy | Low | Deal **1** Attack damage and apply **3** `poison`. *(Score: `1 + 6 - 1 Qi = 6`)* |
| 1 | `poison_r1_numbing_spores` | Numbing Spores | 1 Any | Single Enemy | Low | Apply **2** `poison`, **2** `weak`, and **1** `vulnerable`. *(Score: `4 + 2 + 1 - 1 Qi = 6`)* |
| 2 | `poison_r2_corrosive_vial` | Corrosive Vial | 2 Any | Single Enemy | Low | Apply **5** `poison` and **2** `vulnerable`. *(Score: `10 + 2 - 2 Qi = 10`)* |
| 2 | `poison_r2_miasma_coat` | Miasma Coat | 2 Any | Single Enemy | Low | Gain **8** Block and apply **3** `poison`. *(Score: `6 + 6 - 2 Qi = 10`)* |
| 3 | `poison_r3_festering_fang` | Festering Fang | 2 Any | Single Enemy | Bridge | Deal **4** Attack damage and apply **5** `poison`. If the target has `>= 2` negative status types, apply **3** more `poison`. *(Score: `4 + 10 + 6 - 2 Cond - 2 Qi = 16`)* |
| 3 | `poison_r3_self_brewed_blight` | Self-Brewed Blight | 1 Any | Single Enemy | Bridge | Apply **2** `weak` to yourself, gain **4** Block, and apply **8** `poison` to the target. *(Score: `16 + 3 - 2 SelfDebuff - 1 Qi = 16`)* |
| 4 | `poison_r4_virulent_rupture` | Virulent Rupture | 3 Any | Single Enemy | High | Apply **7** `poison`, then immediately trigger the target's `TURN_START` effects. If the target has `>= 3` negative status types, trigger `TURN_START` effects a second time. |
| 4 | `poison_r4_plague_harvest` | Plague Harvest | 3 Any | Single Enemy | High | Transfer **2** random negative statuses from yourself to the target, apply **5** `poison`, and deal **6** Effect damage per negative status type on the target (`NEGATIVE_STATUS_TYPES`). |
| 5 | `poison_r5_accelerated_necrosis` | Accelerated Necrosis | 4 Any | All Enemies | High | Apply **10** `poison` and **3** `vulnerable` to all enemies, then immediately trigger both `TURN_START` and `TURN_END` effects on all enemies. |
| 5 | `poison_r5_terminal_outbreak` | Terminal Outbreak | 4 Any | Single Enemy | High | Apply **8** `poison`. If the target has `>= 2` negative status types, double its `poison` stacks via `scaled_effect`. Then immediately trigger `poison`'s `TURN_START` tick **2 times**. |

---

## 9. Spirit
*Identity: Non-elemental per-run permanent growth ("gambler's deck" with `+3` stat-budget penalty in Realms 1–3). Nodes grant **`Sublimity`** (flat heal/defend), Combats grant **`Adamance`** (flat Effect damage in low realms; flat Attack bonus in high realms), and Floors grant **`Transcendance`** (effect repeats in high realms only via `scaled_effect.repeatMetric`), each capped at `+1` global stack per completion while a matching low-realm card is equipped. High-Realm cards also gain individual permanent `%` bonuses via `runGrowth`.*

| Realm | ID | Name | Cost | Target | Archetype | Description |
|---|---|---|---|---|---|---|
| 1 | `spirit_r1_pilgrim_meditation` | Pilgrim's Meditation | 1 Any | Self | Low (`Sublimity` Seed) | **While equipped:** `+1 Sublimity` on node completion. Gain **4** Block (`+0.5× Sublimity`) and heal **1** HP (`+0.5× Sublimity`). *(Base Score: `3 + 1 + 3 Spirit - 1 Qi = 6`)* |
| 1 | `spirit_r1_tempered_spark` | Tempered Spark | 1 Any | Single Enemy | Low (`Adamance` Seed) | **While equipped:** `+1 Adamance` on combat completion. Deal **4** Effect damage (`+0.5× Adamance`). *(Base Score: `4 + 3 Spirit - 1 Qi = 6`)* |
| 1 | `spirit_r1_dormant_vessel` | Dormant Vessel | 1 Any | Single Enemy | Low (`Transcendance` Seed) | **While equipped:** `+1 Transcendance` on floor completion. Deal **4** Attack damage (does not scale off `Transcendance` itself; held to seed high-realm payoffs). *(Base Score: `4 + 3 Spirit - 1 Qi = 6`)* |
| 2 | `spirit_r2_serene_aegis` | Serene Aegis | 2 Any | Self | Low (`Sublimity`) | **While equipped:** `+1 Sublimity` on node completion. Gain **8** Block (`+1.0× Sublimity`) and heal **3** HP (`+0.5× Sublimity`). *(Base Score: `6 + 3 + 3 Spirit - 2 Qi = 10`)* |
| 2 | `spirit_r2_unyielding_bolt` | Unyielding Bolt | 2 Any | Single Enemy | Low (`Adamance`) | **While equipped:** `+1 Adamance` on combat completion. Deal **9** Effect damage (`+1.0× Adamance`). *(Base Score: `9 + 3 Spirit - 2 Qi = 10`)* |
| 3 | `spirit_r3_tranquil_sanctuary` | Tranquil Sanctuary | 2 Any | Self | Bridge (`Sublimity`) | **While equipped:** `+1 Sublimity` on node completion. Gain **12** Block (`+1.0× Sublimity`) and heal **6** HP (`+1.0× Sublimity`). *(Base Score: `9 + 6 + 3 Spirit - 2 Qi = 16`)* |
| 3 | `spirit_r3_crucible_pulse` | Crucible Pulse | 2 Any | Single Enemy | Bridge (`Adamance`) | **While equipped:** `+1 Adamance` on combat completion. Gain **4** Block and deal **12** Effect damage (`+1.0× Adamance`). *(Base Score: `3 + 12 + 3 Spirit - 2 Qi = 16`)* |
| 4 | `spirit_r4_adamant_judgement` | Adamant Judgement | 3 Any | Single Enemy | High (`Adamance`) | **Individual growth:** Permanently gains **+8%** potency per combat completed, and **+12%** when this ability defeats an enemy. Deal **14** Attack damage (`+1.0× Adamance` flat Attack bonus), multiplied by this card's permanent `%` bonus. |
| 4 | `spirit_r4_echoing_epiphany` | Echoing Epiphany | 3 Any | Single Enemy | High (`Transcendance` + `Sublimity`) | **Individual growth:** Permanently gains **+5%** potency per node completed. Gain **8** Block (`+0.5× Sublimity`), heal **6** HP (`+0.5× Sublimity`), and deal **10** Attack damage — **repeated `0.5× Transcendance` extra times** (floored). |
| 5 | `spirit_r5_transcendent_recursion` | Transcendent Recursion | 4 Any | Single Enemy | High (`Transcendance` + `Adamance`) | **Individual growth:** Permanently gains **+25%** potency per floor completed and **+5%** per combat completed. Deal **12** Attack damage (`+0.75× Adamance` flat Attack bonus) and draw **1** Qi — **repeated `1.0× Transcendance` extra times**. |
| 5 | `spirit_r5_apotheosis_decree` | Apotheosis Decree | 4 Any | All Enemies | High (All 3 Aspects) | **Individual growth:** Permanently gains **+10%** potency per combat completed, plus **+15%** if you end combat above **80% HP**. Deal **16** Attack damage to all enemies (`+1.0× Adamance`), gain **12** Block (`+0.5× Sublimity`), and heal **8** HP (`+0.5× Sublimity`) — **repeated `0.5× Transcendance` extra times**. |

