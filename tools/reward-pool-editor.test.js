"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "reward-pool-editor.html"), "utf8");
const scriptStart = html.indexOf("<script>") + "<script>".length;
const coreSlice = html.slice(scriptStart, html.indexOf("let currentPoolFile"));
const poolsDir = path.join(__dirname, "..", "data", "pools");

function loadCore() {
  const context = {};
  vm.runInNewContext(
    coreSlice + "\nthis.exports = { REQUIRED_HEADERS, POOL_FILES, parsePoolCsv, serializePoolCsv, computeRowWeight, validatePoolRows };",
    context
  );
  return context.exports;
}

// Values created inside the vm context have foreign prototypes; copy them for deepEqual.
function plain(value) {
  return JSON.parse(JSON.stringify(value));
}

function readData(file) {
  return JSON.parse(fs.readFileSync(path.join(__dirname, "..", "data", file), "utf8"));
}

function projectCatalogs() {
  return {
    abilities: new Map(readData("abilities.json").abilities.map(a => [a.id, a.name])),
    rewards: new Map(readData("rewards.json").rewards.map(r => [r.id, r.name]))
  };
}

const NO_ROOTS = { metal: 0, wood: 0, water: 0, fire: 0, earth: 0 };

function row(rewardId, baseDropRate, mods = {}) {
  return {
    reward_id: rewardId,
    base_drop_rate: String(baseDropRate),
    metal_mod: "0", wood_mod: "0", water_mod: "0", fire_mod: "0", earth_mod: "0",
    ...mods
  };
}

function validateFixture(rows) {
  const { validatePoolRows } = loadCore();
  return validatePoolRows(
    rows,
    new Map([["basic_attack", "Basic Attack"]]),
    new Map([["cultivation_small", "Minor Cultivation Insight"]]),
    NO_ROOTS
  );
}

const HEADER_SHUFFLED_CSV = [
  "fire_mod,reward_id,metal_mod,base_drop_rate,wood_mod,water_mod,earth_mod",
  "",
  "0.5,cultivation_small,-1,10,0,0,0",
  "   "
].join("\n");

test("POOL_FILES lists exactly the pool CSVs present in data/pools", () => {
  const { POOL_FILES } = loadCore();
  const onDisk = fs.readdirSync(poolsDir).filter(file => /^pool_.*\.csv$/.test(file)).sort();
  assert.deepEqual(plain(POOL_FILES.map(pool => pool.file).sort()), onDisk);
});

test("POOL_FILES lists backup and basic pools before realm pools", () => {
  const { POOL_FILES } = loadCore();
  assert.deepEqual(plain(POOL_FILES.slice(0, 3).map(pool => pool.file)),
    ["pool_backup.csv", "pool_basic_elemental.csv", "pool_basic_nonelemental.csv"]);
});

test("parsePoolCsv resolves columns by header name and skips blank lines", () => {
  const { parsePoolCsv } = loadCore();
  const parsed = parsePoolCsv(HEADER_SHUFFLED_CSV);
  assert.equal(parsed.parseErrors.length, 0);
  assert.equal(parsed.rows.length, 1);
  assert.equal(parsed.rows[0].reward_id, "cultivation_small");
  assert.equal(parsed.rows[0].base_drop_rate, "10");
  assert.equal(parsed.rows[0].fire_mod, "0.5");
  assert.equal(parsed.rows[0].metal_mod, "-1");
});

test("serializePoolCsv output parses back to the same rows", () => {
  const { parsePoolCsv, serializePoolCsv } = loadCore();
  const parsed = parsePoolCsv(HEADER_SHUFFLED_CSV);
  const roundTrip = parsePoolCsv(serializePoolCsv(parsed.rows));
  assert.deepEqual(plain(roundTrip.rows), plain(parsed.rows));
});

test("validatePoolRows rejects duplicate reward IDs within a file", () => {
  const { errors } = validateFixture([row("basic_attack", 10), row("basic_attack", 5)]);
  assert.ok(errors.some(e => e.includes('duplicate reward_id "basic_attack"')), JSON.stringify(errors));
});

test("validatePoolRows rejects negative base_drop_rate", () => {
  const { errors } = validateFixture([row("cultivation_small", -2)]);
  assert.ok(errors.some(e => e.includes("base_drop_rate must not be negative")), JSON.stringify(errors));
});

test("validatePoolRows warns about reward IDs missing from abilities and rewards catalogs", () => {
  const { errors, warnings } = validateFixture([row("mystery_id", 5)]);
  assert.deepEqual(plain(errors), []);
  assert.ok(warnings.some(w => w.includes('"mystery_id" is not in loaded abilities.json or rewards.json')), JSON.stringify(warnings));
});

const ELEMENTAL_ROW = row("basic_fire", 2, { wood_mod: "-0.5", fire_mod: "0.25" });

test("computeRowWeight adds spirit-root modifiers to the base drop rate", () => {
  const { computeRowWeight } = loadCore();
  assert.equal(computeRowWeight(ELEMENTAL_ROW, { ...NO_ROOTS, wood: 2, fire: 8 }), 3);
});

test("computeRowWeight clamps negative weights to 0", () => {
  const { computeRowWeight } = loadCore();
  assert.equal(computeRowWeight(ELEMENTAL_ROW, { ...NO_ROOTS, wood: 100 }), 0);
});

test("every project pool CSV parses and validates cleanly against project catalogs", () => {
  const { POOL_FILES, parsePoolCsv, validatePoolRows } = loadCore();
  const { abilities, rewards } = projectCatalogs();
  for (const { file } of POOL_FILES) {
    const parsed = parsePoolCsv(fs.readFileSync(path.join(poolsDir, file), "utf8"));
    assert.deepEqual(plain(parsed.parseErrors), [], file);
    const { errors, warnings } = validatePoolRows(parsed.rows, abilities, rewards, NO_ROOTS);
    assert.deepEqual(plain(errors), [], file);
    assert.deepEqual(plain(warnings), [], file);
  }
});

test("project pool_backup.csv offers at least 3 rewards", () => {
  const { parsePoolCsv } = loadCore();
  const parsed = parsePoolCsv(fs.readFileSync(path.join(poolsDir, "pool_backup.csv"), "utf8"));
  assert.ok(parsed.rows.length >= 3, `pool_backup.csv has ${parsed.rows.length} row(s)`);
});
