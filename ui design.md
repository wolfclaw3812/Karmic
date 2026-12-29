# UI Design

How to fill this in:
- Write answers under each `>` line. Short notes, bullet points, and "like X but Y" are all fine.
- Write **OPEN** for anything undecided, and I'll suggest options instead of guessing.
- Write **DEFAULT** if you don't care, and I'll choose something sensible.
- Put screenshots or sketches in `HCI/mockups/` and reference them by filename (e.g., `combat_sketch.png`).
- Sizes are relative to a 1920×1080 virtual screen. Rough fractions ("left third", "bottom strip") are enough.

**Scope (first prototype):** only *where* buttons, icons, and critical information go, what each element shows, and how the player interacts with it, plus infrastructure decisions that are hard to change later. Everything is drawn as labeled white boxes. Art style, colors, fonts, animation style, and audio are deferred (see the list at the end).

---

## 0. Priorities

**Which screens should be built first?** (e.g., Combat → Map → Rewards → Title/Meta → Settings)
> Yeah that's a good order to work with. 

**Should everything get a rough, functional version before any polish? Or should one screen be fully polished first as the style reference?**
> Prototypes will do fine. Just use white boxes to represent *where* things are. 

**Must-have for a first playable version vs. polish that can wait (shaders, particles, tweening, audio, etc.):**
> It must be interactable, and nothing else. Everything can wait. 

---

## 1. Global Layout & Infrastructure

### 1.1 Layout References
**Games whose screen layouts you want to borrow from. Say what you like about each:**
> Slay the Spire 2 for the map, options, and starting menu. Mi Chang Sheng(觅长生)'s in-combat layout for the abilities and resource management system at the bottom of the screen. These refer explicitly to the layout of where everything is, not colors or design. 

**Any layout behaviors you explicitly do NOT want (e.g., hidden information, drag-only controls, too many nested menus)?**
>

### 1.2 Base Theme
**Light or dark UI overall?** (The placeholder background and box colors will match.)
> Darker UI. 

### 1.3 Localization (infrastructure)
Fonts: the default font for now. The font must include Chinese (CJK) characters from the start so Chinese text renders.

**Should element names in the UI follow the selected language (e.g., "Fire" in English, "火" in Chinese)? Or always show the Chinese character, with or without a translation?**
> Follow the selected language

**Supported languages to plan for (affects layout space and fonts):**
> Chinese

**Default language on first launch: English, Chinese, or match the system language?**
> Default to system language, and fall back to English if it's not supported. 

### 1.4 Element & Qi Cost Representation
**In placeholder form, how should an element be labeled: full word, a single character (e.g., 火), or a short abbreviation?**
> Full

**Should the 5 elements be arranged in the Wu Xing creation-cycle order (metal→water→wood→fire→earth) everywhere they're listed, or in a pentagon anywhere (Qi pool, Spirit Roots)?**
> Use a Pentagon for the Qi that is selected

**How should an ability's Qi cost read, including flexible costs? (e.g., `2 Fire + 1 Any`, `3 of one element`, or a row of per-element counts):**
> Any xN, or Fire xN will do fine

### 1.5 Common UI Elements (information only)
**Health display: bar, numbers, or both? Where is Block shown relative to HP?**
> Display health as a bar, and block as a number to the right of health, how Slay the Spire does it. 

**Ability card: full card (name + cost + description), compact tile (name + cost, description on hover), or switchable? What must be visible at a glance (name, cost, type, targeting, description)?**
> use a compact tile that shows just the icon of the ability. When mouse hovers over , it expands into a full card that details the effect, 

**Modals (Reward, Breakthrough, Pause, Dialogue): do they dim the screen underneath? How are they closed (button only, Esc, click outside)?**
> All dim the screen behind them. Pause can be closed by buttons, escape, or clicking outside. Dialogues cannot be closed, only advanced or skipped completely. Rewards and breakthroughs can be temporarily hidden, but no changes can be made otherwise. 

