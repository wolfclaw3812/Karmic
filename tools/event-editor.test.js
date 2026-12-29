"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "event-editor.html"), "utf8");
const scriptStart = html.indexOf("<script>") + "<script>".length;
const coreSlice = html.slice(scriptStart, html.indexOf("// --- Application State & UI ---"));

function loadCore() {
  const context = {};
  vm.runInNewContext(
    coreSlice +
      "\nthis.exports = { EVENT_POOL_FILES, COMBAT_POOL_OPTIONS, REWARD_QUALITIES, REWARD_POOL_FILES, EFFECT_TYPES, createBlankEvent, createBlankOption, createDialogueLine, createEffectPreset, classifyEffect, parseEventPoolDocument, serializeEventPool, validateEventPool, summarizeOptionEffects };",
    context
  );
  return context.exports;
}

test("EVENT_POOL_FILES covers floors 1-7", () => {
  const { EVENT_POOL_FILES } = loadCore();
  assert.equal(EVENT_POOL_FILES.length, 7);
  assert.equal(EVENT_POOL_FILES[0].file, "encounters_floor1.json");
  assert.equal(EVENT_POOL_FILES[6].file, "encounters_floor7.json");
});

test("COMBAT_POOL_OPTIONS covers current_floor plus floors 1-7", () => {
  const { COMBAT_POOL_OPTIONS } = loadCore();
  assert.equal(COMBAT_POOL_OPTIONS.length, 8);
  assert.equal(COMBAT_POOL_OPTIONS[0].value, "current_floor");
});

test("REWARD_POOL_FILES covers backup, basic pools, and 20 realm/tier pools", () => {
  const { REWARD_POOL_FILES } = loadCore();
  assert.equal(REWARD_POOL_FILES.length, 23);
  assert.equal(REWARD_POOL_FILES[0].file, "pool_backup.csv");
  assert.ok(REWARD_POOL_FILES.some(p => p.file === "pool_basic_elemental.csv"));
  assert.ok(REWARD_POOL_FILES.some(p => p.file === "pool_basic_nonelemental.csv"));
});

test("project encounters_floor1.json parses and validates cleanly", () => {
  const { parseEventPoolDocument, validateEventPool } = loadCore();
  const raw = JSON.parse(
    fs.readFileSync(path.join(__dirname, "..", "data", "pools", "encounters_floor1.json"), "utf8")
  );
  const doc = parseEventPoolDocument(raw);
  const { errors, warnings } = validateEventPool(doc, {});
  assert.equal(errors.length, 0);
  assert.equal(warnings.length, 0);
});

test("project encounters_floor1.json round-trips preserving metadata", () => {
  const { parseEventPoolDocument, serializeEventPool } = loadCore();
  const raw = JSON.parse(
    fs.readFileSync(path.join(__dirname, "..", "data", "pools", "encounters_floor1.json"), "utf8")
  );
  const doc = parseEventPoolDocument(raw);
  const roundTrip = JSON.parse(serializeEventPool(doc));
  assert.equal(roundTrip._TODO, raw._TODO);
  assert.equal(roundTrip.entries.length, raw.entries.length);
  assert.equal(roundTrip.entries[0].decision.options.length, raw.entries[0].decision.options.length);
  assert.equal(roundTrip.entries[0].preDialogue[0].text, raw.entries[0].preDialogue[0].text);
  assert.equal(roundTrip.entries[0].postDialogue[0].text, raw.entries[0].postDialogue[0].text);
});

test("validateEventPool warns when all events in a floor pool have weight 0", () => {
  const { createBlankEvent, validateEventPool } = loadCore();
  const zeroWeightEvent = createBlankEvent(1);
  zeroWeightEvent.name = "Disabled Encounter";
  zeroWeightEvent.weight = 0;
  zeroWeightEvent.decision = {
    prompt: "What do you do?",
    options: [{ id: 1, label: "Leave", effects: [], outcomeDialogue: [] }]
  };

  const { errors, warnings } = validateEventPool({ entries: [zeroWeightEvent] }, {});
  assert.equal(errors.length, 0);
  assert.ok(warnings.some(w => w.includes("weight 0")));
});

