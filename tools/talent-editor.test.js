"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const talentHtml = fs.readFileSync(path.join(__dirname, "talent-editor.html"), "utf8");
const localeJs = fs.readFileSync(path.join(__dirname, "locale-editor.js"), "utf8");
const runStartJs = fs.readFileSync(path.join(__dirname, "run-start-effects.js"), "utf8");

function readDataText(file) {
  return fs.readFileSync(path.join(__dirname, "..", "data", file), "utf8");
}

function createEditorHarness(options = {}) {
  const nodes = {};
  const alerts = [];
  const listeners = {};
  const state = {
    confirm: true,
    files: [],
    fetches: options.fetches || {}
  };
  const makeNode = () => ({
    value: "",
    textContent: "",
    innerHTML: "",
    className: "",
    style: {},
    dataset: {},
    disabled: false,
    setAttribute() {},
    append() {},
    appendChild() {},
    querySelector: () => makeNode(),
    querySelectorAll: () => [makeNode(), makeNode(), makeNode()],
    click() {}
  });
  const window = {
    showOpenFilePicker: async () => [state.files.shift()],
    addEventListener: (name, cb) => { listeners[name] = cb; }
  };
  const document = {
    getElementById: id => (nodes[id] ||= makeNode()),
    createElement: () => makeNode()
  };
  const context = vm.createContext({
    window,
    document,
    Intl,
    Blob,
    URL: { createObjectURL: () => "blob:test", revokeObjectURL() {} },
    navigator: { clipboard: { writeText: async text => { state.copied = text; } } },
    fetch: async url => {
      if (!(url in state.fetches)) throw new Error("offline");
      const body = state.fetches[url];
      return {
        ok: true,
        text: async () => body,
        json: async () => JSON.parse(body)
      };
    },
    setTimeout: cb => cb(),
    confirm: () => state.confirm,
    prompt: () => "fr",
    alert: msg => alerts.push(msg)
  });
  vm.runInContext(localeJs, context);
  vm.runInContext(runStartJs, context);
  const inlineScript = talentHtml.match(/<script>\s*("use strict";[\s\S]*?)<\/script>/)[1];
  vm.runInContext(inlineScript.slice(0, inlineScript.indexOf("loadProjectTalents();")), context);
  return { context, nodes, alerts, state };
}

const FIXTURE_ABILITIES = {
  abilities: [
    { id: "basic_1_attack", name: "Basic Attack", type: "ACTIVE" },
    { id: "iron_skin", name: "Iron Skin", type: "PASSIVE" }
  ]
};

function harnessWithAbilities(abilities = FIXTURE_ABILITIES) {
  const h = createEditorHarness();
  h.context.abilitiesInput = JSON.stringify(abilities);
  vm.runInContext("loadAbilitiesText(abilitiesInput)", h.context);
  return h;
}

function analyze(h, catalog) {
  h.context.candidateJson = JSON.stringify(catalog);
  return JSON.parse(vm.runInContext("JSON.stringify(analyzeCatalog(JSON.parse(candidateJson)))", h.context));
}

function describe(h, talent) {
  h.context.talentJson = JSON.stringify(talent);
  return vm.runInContext("effectiveTalentDescription(JSON.parse(talentJson))", h.context);
}

function talent(id, effects, extra = {}) {
  return { id, name: id, rarity: "common", effects, ...extra };
}

// Two valid talents so single-talent cases still meet the minimum pool size.
const FILLER_TALENTS = [
  talent("filler_hp", [{ id: "add_max_hp", amount: 1 }]),
  talent("filler_roots", [{ id: "add_all_spirit_roots", amount: 1 }])
];

test("generated run-start-effects.js lists exactly the effects the editor has schemas for", () => {
  const h = createEditorHarness();
  const catalogIds = [...vm.runInContext("RUN_START_EFFECTS", h.context)];
  const schemaIds = [...vm.runInContext("Object.keys(EFFECT_SCHEMAS).sort()", h.context)];
  assert.deepEqual(catalogIds, schemaIds);
});

test("project talents.json validates cleanly against project abilities.json", () => {
  const h = harnessWithAbilities(JSON.parse(readDataText("abilities.json")));
  h.context.talentsInput = readDataText("talents.json");
  vm.runInContext("loadTalentText(talentsInput, 'project talents.json', { url: '../data/talents.json' })", h.context);
  const analysis = JSON.parse(vm.runInContext("JSON.stringify(analyzeCatalog())", h.context));
  assert.deepEqual(analysis.errors, []);
  assert.deepEqual(analysis.warnings, []);
});

for (const [effects, expected] of [
  [[{ id: "add_max_hp", amount: 5 }], "Begin each run with: +5 starting Max HP."],
  [[{ id: "add_all_spirit_roots", amount: 1 }], "Begin each run with: +1 to all Spirit Roots."],
  [[{ id: "add_all_spirit_roots", amount: -1 }], "Begin each run with: -1 to all Spirit Roots."],
  [[{ id: "add_cultivation_points", amount: 3 }], "Begin each run with: +3 starting Cultivation Points."],
  [[{ id: "grant_ability_reward", abilityId: "basic_1_attack" }], "Begin each run with: Offer Basic Attack as a starting reward."],
  [
    [{ id: "add_passive_slots", amount: 1 }, { id: "add_passive_ability", abilityId: "iron_skin" }],
    "Begin each run with: +1 starting Passive slot (max 4); Start with Iron Skin equipped."
  ]
]) {
  test(`generated talent description for ${effects.map(effect => effect.id).join(" + ")} reads "${expected}"`, () => {
    const h = harnessWithAbilities();
    assert.equal(describe(h, talent("t", effects)), expected);
  });
}