### 1.6 Pacing (infrastructure only)
**For the prototype, should combat show events one step at a time with a short pause (e.g., floating "-12" text), or apply results instantly?**
> apply results instantly for now. 

**Should 1× / 2× / Fast Mode be in Settings only, or also an in-combat toggle? If in-combat, where?**
> in-combat, set the speed settings to... the top right, I suppose? To the left of where the Settings button usually is. 

### 1.7 Tooltips & Information Density
**Tooltip trigger: hover with delay (how long?), instant hover, or right-click?**
> instant hover

**Nested tooltips: hovering a keyword inside a tooltip (e.g., "Vulnerable") opens a second tooltip? Should tooltips be pinnable?**
> If any keywords exist inside a tooltip, open a second window to the right of that original tooltip that provides definitions on all keywords inside the original tooltip. No pinnable tooltips. 

**Should ability descriptions show live calculated numbers (e.g., "Deal 9 (6+3 Strength)") or base values only?**
> Show live calculated numbers

**Full-detail inspect view (e.g., right-click a card or enemy for a larger panel)?**
> Yes, let's do that. For the time being, right clicking a card should dim the screen, display its art, its base effects, and leave some room around for more features later. For enemies, it should also dim the screen, and show the enemy's name, sprite, and lineup of abilities, which cannot be right clicked, only hovered over. 

### 1.8 Input
**Mouse only, or keyboard shortcuts too? List any specific bindings (e.g., 1–8 for abilities, Space for end turn, Esc for pause):**
> 1-8 to quick-select abilities, and then enter to cast the ability at the default target. if there are multiple possible targets, it chooses the first one. left and right arrow keys can be used to change the target, if multiple targets are available. Enter uses the ability. ESC opens pause menu. `[` slows the speed(down to 1x), `]` increases the speed(up to Fast)

**Controller support: yes / no / later?**
> later. 

---

## 2. Title Screen
**Layout: where the title and the menu buttons go (e.g., menu stacked bottom-left like Slay the Spire, or centered):**
> Centered, like Slay the Spire 2. 

**Menu items and order** (e.g., Continue Run, New Run, Cultivation/Upgrades, Run History, Settings, Quit):
> New, Continue, Upgrades, History, Settings, Quit

**Should "Continue Run" be hidden or greyed out when there's no run in progress?**
> Gray it out

**Show Karma/Destiny totals on the title screen? If so, where?**
> No, do not

**Starting a new run while one is in progress: confirm-and-abandon dialog, or block it?**
> Confirm-and-abandon

---

## 3. Settings Screen
**Opened as an overlay or a full screen? Reachable mid-run from the pause menu?**
> Overlay, and yes

**Layout: tabs (e.g., Video / Audio / Gameplay / Language), one scrolling list, or something else?**
> Tabs

**Options beyond window mode, resolution, volume, animation speed, and language** (e.g., text speed, tooltip delay, UI scale):
> Set text speed between slow, regular, fast, and instant. A dropdown, no slider. Tooltips are always instant. UI scale we'll figure that out later, write it down. 

**Volume sliders: master only, or separate master/music/SFX?**
> Separate sliders

**Apply instantly or require an Apply/Confirm button?**
> Require an apply/confirm button

---

## 4. Meta-Progression: Upgrade Tree
**Layout: tree direction (top-down, bottom-up, left-right, radial) and whether it pans/zooms or fits on one screen:**
> Bottom-up, and fit it on one screen. 

**Node states to distinguish (locked, available, purchased). Any extra information on a node (cost, name, icon only)?**
> Regular upgrades have Locked, Available, and Purchased state. Hidden/Active/Inactive for the difficulty modifiers. Clicking on an upgrade will show its effects in a panel on the right side of the screen, as well as what it requires and what it unlocks. 

**Purchase interaction: single click, click + confirm, or hold-to-buy?**
> Click on upgrade icon, on the panel that appears on the right, a buy button will appear at the bottom. 