test("supports specific combat event, combat event pool, specific reward, and reward pool effects", () => {
  const { EFFECT_TYPES, createBlankEvent, createDialogueLine, createEffectPreset, serializeEventPool, validateEventPool } = loadCore();
  const rewardsJson = JSON.parse(fs.readFileSync(path.join(__dirname, "..", "data", "rewards.json"), "utf8"));
  const abilitiesJson = JSON.parse(fs.readFileSync(path.join(__dirname, "..", "data", "abilities.json"), "utf8"));
  const combatFloor1 = JSON.parse(
    fs.readFileSync(path.join(__dirname, "..", "data", "pools", "enemy_encounters_floor1.json"), "utf8")
  );

  const catalogs = {
    knownRewards: new Map(rewardsJson.rewards.map(r => [r.id, r.name])),
    knownAbilities: new Map(abilitiesJson.abilities.map(a => [a.id, a.name])),
    knownCombatEncounters: new Map(combatFloor1.entries.map(e => [e.id, { name: e.name, weight: e.weight, spawnCount: e.spawns.length }]))
  };

  const ev = createBlankEvent(1);
  ev.name = "Shrine at the Crossroads";
  ev.preDialogue = [
    createDialogueLine(null, "", "An ancient shrine hums with qi."),
    createDialogueLine(0, "Player", "Should I inspect the altar or challenge its guardian?")
  ];
  ev.decision = {
    prompt: "How do you approach the shrine?",
    options: [
      {
        id: 1,
        label: "Challenge the Wandering Swordsman",
        effects: [
          { ...createEffectPreset(EFFECT_TYPES.START_ENEMY_ENCOUNTER), enemyEncounterID: 1 },
          { ...createEffectPreset(EFFECT_TYPES.GRANT_REWARD), rewardID: "cultivation_small" }
        ],
        outcomeDialogue: [createDialogueLine(0, "", "You draw your blade.")]
      },
      {
        id: 2,
        label: "Stir up a random Floor 1 combat",
        effects: [
          { ...createEffectPreset(EFFECT_TYPES.START_ENEMY_ENCOUNTER_POOL), pool: "enemy_encounters_floor1.json" }
        ],
        outcomeDialogue: [createDialogueLine(null, "", "Footsteps echo from the mist.")]
      },
      {
        id: 3,
        label: "Draw from the current Realm Medium reward pool",
        effects: [
          { ...createEffectPreset(EFFECT_TYPES.GRANT_REWARD_POOL), realm: "current", quality: "MEDIUM", count: 3 }
        ],
        outcomeDialogue: [createDialogueLine(null, "", "Three talismans float before you.")]
      },
      {
        id: 4,
        label: "Claim from Realm 1 Low CSV pool",
        effects: [
          { ...createEffectPreset("grant_reward_pool_file"), pool: "pool_realm1_low.csv", count: 2 }
        ],
        outcomeDialogue: []
      }
    ]
  };
  ev.postDialogue = [createDialogueLine(null, "", "You leave the shrine behind.")];

  const doc = { entries: [ev] };
  const { errors, warnings } = validateEventPool(doc, catalogs);
  assert.equal(errors.length, 0);
  assert.equal(warnings.length, 0);

  const serialized = JSON.parse(serializeEventPool(doc));
  assert.deepEqual(serialized.entries[0].decision.options[0].effects[0], {
    id: "start_enemy_encounter",
    enemyEncounterID: 1
  });
  assert.deepEqual(serialized.entries[0].decision.options[1].effects[0], {
    id: "start_enemy_encounter_pool",
    pool: "enemy_encounters_floor1.json"
  });
  assert.deepEqual(serialized.entries[0].decision.options[2].effects[0], {
    id: "grant_reward_pool",
    realm: "current",
    quality: "MEDIUM",
    count: 3
  });
  assert.deepEqual(serialized.entries[0].decision.options[3].effects[0], {
    id: "grant_reward_pool",
    pool: "pool_realm1_low.csv",
    count: 2
  });
});

