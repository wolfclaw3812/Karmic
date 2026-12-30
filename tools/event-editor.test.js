"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "event-editor.html"), "utf8");
const scriptStart = html.indexOf("<script>") + "<script>".length;
const coreSlice = html.slice(scriptStart, html.indexOf("// --- Application State & UI ---"));
const dataDir = path.join(__dirname, "..", "data");
const poolsDir = path.join(dataDir, "pools");

function loadCore() {
  const context = {};
  vm.runInNewContext(
    coreSlice +
      "\nthis.exports = { EVENT_POOL_FILES, COMBAT_POOL_OPTIONS, REWARD_QUALITIES, REWARD_POOL_FILES, EFFECT_TYPES, createBlankEvent, createBlankOption, createDialogueLine, createEffectPreset, classifyEffect, parseEventPoolDocument, serializeEventPool, validateEventPool, summarizeOptionEffects };",
    context
  );
  return context.exports;
}

// Values created inside the vm context have foreign prototypes; copy them for deepEqual.
function plain(value) {
  return JSON.parse(JSON.stringify(value));
}

function readJson(file) {
  return JSON.parse(fs.readFileSync(path.join(dataDir, file), "utf8"));
}

function poolFilesOnDisk(pattern) {
  return fs.readdirSync(poolsDir).filter(file => pattern.test(file)).sort();
}

function projectCatalogs(combatPoolFile) {
  const combat = readJson(path.join("pools", combatPoolFile));
  return {
    knownRewards: new Map(readJson("rewards.json").rewards.map(r => [r.id, r.name])),
    knownAbilities: new Map(readJson("abilities.json").abilities.map(a => [a.id, a.name])),
    knownEnemies: new Map(readJson("enemies.json").enemies.map(e => [e.id, e.name])),
    knownCombatEncounters: new Map(combat.entries.map(e => [e.id, { name: e.name, weight: e.weight, spawnCount: e.spawns.length }]))
  };
}

const FIXTURE_CATALOGS = {
  knownRewards: new Map([["cultivation_small", "Minor Cultivation Insight"]]),
  knownAbilities: new Map([["sword_basic", "Basic Slash"]]),
  knownCombatEncounters: new Map([[1, { name: "Wandering Swordsman", weight: 1, spawnCount: 1 }]]),
  knownEnemies: new Map([[2, "Wandering Swordsman"]])
};

function option(effects, extra = {}) {
  return { id: 1, label: "Choose", effects, outcomeDialogue: [], ...extra };
}

function eventPool(options, preDialogue = []) {
  return {
    entries: [{
      id: 1, name: "Fixture Event", weight: 1, preDialogue,
      decision: { prompt: "Choose", options }, postDialogue: []
    }]
  };
}

test("EVENT_POOL_FILES lists exactly the encounters_floorN.json files in data/pools", () => {
  const { EVENT_POOL_FILES } = loadCore();
  assert.deepEqual(plain(EVENT_POOL_FILES.map(pool => pool.file)).sort(), poolFilesOnDisk(/^encounters_floor\d+\.json$/));
});

test("each EVENT_POOL_FILES entry pairs with an existing combat pool for its floor", () => {
  const { EVENT_POOL_FILES } = loadCore();
  for (const pool of EVENT_POOL_FILES) {
    assert.equal(pool.combatFile, `enemy_encounters_floor${pool.floor}.json`);
    assert.ok(fs.existsSync(path.join(poolsDir, pool.combatFile)), pool.combatFile);
  }
});

test("COMBAT_POOL_OPTIONS offers current_floor first, then every enemy_encounters_floorN.json in data/pools", () => {
  const { COMBAT_POOL_OPTIONS } = loadCore();
  const values = plain(COMBAT_POOL_OPTIONS.map(option => option.value));
  assert.equal(values[0], "current_floor");
  assert.deepEqual(values.slice(1).sort(), poolFilesOnDisk(/^enemy_encounters_floor\d+\.json$/));
});

test("REWARD_POOL_FILES lists exactly the pool CSVs in data/pools, backup first", () => {
  const { REWARD_POOL_FILES } = loadCore();
  const files = plain(REWARD_POOL_FILES.map(pool => pool.file));
  assert.equal(files[0], "pool_backup.csv");
  assert.deepEqual(files.sort(), poolFilesOnDisk(/^pool_.*\.csv$/));
});