**Node detail: tooltip on hover, or a side panel showing name/description/cost? If a panel, which side?**
> Side panel. Show on the right side. 

**Full refund button: placement, and should it ask for confirmation?**
> Full refund will be on the bottom left of the screen, and it should ask for confirmation, as well as stating no Destiny points will be lost. 

**Where Karma/Destiny totals are shown:**
> Destiny will be shown in the top left, Karma does not have to be shown on the upgrades screen

**Difficulty Modifiers: on this screen, on the Pre-Run screen, or a separate screen? Checkbox-style toggles in a list? Hidden or shown-but-locked before they're unlocked?**
> Icons at the top, which are hidden until they are unlocked. Then, clicking into the icon brings up the side panel, where they can be activated or deactivated. 

---

## 5. Pre-Run Setup (Spirit Roots & Talents)
**One combined screen, or separate steps (Roots → Talents → Confirm)?**
> Talents and rerolling should be on the left of the screen, roots should be on the right,  no confirm button. All on the same screen. 

**Layout: where Spirit Roots, Talents, reroll buttons, Karma total, and "Begin Run" go:**
> Karma total: top right. Spirit root graph on the right side, talents on the left, reroll buttons just below the respective talents and spirit root graphs. Begin run at the very bottom of the screen. 

**Spirit Root display: 5 bars, pentagon/radar chart, or 5 boxes with numbers?**
> A pentagonal radar chart, and when hovering over the radar chart, a small tooltip appears to show the numerical values of each spirit root. 

**Lock control: a lock toggle on each root/talent, or click the root/talent itself to lock it?**
> A small lock button should appear next to each talent, and outside each point on the pentagonal radar chart that locks the relevant root/talent. 

**Reroll button: show the cost on the button? What happens when the player can't afford it (greyed out, hidden, error message)?**
> Show cost, and if the player can't afford it, gray out the button. 

**Talent display: what's shown per talent (name, rarity, description)? Description always visible or on hover?**
> The color of the talent's background will describe its rarity, and the name will be shown. Hovering over will show description. 

**Show the game seed? Allow entering a custom seed?**
> Show the seed. Allow entering a custom seed. 

**"Begin Run" button: placement, and should it ask for confirmation?**
> At the bottom, center of the screen, and ask for confirmation. 

---

## 6. Run History
**List layout (table, cards, timeline):**
>List abilities gained and nodes entered. Display the final deck. 

**Info per entry at a glance (victory/defeat, floor reached, date, seed, abilities, talents, HP):**
> Victory/defeat, floor reached, date, health at end of run. Further details will be visible after opening an entry. 

**Detail view when an entry is opened (side panel, separate screen, expanding row):**
> A new screen is overlayed over the run history screen. 

**Favorite control placement, and sorting/filtering needs:**
> Top right of the new screen. In the run history screen, bottom left for filtering. 

---

## 7. Floor Map
**Map orientation: left-to-right (matching the DAG), or rotated (bottom-to-top like Slay the Spire)?**
> left-to-right, so differently compared to Slay the Spire. 

**How node categories are labeled in the prototype (text inside the box like "Combat", a single letter, or a placeholder icon name):**
> At the end we'll use an icon, for now just use text. 

**How visited, available (selectable next), and unreachable nodes/paths are distinguished:**
> Outline unreachable nodes as red. Show available nodes outlined as green. Show visited nodes outlined in blue. 

**Current-position indicator (highlighted node, marker beside it):**
> 

**Should the map scroll/pan, or does a whole floor fit on screen?**
> The map should pan

**Node selection: single click to travel, or click + confirm?**
> Single click, no confirmation

**Show the floor number and name? Show progress across all 7 floors? Where?**
> Show the floor number and name in the top right. 

**Can the player view the map during combat or other screens (e.g., a map button)?**
> yes, put this to the left of everything else in the top right, similar to Slay the Spire 2

---

## 8. Run HUD (shown on the map and possibly in combat)
**Position (top bar, side panel, corners):**
> Top

