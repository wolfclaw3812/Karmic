# Balance TODO

- [ ] **Review max HP increases between Realms (Breakthrough scaling)**
  - Current baseline doubles `maxHP` on every Breakthrough (`55 → 110 → 220 → 440 → 880`, `16×` total) while base Qi draw scales `6×` (`4 → 8 → 12 → 16 → 24`).
  - Decide whether to keep `×2` Breakthrough HP scaling (requiring `~2.5×–3×` damage/Qi growth plus strong synergy scaling across Realms) or flatten the multiplier (e.g., `×1.5`–`×1.6`, landing closer to `~350–500` HP at Realm 5) so lower-Realm cards stay relevant longer.
- [ ] **Bring damage scaling in line across Realms and styles**
  - Align flat-number Realm 4–5 cards with scaling cards (`% Max HP`, `TOTAL_QI`, multi-hit `strength`, `sharpness`, `attack_to_drain`) so damage/Qi targets match enemy HP pools and desired combat length (~3–4 turns).
  - Audit outliers (e.g., flat Realm 5 cards dropping below Realm 1's `~8` dmg/Qi vs. `% Max HP` cards like `60%` Max HP AoE hitting `500+` at `880` HP).
  - Re-check Fire's self-damage budget ratio (`-1` vs. higher payoff) and Water's sustain/permanent `+1` max HP guardrails once HP and damage curves are locked in.