test("every project encounters pool validates cleanly against project catalogs", () => {
  const { EVENT_POOL_FILES, parseEventPoolDocument, validateEventPool } = loadCore();
  for (const pool of EVENT_POOL_FILES) {
    const doc = parseEventPoolDocument(readJson(path.join("pools", pool.file)));
    const { errors, warnings } = validateEventPool(doc, projectCatalogs(pool.combatFile));
    assert.deepEqual(plain(errors), [], pool.file);
    assert.deepEqual(plain(warnings), [], pool.file);
  }
});

test("every project encounters pool round-trips through parse and serialize unchanged", () => {
  const { EVENT_POOL_FILES, parseEventPoolDocument, serializeEventPool } = loadCore();
  for (const pool of EVENT_POOL_FILES) {
    const raw = readJson(path.join("pools", pool.file));
    assert.deepEqual(JSON.parse(serializeEventPool(parseEventPoolDocument(raw))), raw, pool.file);
  }
});

test("validateEventPool warns when all events in a floor pool have weight 0", () => {
  const { createBlankEvent, validateEventPool } = loadCore();
  const zeroWeightEvent = createBlankEvent(1);
  zeroWeightEvent.name = "Disabled Encounter";
  zeroWeightEvent.weight = 0;
  zeroWeightEvent.decision = { prompt: "What do you do?", options: [option([], { label: "Leave" })] };

  const { errors, warnings } = validateEventPool({ entries: [zeroWeightEvent] }, {});
  assert.equal(errors.length, 0);
  assert.ok(warnings.some(w => w.includes("weight 0")));
});

function combatAndRewardEvent() {
  const { EFFECT_TYPES, createBlankEvent, createDialogueLine, createEffectPreset } = loadCore();
  const firstReward = readJson("rewards.json").rewards[0].id;
  const firstEncounter = readJson(path.join("pools", "enemy_encounters_floor1.json")).entries[0].id;
  const ev = createBlankEvent(1);
  ev.name = "Shrine at the Crossroads";
  ev.preDialogue = [
    createDialogueLine(null, "", "An ancient shrine hums with qi."),
    createDialogueLine(0, "Player", "Should I inspect the altar or challenge its guardian?")
  ];
  ev.decision = {
    prompt: "How do you approach the shrine?",
    options: [
      option([
        { ...createEffectPreset(EFFECT_TYPES.START_ENEMY_ENCOUNTER), enemyEncounterID: firstEncounter },
        { ...createEffectPreset(EFFECT_TYPES.GRANT_REWARD), rewardID: firstReward }
      ], { id: 1, label: "Challenge the guardian", outcomeDialogue: [createDialogueLine(0, "", "You draw your blade.")] }),
      option([{ ...createEffectPreset(EFFECT_TYPES.START_ENEMY_ENCOUNTER_POOL), pool: "enemy_encounters_floor1.json" }],
        { id: 2, label: "Stir up a random Floor 1 combat" }),
      option([{ ...createEffectPreset(EFFECT_TYPES.GRANT_REWARD_POOL), realm: "current", quality: "MEDIUM", count: 3 }],
        { id: 3, label: "Draw from the current Realm Medium reward pool" }),
      option([{ ...createEffectPreset("grant_reward_pool_file"), pool: "pool_realm1_low.csv", count: 2 }],
        { id: 4, label: "Claim from Realm 1 Low CSV pool" })
    ]
  };
  ev.postDialogue = [createDialogueLine(null, "", "You leave the shrine behind.")];
  return { doc: { entries: [ev] }, firstEncounter };
}

test("combat and reward effect presets validate cleanly against project catalogs", () => {
  const { validateEventPool } = loadCore();
  const { doc } = combatAndRewardEvent();
  const { errors, warnings } = validateEventPool(doc, projectCatalogs("enemy_encounters_floor1.json"));
  assert.deepEqual(plain(errors), []);
  assert.deepEqual(plain(warnings), []);
});