**What it shows** (check/annotate: Realm, HP/MaxHP, Cultivation progress to next realm, Karma/Destiny earned this run, floor/node, seed, Spirit Roots, Talents):
> At the top bar, show realm, HP, floor/node. in the bottom left, show cultivation progress to realm. add an information button that shows the rest of details. 

**Does the same HUD stay visible in combat, or does combat use its own layout?**
> Yes, it stays there

**Breakthrough: where is the Breakthrough button, and is it hidden or greyed out when unavailable or blocked?**
> the breakthrough button will be hidden unless available. 

**Loadout (Active/Passive slots): always visible on the map, or in a popup panel? How reordering works (drag and drop, arrows):**
> an extendable panel at the bottom, and can be reordered by drag and drop. 

**Pause/menu button location and pause menu contents (Resume, Settings, Abandon Run, Save & Quit):**
> top right. 

---

## 9. Dialogue (Visual Novel Overlay)
**Layout: portrait side(s), text box position, name plate position:**
> have a panel pop up from the bottom for the text boxes. name plate just above the text box, on the left. player/ally portraits show on the left side, enemies show on the right. 

**Portrait placement: one speaker at a time, or two facing each other? Highlight the active speaker / dim the other?**
> one speaker at a time. a new speaker removes the old speaker entirely. 

**Click behavior (first click finishes the typewriter line, second advances?). Typewriter effect in the prototype, or show full lines instantly?**
> first click finishes typewriter line, second advances. for the prototype, show immediately. 

**Dialogue log/backlog, auto-advance, skip-all button? Where are they?**
> no log, no backlog, no auto-advance, skip-all will be a setting in options

**Choice buttons (for Encounter decisions): placement. Should choices show consequences/requirements?**
> show requirements is fine. optionally show consequences. put them in the middle of the screen, one above, one below. 

---

## 10. Encounter / Non-Combat Event Screen
**Uses the dialogue overlay, or its own layout (illustration + text + choices like Slay the Spire events)? If its own, where do the illustration, text, and choices go?**
> use slay the spire-type. 

**How outcomes are shown (HP changes, rewards, stat changes): inline text, a summary popup, or HUD updates only?**
> summary popup

---

## 11. Reward Modal
**Layout of up to 3 offered abilities (row of cards, column, list):**
> similarly to how slay the spire does it, they are laid out left, middle, right

**Skip/decline button placement and wording:**
> similarly to how slay the spire does it, below the bottom right of the rightmost card to skip

**Slot overwrite flow when accepting (or when slots are full):** show the current loadout below and click the slot to replace? Highlight valid slots of the matching type? Confirm before overwriting?
> outline in bright white the slots that the ability can go, and confirm before overwriting an existing ability. 

**Show auto-granted currency (Cultivation/Karma) before or alongside the choices? Where?**
> do not show auto-granted currency. 

---

## 12. Breakthrough Modal
**What it shows (old→new Realm, HP change, new slot counts, triggered effects) and in what layout:**
> breakthrough, similarly to yi xian the cultivation card game. breakthroughs should open a reward pool, and that's all. 

**For several breakthroughs in a row: show them one by one, or summarize them together?**
> one by one. each completely separate. 

---

## 13. Combat Arena
### 13.1 Layout
**Player position, enemy positions (up to 10, so how should they arrange? Rows, arc, grid?):**
> left side of the screen, grid

**Sketch/reference filename for the overall combat layout:**
>

**Combatant box contents in the prototype (name only, or name + HP + Block + statuses inside/under the box):**
> name, HP bar under name, block to the right of HP, statuses underneath HP bar. or whatever you're using instead of a bar. 

### 13.2 Turn Order Timeline
**Placement (top strip, left side vertical, bottom):**
> left strip, similar to honkai star rail to show what order participants will take turns

**How many upcoming turns to preview?**
> the next 10 participants who will act, i suppose

