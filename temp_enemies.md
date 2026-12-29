# Temporary Realm 1 Enemies Reference (`temp_enemies.json`)

This document describes all **12 prototype Realm 1 enemies** (`id: 101–112`) and their **30 new `enemy_r1_*` abilities** defined in [`temp_enemies.json`](./temp_enemies.json).

---

## Design Constraints & Safety Guarantees

Every enemy in [`temp_enemies.json`](./temp_enemies.json) strictly satisfies both hard Realm 1 bounds:

- **Max HP `<= 30`:** Ranges from **15 HP** (fragile Fire glass cannon) to **30 HP** (slow Earth tank).
- **Max Damage per Turn `<= 6`:** Enforced structurally by explicit AI state machines. Every enemy transitions into a `"mode": "PRIORITY", "rules": []` turn-end state (`done` or `rest_*`) after executing its attack/combo for the turn, then resets on `TURN_START`. Because empty `PRIORITY` states terminate the enemy's turn immediately, banked Qi from previous turns can never cause an enemy to chain multiple attacks above 6 damage in a single turn.
- **No Unbounded Scaling:** Buffs (`sharpness`, `next_attack_damage`, `pierce`) are consumed on the next attack, and `poison` is gated behind `targetMissingStatus: "poison"` so combined turn pressure stays within 6 damage.
- **Engine & Schema Compatibility:** [`temp_enemies.json`](./temp_enemies.json) contains both `"enemies"` (matching [`data/schemas/enemies.schema.json`](./data/schemas/enemies.schema.json) and `EnemyTemplateLoader`) and `"abilities"` (matching `ContentLoader.loadAbilities`), so it can be loaded directly or merged into [`data/enemies.json`](./data/enemies.json) and [`data/abilities.json`](./data/abilities.json).

---

## Enemy Roster Overview

| ID | Name | HP | Speed | Qi/Turn | Roots (M/W/Wa/F/E) | Max Dmg/Turn | Archetype / Role |
|---:|---|---:|---:|---:|---|---:|---|
| 101 | **Stray Wild Dog** | 16 | 10 | 1 | 1 / 1 / 1 / 1 / 1 | **4** | Fast pack skirmisher; light bites and occasional `weak` |
| 102 | **Village Desperado** | 24 | 10 | 2 | 1 / 1 / 1 / 1 / 1 | **6** | Guard-and-swing bandit; trades between Buckler+Club (4 dmg) and Wild Heave (6 dmg) |
| 103 | **Crag Shell Turtle** | 30 | 10 | 2 | 1 / 0 / 0 / 1 / 4 | **6** | Slow Earth tank; starts with Block and punishes low-Block targets |
| 104 | **Iron Needle Mantis** | 18 | 10 | 2 | 4 / 0 / 1 / 0 / 1 | **6** | Fast Metal duelist; hones `sharpness` into a clean 6-damage slash |
| 105 | **Mist Pond Toad** | 26 | 10 | 2 | 1 / 1 / 4 / 0 / 0 | **4** | Water sustain bruiser; lifesteal spit and self-heal when wounded |
| 106 | **Bramble Vine Imp** | 22 | 10 | 2 | 0 / 4 / 1 / 1 / 0 | **6** | Wood multi-hitter (`2 × 3`); teaches Block & multi-hit interactions |
| 107 | **Ember Wisp** | 15 | 10 | 2 | 0 / 1 / 0 / 4 / 1 | **5** | Fragile Fire glass cannon; bypasses Block with direct HP drain |
| 108 | **Outer-Sect Sword Novice** | 25 | 10 | 1 | 1 / 1 / 1 / 1 / 1 | **6** | 2-turn Sword rhythm: sheaths for Block + `next_attack_damage`, then strikes for 6 |
| 109 | **Scarred Pit Brawler** | 28 | 10 | 1 | 1 / 1 / 1 / 1 / 1 | **6** | Body-style brawler; burns own HP for 6-damage charges while healthy |
| 110 | **Swamp Venom Centipede** | 20 | 10 | 2 | 0 / 2 / 2 / 0 / 1 | **4** *(+2 poison)* | Poison skirmisher; applies capped 2 `poison`, curls for Block + `weak`, and chips |
| 111 | **Wayward Crossbow Scout** | 18 | 10 | 1 | 1 / 1 / 1 / 1 / 1 | **5** | 2-turn ranged rhythm: winds crossbow for `pierce`, then fires a 5-damage piercing bolt |
| 112 | **Roadside Talisman Acolyte** | 22 | 10 | 2 | 1 / 1 / 1 / 1 / 1 | **4** | Debuffer/support; applies `vulnerable`, wards itself, and deals Effect damage |