for (const [name, optionIndex, expected] of [
  ["start_enemy_encounter keeps only enemyEncounterID", 0, firstEncounter => ({ id: "start_enemy_encounter", enemyEncounterID: firstEncounter })],
  ["start_enemy_encounter_pool keeps only pool", 1, () => ({ id: "start_enemy_encounter_pool", pool: "enemy_encounters_floor1.json" })],
  ["grant_reward_pool by quality keeps realm, quality, and count", 2, () => ({ id: "grant_reward_pool", realm: "current", quality: "MEDIUM", count: 3 })],
  ["grant_reward_pool_file serializes as grant_reward_pool with pool and count", 3, () => ({ id: "grant_reward_pool", pool: "pool_realm1_low.csv", count: 2 })]
]) {
  test(`serialized ${name}`, () => {
    const { serializeEventPool } = loadCore();
    const { doc, firstEncounter } = combatAndRewardEvent();
    const serialized = JSON.parse(serializeEventPool(doc));
    assert.deepEqual(serialized.entries[0].decision.options[optionIndex].effects[0], expected(firstEncounter));
  });
}

for (const [name, doc, message] of [
  ["more than one start_enemy_encounter on an option",
    eventPool([option([{ id: "start_enemy_encounter", enemyEncounterID: 1 }, { id: "start_enemy_encounter", enemyEncounterID: 1 }])]),
    "at most one start_enemy_encounter"],
  ["a blank start_enemy_encounter_pool pool",
    eventPool([option([{ id: "start_enemy_encounter_pool", pool: "" }])]),
    "start_enemy_encounter_pool requires a non-blank pool"],
  ["grant_reward_pool without a pool file or valid quality",
    eventPool([option([{ id: "grant_reward_pool", realm: "current", quality: "INVALID", count: 1 }])]),
    "grant_reward_pool requires either a pool file or quality"],
  ["grant_reward_pool realms outside current or 1..5",
    eventPool([option([{ id: "grant_reward_pool", realm: 9, quality: "LOW", count: 1 }])]),
    'grant_reward_pool realm must be "current" or an integer 1..5'],
  ["non-positive grant_reward_pool counts",
    eventPool([option([{ id: "grant_reward_pool", realm: "current", quality: "LOW", count: 0 }])]),
    "grant_reward_pool count must be a positive integer"],
  ["duplicate option IDs", eventPool([option([]), option([])]), "duplicate option id 1"],
  ["blank option labels", eventPool([option([], { label: "" })]), "label must not be blank"],
  ["string-form start_enemy_encounter effects",
    eventPool([option(["start_enemy_encounter"])]),
    "start_enemy_encounter must be an object with enemyEncounterID"],
  ["combining a specific combat event and a combat event pool",
    eventPool([option([{ id: "start_enemy_encounter", enemyEncounterID: 1 }, { id: "start_enemy_encounter_pool", pool: "current_floor" }])]),
    "at most one combat trigger"]
]) {
  test(`validateEventPool rejects ${name}`, () => {
    const { validateEventPool } = loadCore();
    const { errors } = validateEventPool(doc, FIXTURE_CATALOGS);
    assert.ok(errors.some(e => e.includes(message)), JSON.stringify(errors));
  });
}

for (const [name, doc, message] of [
  ["speakerIDs missing from enemies.json",
    eventPool([option([])], [{ speakerID: 99, text: "Hello" }]),
    "speakerID 99 is not in loaded enemies.json"],
  ["empty dialogue text", eventPool([option([])], [{ speakerID: null, text: "" }]), "dialogue text is empty"],
  ["enemyEncounterIDs missing from the combat pool",
    eventPool([option([{ id: "start_enemy_encounter", enemyEncounterID: 42 }])]),
    "enemyEncounterID 42 is not in the loaded combat encounter pool"],
  ["rewardIDs missing from rewards and abilities",
    eventPool([option([{ id: "grant_reward", rewardID: "missing_reward" }])]),
    'rewardID "missing_reward" is not in loaded rewards.json or abilities.json']
]) {
  test(`validateEventPool warns about ${name}`, () => {
    const { validateEventPool } = loadCore();
    const { errors, warnings } = validateEventPool(doc, FIXTURE_CATALOGS);
    assert.deepEqual(plain(errors), []);
    assert.ok(warnings.some(w => w.includes(message)), JSON.stringify(warnings));
  });
}
