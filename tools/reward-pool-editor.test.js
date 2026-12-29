"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "reward-pool-editor.html"), "utf8");
const scriptStart = html.indexOf("<script>") + "<script>".length;
const coreSlice = html.slice(scriptStart, html.indexOf("let currentPoolFile"));

function loadCore() {
  const context = {};
  vm.runInNewContext(
    coreSlice + "\nthis.exports = { REQUIRED_HEADERS, POOL_FILES, parsePoolCsv, serializePoolCsv, computeRowWeight, validatePoolRows };",
    context
  );
  return context.exports;
}

test("POOL_FILES covers backup, basic elemental/non-elemental, plus all 5 realms x 4 tiers", () => {
  const { POOL_FILES } = loadCore();
  assert.equal(POOL_FILES.length, 23);
  assert.equal(POOL_FILES[0].file, "pool_backup.csv");
  assert.equal(POOL_FILES[1].file, "pool_basic_elemental.csv");
  assert.equal(POOL_FILES[2].file, "pool_basic_nonelemental.csv");
  assert.ok(POOL_FILES.some(p => p.file === "pool_realm1_low.csv"));
  assert.ok(POOL_FILES.some(p => p.file === "pool_realm5_exceptional.csv"));
});

test("parsePoolCsv resolves columns by header name and skips blank lines", () => {
  const { parsePoolCsv, serializePoolCsv } = loadCore();
  const input = [
    "fire_mod,reward_id,metal_mod,base_drop_rate,wood_mod,water_mod,earth_mod",
    "",
    "0.5,cultivation_small,-1,10,0,0,0",
    "   "
  ].join("\n");
  const parsed = parsePoolCsv(input);
  assert.equal(parsed.parseErrors.length, 0);
  assert.equal(parsed.rows.length, 1);
  assert.equal(parsed.rows[0].reward_id, "cultivation_small");
  assert.equal(parsed.rows[0].base_drop_rate, "10");
  assert.equal(parsed.rows[0].fire_mod, "0.5");
  assert.equal(parsed.rows[0].metal_mod, "-1");

  const roundTrip = parsePoolCsv(serializePoolCsv(parsed.rows));
  assert.deepEqual(JSON.parse(JSON.stringify(roundTrip.rows)), JSON.parse(JSON.stringify(parsed.rows)));
});

test("validatePoolRows flags per-file duplicates, negative base_drop_rate, and unknown IDs", () => {
  const { validatePoolRows } = loadCore();
  const abilities = new Map([["basic_attack", "Basic Attack"]]);
  const rewards = new Map([["cultivation_small", "Minor Cultivation Insight"]]);
  const roots = { metal: 0, wood: 0, water: 0, fire: 0, earth: 0 };

  const rows = [
    { reward_id: "basic_attack", base_drop_rate: "10", metal_mod: "0", wood_mod: "0", water_mod: "0", fire_mod: "0", earth_mod: "0" },
    { reward_id: "basic_attack", base_drop_rate: "5", metal_mod: "0", wood_mod: "0", water_mod: "0", fire_mod: "0", earth_mod: "0" },
    { reward_id: "cultivation_small", base_drop_rate: "-2", metal_mod: "0", wood_mod: "0", water_mod: "0", fire_mod: "0", earth_mod: "0" },
    { reward_id: "mystery_id", base_drop_rate: "5", metal_mod: "0", wood_mod: "0", water_mod: "0", fire_mod: "0", earth_mod: "0" }
  ];

  const { errors, warnings } = validatePoolRows(rows, abilities, rewards, roots);
  assert.ok(errors.some(e => e.includes('duplicate reward_id "basic_attack"')));
  assert.ok(errors.some(e => e.includes("base_drop_rate must not be negative")));
  assert.ok(warnings.some(w => w.includes('"mystery_id" is not in loaded abilities.json or rewards.json')));
});

test("computeRowWeight applies spirit roots and clamps at 0", () => {
  const { computeRowWeight } = loadCore();
  const row = {
    reward_id: "basic_fire",
    base_drop_rate: "2",
    metal_mod: "0",
    wood_mod: "-0.5",
    water_mod: "0",
    fire_mod: "0.25",
    earth_mod: "0"
  };
  assert.equal(computeRowWeight(row, { metal: 0, wood: 2, water: 0, fire: 8, earth: 0 }), 3);
  assert.equal(computeRowWeight(row, { metal: 0, wood: 100, water: 0, fire: 0, earth: 0 }), 0);
});

test("project pool_backup.csv parses cleanly against project rewards.json", () => {
  const { parsePoolCsv, validatePoolRows } = loadCore();
  const backupCsv = fs.readFileSync(path.join(__dirname, "..", "data", "pools", "pool_backup.csv"), "utf8");
  const rewardsJson = JSON.parse(fs.readFileSync(path.join(__dirname, "..", "data", "rewards.json"), "utf8"));
  const abilitiesJson = JSON.parse(fs.readFileSync(path.join(__dirname, "..", "data", "abilities.json"), "utf8"));

  const abilities = new Map(abilitiesJson.abilities.map(a => [a.id, a.name]));
  const rewards = new Map(rewardsJson.rewards.map(r => [r.id, r.name]));
  const parsed = parsePoolCsv(backupCsv);
  assert.equal(parsed.parseErrors.length, 0);
  assert.ok(parsed.rows.length >= 3);
  const { errors, warnings } = validatePoolRows(parsed.rows, abilities, rewards, { metal: 0, wood: 0, water: 0, fire: 0, earth: 0 });
  assert.equal(errors.length, 0);
  assert.equal(warnings.length, 0);
});