test("validateEventPool catches duplicate IDs, invalid combat/reward effects, and unknown catalog references", () => {
  const { validateEventPool } = loadCore();
  const catalogs = {
    knownRewards: new Map([["cultivation_small", "Minor Cultivation Insight"]]),
    knownAbilities: new Map([["sword_basic", "Basic Slash"]]),
    knownCombatEncounters: new Map([[1, { name: "Wandering Swordsman", weight: 1, spawnCount: 1 }]]),
    knownEnemies: new Map([[2, "Wandering Swordsman"]])
  };

  const doc = {
    entries: [
      {
        id: 1,
        name: "Broken Event",
        weight: 1,
        preDialogue: [{ speakerID: 99, text: "" }],
        decision: {
          prompt: "Choose",
          options: [
            {
              id: 1,
              label: "Bad Combat & Rewards",
              effects: [
                { id: "start_enemy_encounter", enemyEncounterID: 1 },
                { id: "start_enemy_encounter", enemyEncounterID: 42 },
                { id: "start_enemy_encounter_pool", pool: "" },
                { id: "grant_reward", rewardID: "missing_reward" },
                { id: "grant_reward_pool", realm: 9, quality: "INVALID", count: 0 }
              ],
              outcomeDialogue: []
            },
            {
              id: 1,
              label: "",
              effects: ["start_enemy_encounter"],
              outcomeDialogue: []
            }
          ]
        },
        postDialogue: []
      }
    ]
  };

  const { errors, warnings } = validateEventPool(doc, catalogs);
  assert.ok(errors.some(e => e.includes("at most one start_enemy_encounter")));
  assert.ok(errors.some(e => e.includes("start_enemy_encounter_pool requires a non-blank pool")));
  assert.ok(errors.some(e => e.includes("grant_reward_pool requires either a pool file or quality")));
  assert.ok(errors.some(e => e.includes('grant_reward_pool realm must be "current" or an integer 1..5')));
  assert.ok(errors.some(e => e.includes("grant_reward_pool count must be a positive integer")));
  assert.ok(errors.some(e => e.includes("duplicate option id 1")));
  assert.ok(errors.some(e => e.includes("label must not be blank")));
  assert.ok(errors.some(e => e.includes("start_enemy_encounter must be an object with enemyEncounterID")));

  assert.ok(warnings.some(w => w.includes("speakerID 99 is not in loaded enemies.json")));
  assert.ok(warnings.some(w => w.includes("dialogue text is empty")));
  assert.ok(warnings.some(w => w.includes("enemyEncounterID 42 is not in the loaded combat encounter pool")));
  assert.ok(warnings.some(w => w.includes('rewardID "missing_reward" is not in loaded rewards.json or abilities.json')));
});

test("rejects combining a specific combat event and a combat event pool on one option", () => {
  const { validateEventPool } = loadCore();
  const doc = {
    entries: [
      {
        id: 1,
        name: "Double Combat",
        weight: 1,
        preDialogue: [],
        decision: {
          prompt: "Fight?",
          options: [
            {
              id: 1,
              label: "Both",
              effects: [
                { id: "start_enemy_encounter", enemyEncounterID: 1 },
                { id: "start_enemy_encounter_pool", pool: "current_floor" }
              ],
              outcomeDialogue: []
            }
          ]
        },
        postDialogue: []
      }
    ]
  };
  const { errors } = validateEventPool(doc, {});
  assert.ok(errors.some(e => e.includes("at most one combat trigger")));
});