test("descriptionOverride replaces the generated talent description", () => {
  const h = harnessWithAbilities();
  const overridden = talent("glass_flame", [{ id: "add_max_hp", amount: -10 }], { descriptionOverride: "High risk Fire start." });
  assert.equal(describe(h, overridden), "High risk Fire start.");
});

test("negative trade-off amounts on non-zero effects validate cleanly", () => {
  const h = harnessWithAbilities();
  const result = analyze(h, {
    talents: [
      talent("glass_flame", [
        { id: "add_max_hp", amount: -10 },
        { id: "add_spirit_root", element: "fire", amount: 8 },
        { id: "add_spirit_root", element: "water", amount: -4 }
      ], { rarity: "rare" }),
      talent("blade_gift", [{ id: "grant_ability_reward", abilityId: "basic_1_attack" }], { rarity: "uncommon" }),
      ...FILLER_TALENTS
    ]
  });
  assert.deepEqual(result.errors, []);
  assert.deepEqual(result.warnings, []);
});

test("offering a PASSIVE ability as a starting reward warns without erroring", () => {
  const h = harnessWithAbilities();
  const result = analyze(h, {
    talents: [talent("passive_gift", [{ id: "grant_ability_reward", abilityId: "iron_skin" }], { rarity: "legendary" }), ...FILLER_TALENTS]
  });
  assert.deepEqual(result.errors, []);
  assert.equal(result.warnings.length, 1);
  assert.match(result.warnings[0], /PASSIVE ability/);
});

test("catalogs with fewer than 3 talents are rejected", () => {
  const h = harnessWithAbilities();
  const result = analyze(h, { talents: FILLER_TALENTS });
  assert.ok(result.errors.some(e => /at least 3/.test(e)), JSON.stringify(result.errors));
});

for (const [name, badTalent, pattern] of [
  ["duplicate talent IDs", talent("filler_hp", [{ id: "add_max_hp", amount: 2 }]), /duplicate Talent ID "filler_hp"/],
  ["unknown rarities", talent("mythic", [{ id: "add_max_hp", amount: 2 }], { rarity: "mythic" }), /\.rarity: must be one of/],
  ["zero amounts on non-zero-integer effects", talent("zero_hp", [{ id: "add_max_hp", amount: 0 }]), /non-zero integer/],
  ["non-positive amounts on positive-integer effects", talent("zero_cult", [{ id: "add_cultivation_points", amount: 0 }]), /integer >= 1/],
  ["blank descriptionOverride", talent("blank", [{ id: "add_max_hp", amount: 2 }], { descriptionOverride: "   " }), /descriptionOverride/],
  ["unknown run-start effect IDs", talent("unknown", [{ id: "unknown_eff" }]), /unknown run-start effect ID "unknown_eff"/]
]) {
  test(`talent validation rejects ${name}`, () => {
    const h = harnessWithAbilities();
    const result = analyze(h, { talents: [...FILLER_TALENTS, badTalent] });
    assert.ok(result.errors.some(e => pattern.test(e)), JSON.stringify(result.errors));
  });
}

const RELOAD_INITIAL = JSON.stringify({
  talents: [
    { id: "t1", name: "One", rarity: "common", effects: [{ id: "add_max_hp", amount: 5 }] },
    { id: "t2", name: "Two", rarity: "uncommon", effects: [{ id: "add_all_spirit_roots", amount: 1 }] },
    { id: "t3", name: "Three", rarity: "rare", effects: [{ id: "add_cultivation_points", amount: 1 }] }
  ]
});

test("reloading project talents keeps the selected talent selected by ID", async () => {
  const h = createEditorHarness({ fetches: { "../data/talents.json": RELOAD_INITIAL } });
  await vm.runInContext("loadProjectTalents()", h.context);
  vm.runInContext("selectedIndex = 1", h.context);

  h.state.fetches["../data/talents.json"] = JSON.stringify({
    talents: [
      { id: "t3", name: "Three", rarity: "rare", effects: [{ id: "add_cultivation_points", amount: 1 }] },
      { id: "t2", name: "Two Updated", rarity: "legendary", effects: [{ id: "add_all_spirit_roots", amount: 2 }] },
      { id: "t1", name: "One", rarity: "common", effects: [{ id: "add_max_hp", amount: 5 }] }
    ]
  });
  await h.nodes.btnReload.onclick();
  assert.equal(vm.runInContext("docRoot.talents[selectedIndex].name", h.context), "Two Updated");
});

test("reload keeps talent edits made while the file is being read", async () => {
  const h = createEditorHarness();
  h.state.files.push({
    name: "talents.json",
    getFile: async () => ({ name: "talents.json", text: async () => RELOAD_INITIAL })
  });
  await h.nodes.btnOpen.onclick();
  let release;
  h.context.injectedHandle = {
    name: "talents.json",
    getFile: () => new Promise(resolve => { release = resolve; })
  };
  vm.runInContext("talentSource = { handle: injectedHandle }", h.context);
  const pending = h.nodes.btnReload.onclick();
  vm.runInContext("docRoot.talents[0].name = 'Local Draft'; documentRevision++; dirty = true;", h.context);
  release({ name: "talents.json", text: async () => RELOAD_INITIAL });
  await pending;
  assert.equal(vm.runInContext("docRoot.talents[0].name", h.context), "Local Draft");
  assert.match(h.alerts.at(-1), /current edits were kept/);
});