**What each entry shows (name, gauge bar showing accumulated speed, speed value):**
> just the name and sprite

**Hovering a timeline entry highlights the combatant (and vice versa)?**
> yes

### 13.3 Qi Pool
**Placement and shape (row of 5, pentagon, column):**
> a row of 5

**Show each element's count as a number, as stacked boxes, or both?**
> the sprite for the element, and then a number in the bottom right of that sprite

**When paying a flexible cost (any / single-element), how does the player choose which Qi to spend? (Auto-pick with an option to override, always prompt, click Qi manually):**
> it should auto-pick the type of qi with the greatest amount, and the player can click on the selected qi to remove it and click the stored qi on the right, like how mi chang sheng does it.

**Show the Qi the selected ability would consume (preview/highlight) before confirming?**
> see above, there will be a separate tray for the selected qi to go into

### 13.4 Ability Trays
**Active tray placement and layout (bottom row of cards, side column). With up to 8 Active slots, should they all fit in one row?**
> two rows

**Passive tray placement (smaller, separate row, collapsed):**
> separated by the qi tray and qi information, a 2x2 row format

**States to distinguish: affordable, unaffordable, used-up (once per turn/combat), bonus condition currently satisfied:**
> unaffordable and used up should be grayed out. affordable is standard. bonus condition adds a white outline to the icon. 

**Activation: click card → click target, drag card onto target, or select + confirm button?**
> click card, click target, click confirm

**Self-targeted and AoE abilities: activate immediately on click, or require confirmation?**
> click card, click confirm

**Reordering abilities mid-combat: drag within the tray? Any limits?**
> no reordering mid-combat

### 13.5 Targeting
**How valid targets are indicated (outline, arrow/line from card to target):**
> outline them, and also have an arrow above the sprite(fixed is fine, no worries about sprites of different sizes) pointing down at the spot. doesn't matter how large the sprite is, the arrow is always in the same spot

**Cancel targeting (right-click, Esc, click empty space):**
> all of these are good

**Damage preview on hover while targeting (e.g., "will deal 12")?**
> yes

### 13.6 Combatant Info
**Per-combatant display: HP, Block, status icons, name. Positions relative to the combatant box:**
> name at top, HP below name, block to right of HP, status below HP bar. position beneath combatant box. 

**Status display (icon/label + stack number, grouped by positive/negative?). Where lingering effects are shown and how they're distinguished from statuses:**
> the icon of the status effect, with a number in the bottom right of the status effect

**Enemy intent display (does the player see what an enemy will do next)? If so, how much detail?**
> the player does not get to see what the enemy will do next

**Show enemy Qi pools?**
> no

**What happens to a defeated enemy's box/slot (removed, greyed out, kept until combat ends)?**
> removed

### 13.7 Feedback & Controls
**Block absorbed vs. HP damage: show them differently (e.g., separate floating numbers)?**
> yes

**Combat log: yes/no? Placement and detail level:**
> no

**End Turn button: placement, and warning if Qi is still spendable?**
> bottom right, above the player's ability bar. no warning. 

**Turn-start banner ("Your Turn" / enemy name)?**
> yes, your turn, or enemy name's turn

### 13.8 Combat End
**Victory flow (banner, then straight to the reward modal?):**
> yes

**Defeat flow (banner, then the run summary screen?):**
> yes

---

## 14. Run End / Summary Screen
**Contents (outcome, floors reached, Cultivation → Karma conversion, Karma/Destiny earned, abilities, talents, seed) and layout:**
> outcome in bigger font, floors reached, karma(and thus destiny) earned, abilities in the bottom bar, talents on left side above bottom bar, no seed

**Buttons (Return to Title, Favorite this run, New Run) and their placement:**
> just return to title center above bottom bar

---

## 15. Placeholder Graphics
**Placeholders are white boxes showing the graphic's name. Any changes (e.g., a grey tint for disabled items, a category label)?**
> just leave it there

---