---

## Detailed Enemy Behavior

### 101. Stray Wild Dog
- **Stats:** 16 HP | 10 Speed | 1 Qi/turn | Balanced Roots (`1/1/1/1/1`)
- **Behavior:** Uses a weighted AI (`3:1`) favoring **Snapping Bite** (4 Attack damage) over **Low Growl** (3 Block + 1 `weak`, only if the player does not already have `weak`). Great as an opening solo fight or paired in a 2-enemy pack.
- **Max Damage / Turn:** **4**

### 102. Village Desperado
- **Stats:** 24 HP | 10 Speed | 2 Qi/turn | Balanced Roots (`1/1/1/1/1`)
- **Behavior:** If his Block is below 4 and he has 2 Qi, he executes the **Shoddy Buckler → Club Swing** combo (+5 Block, 4 Attack damage). Otherwise, he swings **Wild Heave** (6 Attack damage) or falls back to **Club Swing** (4 Attack damage).
- **Max Damage / Turn:** **6**

### 103. Crag Shell Turtle
- **Stats:** 30 HP | 10 Speed | 2 Qi/turn | Earth Roots (`EARTH: 4, METAL: 1, FIRE: 1`)
- **Passive:** **Stone Hide** — starts combat with **4 Block**.
- **Behavior:** When Block is below 5 and it has Earth Qi, it casts **Shell Fortify** (+7 Block, max once per turn), then attacks with **Pebble Ram** (3 Attack damage, plus 3 bonus Attack damage if it has more Block than the player). Encourages the player to break its Block or guard higher.
- **Max Damage / Turn:** **6** (`3 + 3` conditional bonus)

### 104. Iron Needle Mantis
- **Stats:** 18 HP | 10 Speed | 2 Qi/turn | Metal Roots (`METAL: 4, WATER: 1, EARTH: 1`)
- **Behavior:** When it draws Metal Qi, it plays the **Hone Blades → Needle Slash** combo (+3 Block, +2 `sharpness`, then 4 + 2 = 6 Attack damage, consuming all `sharpness`). Without Metal Qi, it falls back to **Needle Slash** (4 Attack damage).
- **Max Damage / Turn:** **6** (`4 + 2 sharpness`)

### 105. Mist Pond Toad
- **Stats:** 26 HP | 10 Speed | 2 Qi/turn | Water Roots (`WATER: 4, METAL: 1, WOOD: 1`)
- **Behavior:** When below 65% HP (16 HP or less), prioritizes **Mist Soak** (+5 HP, +3 Block, 2-turn cooldown). Otherwise attacks with **Dew Spit** (4 Attack damage, heals 2 HP) if it has Water Qi, or **Tongue Lash** (4 Attack damage).
- **Max Damage / Turn:** **4**

### 106. Bramble Vine Imp
- **Stats:** 22 HP | 10 Speed | 2 Qi/turn | Wood Roots (`WOOD: 4, WATER: 1, FIRE: 1`)
- **Behavior:** When below 55% HP, heals with **Sap Mend** (+4 HP, 2-turn cooldown). Otherwise unleashes **Thorn Flurry** (`2 × 3 = 6` Attack damage) with Wood Qi, or **Twig Jab** (`2 × 2 = 4` Attack damage) without Wood Qi.
- **Max Damage / Turn:** **6** (`2 × 3` hits)

### 107. Ember Wisp
- **Stats:** 15 HP | 10 Speed | 2 Qi/turn | Fire Roots (`FIRE: 4, WOOD: 1, EARTH: 1`)
- **Behavior:** Zero Block or healing, true to Fire's identity. Uses **Cinder Leech** (3 Attack damage + 2 Direct HP drain that bypasses Block) whenever it has Fire Qi, or **Spark Flick** (4 Attack damage) otherwise. Rewards bursting it down quickly.
- **Max Damage / Turn:** **5** (`3 Attack + 2 Direct HP drain`)

### 108. Outer-Sect Sword Novice
- **Stats:** 25 HP | 10 Speed | 1 Qi/turn | Balanced Roots (`1/1/1/1/1`)
- **Behavior:** Alternates cleanly on a 2-turn state machine:
  1. **Stance Turn:** Casts **Sheathed Stance** (+3 `next_attack_damage`, +5 Block) — 0 damage.
  2. **Strike Turn:** Casts **Novice Draw Cut** (3 base + 3 `next_attack_damage` = 6 Attack damage).
- **Max Damage / Turn:** **6** (every other turn)

### 109. Scarred Pit Brawler
- **Stats:** 28 HP | 10 Speed | 1 Qi/turn | Balanced Roots (`1/1/1/1/1`)
- **Behavior:** Mirrors the Body style. While above 35% HP, uses **Reckless Charge** (loses 2 HP to deal 6 Attack damage). Once bloodied (`<= 35% HP`), switches to **Bruiser Guard** (+4 Block, 3 Attack damage).
- **Max Damage / Turn:** **6**

### 110. Swamp Venom Centipede
- **Stats:** 20 HP | 10 Speed | 2 Qi/turn | Wood/Water Roots (`WOOD: 2, WATER: 2, EARTH: 1`)
- **Behavior:** Opens with **Venom Nip** (3 Attack damage + 2 `poison`) only when the player does not already have `poison`. While the player is poisoned, it alternates between **Chitin Curl** (+6 Block, 1 `weak`, 2-turn cooldown when Block < 4) and **Mandible Snap** (4 Attack damage).
- **Max Damage / Turn:** **4** direct attack (**6** total pressure including 2 `poison` tick)

### 111. Wayward Crossbow Scout
- **Stats:** 18 HP | 10 Speed | 1 Qi/turn | Balanced Roots (`1/1/1/1/1`)
- **Behavior:** Alternates on a 2-turn state machine:
  1. **Reload Turn:** Casts **Wind Crossbow** (+1 `pierce`, +3 Block) — 0 damage.
  2. **Fire Turn:** Casts **Piercing Bolt** (5 Attack damage, ignoring Block via `pierce`).
- **Max Damage / Turn:** **5** (piercing, every other turn)

### 112. Roadside Talisman Acolyte
- **Stats:** 22 HP | 10 Speed | 2 Qi/turn | Balanced Roots (`1/1/1/1/1`)
- **Behavior:** Applies `vulnerable` with **Hex Talisman** (1 `vulnerable` + 3 Effect damage) whenever the player lacks `vulnerable`, shields with **Ward Talisman** (+6 Block, 2-turn cooldown when Block < 4), and otherwise chips with **Spark Charm** (4 Effect damage). Because `vulnerable` only amplifies Attack damage, the Acolyte stays at `<= 4` solo damage while acting as a dangerous partner in multi-enemy encounters.
- **Max Damage / Turn:** **4** (Effect damage)

---

## New Abilities Catalog (`enemy_r1_*`)