## 16. Window & Accessibility (infrastructure)
**Window: resizable? Default window size? Minimum supported resolution?**
> resizeable yes, default and minimum pick a reasonable size

**UI scale / text size option needed now, or later?**
> later

**Colorblind support (text/symbol labels on elements in addition to color): now or later?**
> later

**Anything else not covered above:**
> can't think of

---

## Deferred (ask again when layouts are done and graphics start)
- Visual style to avoid. Your answer: "We'll get there later. Ask me again when we finish layouts and start generating graphics."
- Mood words and overall framing (scrolls, jade, etc.).
- Color palette, including element, currency, and status colors.
- Heading, body, and number fonts. The default font is used for now.
- Button, panel, and cursor styling.
- Animation intensity, screen transitions, screen shake, particles, shaders, reveal animations, attack and hit animations, death animations, currency tally animations.
- Music and sound effect style.
- Backgrounds (title, map, combat), node icons, portraits, character sprites, and the overall art style.
- Breakthrough presentation (how dramatic it is).
- Which assets you'll make yourself vs. leave as placeholders.

---

## 17. Follow-up Questions (from reviewing your answers)
Answer under each `>` like before. Where I've suggested something, leaving it blank means I'll use the suggestion.

### 17.1 Still blank
**1. Element labels (1.4):** I'll use the full word in the current language (e.g., "Fire" / "火"). OK?
>yes

**2. Qi cost wording (1.4):** I suggest a row of element sprites with counts, plus "Any ×N" and "One element ×N" boxes for flexible costs. OK?
> yes

**3. Current position on the map (7):** I suggest filling in the current node. OK?
> yes

**4. Pause menu contents (8):** you gave the location only. I'll assume Resume, Settings, Save & Quit, and Abandon Run. Anything to add or remove?
> that's good

**5. Lingering effects and statuses (13.6):** do lingering effects share the status row, or get their own row? Should positive and negative statuses be grouped separately?
> all of them go together. do not group positive and negative separately

### 17.2 Answers that conflict
**6. Pentagon vs. row (1.4 vs. 13.3):** I'll read this as a pentagon for Spirit Roots and a row in creation-cycle order (metal→water→wood→fire→earth) for the Qi pool. Is that right?
> yes

**7. Combat speed (1.6 vs. 13.7 and 13.2):** results apply instantly, but you also want floating numbers, turn banners, and an in-combat speed toggle. I'll apply state changes instantly and show the floating numbers and banners briefly, with the speed setting controlling how long they stay. OK?
> yes

**8. Combat layout (13.1 and 13.2):** "left side of the screen, grid" plus a turn-order strip on the left could mean several things. My guess: turn order as a thin strip on the far left, the player left of center, and enemies in a grid on the right. Is that right? If not, where do the player and enemies go?
> yes, this is correct

**9. Top-right crowding:** the top right holds the floor number and name, the map button, the speed toggle, the pause button, and possibly the info button from 8. Is this left-to-right order fine: floor number and name, map, speed, info, pause? Is the Settings button the same as the pause button?
> the top bar has floor number and name, map button, and settings. the settings and puase are the same. speed button is in a second bar below the top bar. 

**10. Skipping dialogue (1.5 vs. 9):** 1.5 says dialogue can be "skipped completely", but 9 makes skip-all a setting. Should there also be a skip button on the dialogue overlay? If so, where?
> skip all is a setting. no need on the dialogue display, i meant skipped entirely as a setting. 

**11. Cultivation progress (8):** it's in the bottom left on the map, but in combat the bottom holds the ability bar. Should it move during combat (where?) or hide?
> hide it during combat

**12. Encounter choices (9):** "one above, one below" covers 2 choices. Should 3 or more stack vertically in the center?
> yes, they stack vertically

### 17.3 Answers that change the game, not just the UI
**13. Breakthrough rewards (12):** the spec doesn't include a reward choice on Breakthrough. Which pool should it use: the new Realm's Medium pool, another existing pool, or a new Breakthrough pool? Should the usual HP and slot increases still happen silently?
> use exceptional, and the rest happens silently. 