| ID | Name | Type | Cost | Target | Effects | Used By |
|---|---|---|---|---|---|---|
| `enemy_r1_snapping_bite` | Snapping Bite | ACTIVE | 1 Any | Enemy | Deal **4** Attack damage. | Stray Wild Dog |
| `enemy_r1_low_growl` | Low Growl | ACTIVE | 1 Any | Enemy | Gain **3** Block; apply **1** `weak`. | Stray Wild Dog |
| `enemy_r1_shoddy_buckler` | Shoddy Buckler | ACTIVE | 1 Any | Self | Gain **5** Block. | Village Desperado |
| `enemy_r1_club_swing` | Club Swing | ACTIVE | 1 Any | Enemy | Deal **4** Attack damage. | Village Desperado |
| `enemy_r1_wild_heave` | Wild Heave | ACTIVE | 2 Any | Enemy | Deal **6** Attack damage. | Village Desperado |
| `enemy_r1_passive_stone_hide` | Stone Hide | PASSIVE | — | Self | Start combat with **4** Block. | Crag Shell Turtle |
| `enemy_r1_shell_fortify` | Shell Fortify | ACTIVE | 1 Earth | Self | Gain **7** Block. | Crag Shell Turtle |
| `enemy_r1_pebble_ram` | Pebble Ram | ACTIVE | 1 Any | Enemy | Deal **3** Attack damage. If you have more Block than target, deal **3** bonus Attack damage. | Crag Shell Turtle |
| `enemy_r1_hone_blades` | Hone Blades | ACTIVE | 1 Metal | Self | Gain **3** Block and **2** `sharpness`. | Iron Needle Mantis |
| `enemy_r1_needle_slash` | Needle Slash | ACTIVE | 1 Any | Enemy | Deal **4** Attack damage. | Iron Needle Mantis |
| `enemy_r1_mist_soak` | Mist Soak | ACTIVE | 1 Water | Self | Heal **5** HP and gain **3** Block. | Mist Pond Toad |
| `enemy_r1_dew_spit` | Dew Spit | ACTIVE | 1 Water | Enemy | Deal **4** Attack damage and heal **2** HP. | Mist Pond Toad |
| `enemy_r1_tongue_lash` | Tongue Lash | ACTIVE | 1 Any | Enemy | Deal **4** Attack damage. | Mist Pond Toad |
| `enemy_r1_sap_mend` | Sap Mend | ACTIVE | 1 Wood | Self | Heal **4** HP. | Bramble Vine Imp |
| `enemy_r1_thorn_flurry` | Thorn Flurry | ACTIVE | 1 Wood | Enemy | Deal **2** Attack damage **3 times**. | Bramble Vine Imp |
| `enemy_r1_twig_jab` | Twig Jab | ACTIVE | 1 Any | Enemy | Deal **2** Attack damage **2 times**. | Bramble Vine Imp |
| `enemy_r1_cinder_leech` | Cinder Leech | ACTIVE | 1 Fire | Enemy | Deal **3** Attack damage and drain **2** HP directly. | Ember Wisp |
| `enemy_r1_spark_flick` | Spark Flick | ACTIVE | 1 Any | Enemy | Deal **4** Attack damage. | Ember Wisp |
| `enemy_r1_sheathed_stance` | Sheathed Stance | ACTIVE | 1 Any | Self | Gain **3** `next_attack_damage` and **5** Block. | Outer-Sect Sword Novice |
| `enemy_r1_novice_draw_cut` | Novice Draw Cut | ACTIVE | 1 Any | Enemy | Deal **3** Attack damage. | Outer-Sect Sword Novice |
| `enemy_r1_reckless_charge` | Reckless Charge | ACTIVE | 1 Any | Enemy | Lose **2** HP; deal **6** Attack damage. | Scarred Pit Brawler |
| `enemy_r1_bruiser_guard` | Bruiser Guard | ACTIVE | 1 Any | Enemy | Gain **4** Block; deal **3** Attack damage. | Scarred Pit Brawler |
| `enemy_r1_venom_nip` | Venom Nip | ACTIVE | 1 Any | Enemy | Deal **3** Attack damage and apply **2** `poison`. | Swamp Venom Centipede |
| `enemy_r1_chitin_curl` | Chitin Curl | ACTIVE | 1 Any | Enemy | Gain **6** Block; apply **1** `weak`. | Swamp Venom Centipede |
| `enemy_r1_mandible_snap` | Mandible Snap | ACTIVE | 1 Any | Enemy | Deal **4** Attack damage. | Swamp Venom Centipede |
| `enemy_r1_wind_crossbow` | Wind Crossbow | ACTIVE | 1 Any | Self | Gain **1** `pierce` and **3** Block. | Wayward Crossbow Scout |
| `enemy_r1_piercing_bolt` | Piercing Bolt | ACTIVE | 1 Any | Enemy | Deal **5** Attack damage. | Wayward Crossbow Scout |
| `enemy_r1_hex_talisman` | Hex Talisman | ACTIVE | 1 Any | Enemy | Apply **1** `vulnerable`; deal **3** Effect damage. | Roadside Talisman Acolyte |
| `enemy_r1_ward_talisman` | Ward Talisman | ACTIVE | 1 Any | Self | Gain **6** Block. | Roadside Talisman Acolyte |
| `enemy_r1_spark_charm` | Spark Charm | ACTIVE | 1 Any | Enemy | Deal **4** Effect damage. | Roadside Talisman Acolyte |