**14. Hiding rewards and Breakthroughs (1.5):** where does the "hide/peek" button go? I suggest bottom center, like Slay the Spire's map toggle.
> yes

**15. Run history data (6):** the saved run record has seed, final abilities, talents, HP, nodes entered, outcome, and date. It doesn't store floor reached or Karma earned directly, and it only stores your final abilities, not the order you got them. Should I add those fields to the engine? Which filters do you want (outcome, favorites, other)?
> store abilities gained as well. nodes entered and abilities gained should be like an event log

**16. Difficulty Modifiers (4):** the spec says to stop and ask before adding modifier content, so the icon row and panel will be built but empty. Do you want to define the modifiers now, or leave them empty?
> we have the modifiers already defined in `upgrades.json` under difficultyModifiers

**17. Future map nodes (7):** red, green, and blue outlines cover unreachable, available, and visited. Nodes that are still reachable later but aren't next need a fourth look. I suggest no outline. OK?
> reachable later don't need an outline 

### 17.4 Defaults I'll use unless you object
Write any objections under the matching item.
- **Languages:** English and Chinese. The game matches the system language and falls back to English.
- **Window:** default 1600×900, minimum 1280×720.
- **Keyboard:** keys 1–8 select abilities left to right, top row first. Enter acts as Confirm. The first target is the lowest-numbered enemy slot, and the left and right arrows cycle through targets.
- **Combat bottom bar, left to right:** Active abilities (2×4), the Qi pool and selected-Qi tray, then Passive abilities (2×2). End Turn sits above the right end.
- **Locks:** lock buttons disable once the maximum is reached (2 of 3 talents, 4 of 5 roots).
- **Abandon run:** the confirmation says Karma is still awarded as a defeat.
- **Reward slot overwrite:** the bottom loadout panel opens automatically so you can pick the slot to overwrite.
- **Talent rarity colors:** placeholder grey, green, blue, and gold.
>

### 17.5 Round 2 (from your follow-up answers)
**18. Top bar contents:** section 8 put Realm, HP, and floor/node in the top bar, and 9 adds floor number and name, map, and settings/pause. Is this left-to-right order right: Realm, HP, (gap), floor number and name, map, settings? Where does the information button go?
> Realm, HP, Info | gap | Floor number and name, Map, Settings (Settings = Pause).

**19. Second bar (speed toggle):** is it only shown in combat, or always? Is it right-aligned under the top bar?
> Combat only, right-aligned under the top bar.

**20. Floor names:** I couldn't confirm that the data defines floor names. Should I add localized name keys for the 7 floors (you supply names later; placeholder "Floor N" for now)?
> Yes. Add placeholder "Floor 1" to "Floor 7" entries (English and Chinese); real names later. The data currently has no floor names.

**21. Breakthrough rewards:** use the **new** Realm's Exceptional pool? Up to 3 choices, sampled the same way as other rewards, with the option to decline? When several Breakthroughs happen in a row, does each one get its own Exceptional reward?
> New Realm's Exceptional pool; one separate reward per Breakthrough.

**22. Run history event log:** one combined timeline (e.g., "Floor 2 · Combat → gained Iron Fist → Breakthrough to Realm 2"), or two separate lists? Should declined rewards and overwritten abilities be logged too?
> One combined timeline, including declined rewards and overwritten abilities.

**23. Run history extras:** should I also store floor reached and Karma earned? Which filters do you want: outcome, favorites only, anything else?
> None of these for now.

**24. Map viewed from combat or other screens:** view only (no travel), closed with the same button or Esc?
> View only; close with the map button or Esc.

**25. Information button (8):** what opens? I assume a panel listing Spirit Roots, Talents, Karma/Destiny earned this run, and the seed. OK?
> Spirit Roots, Talents, Karma/Destiny earned this run, Seed, Speed stat.
