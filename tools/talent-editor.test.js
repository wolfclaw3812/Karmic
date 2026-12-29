"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const talentHtml = fs.readFileSync(path.join(__dirname, "talent-editor.html"), "utf8");
const localeJs = fs.readFileSync(path.join(__dirname, "locale-editor.js"), "utf8");
const runStartJs = fs.readFileSync(path.join(__dirname, "run-start-effects.js"), "utf8");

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

test("generated run-start-effects.js matches editor schemas and project talents.json validates cleanly", () => {
  const h = createEditorHarness();
  const catalogIds = [...vm.runInContext("RUN_START_EFFECTS", h.context)];
  const schemaIds = [...vm.runInContext("Object.keys(EFFECT_SCHEMAS).sort()", h.context)];
  assert.deepEqual(catalogIds, schemaIds);

  const talentsText = fs.readFileSync(path.join(__dirname, "..", "data", "talents.json"), "utf8");
  const abilitiesText = fs.readFileSync(path.join(__dirname, "..", "data", "abilities.json"), "utf8");
  vm.runInContext("loadAbilitiesText(abilitiesInput)", Object.assign(h.context, { abilitiesInput: abilitiesText }));
  vm.runInContext(
    "loadTalentText(talentsInput, 'project talents.json', { url: '../data/talents.json' })",
    Object.assign(h.context, { talentsInput: talentsText })
  );

  const analysis = JSON.parse(vm.runInContext("JSON.stringify(analyzeCatalog())", h.context));
  assert.deepEqual(analysis.errors, []);
  assert.deepEqual(analysis.warnings, []);
  assert.equal(
    vm.runInContext("effectiveTalentDescription(docRoot.talents[0])", h.context),
    "Begin each run with: +5 starting Max HP."
  );
  assert.equal(
    vm.runInContext("effectiveTalentDescription(docRoot.talents[1])", h.context),
    "Begin each run with: +1 to all Spirit Roots."
  );
  assert.equal(
    vm.runInContext("effectiveTalentDescription(docRoot.talents[2])", h.context),
    "Begin each run with: +3 starting Cultivation Points."
  );
  assert.equal(
    vm.runInContext("effectiveTalentDescription(docRoot.talents[3])", h.context),
    "Begin each run with: -1 to all Spirit Roots."
  );
  assert.equal(
    vm.runInContext("effectiveTalentDescription(docRoot.talents[4])", h.context),
    "Begin each run with: +1 starting Passive slot (max 4); Start with Qi Storage equipped."
  );
});

test("editor validation enforces pool minimum, parameterized rules, trade-offs, and ability warnings", () => {
  const h = createEditorHarness();
  vm.runInContext(
    "loadAbilitiesText(JSON.stringify({ abilities: [{ id: 'basic_1_attack', name: 'Basic Attack', type: 'ACTIVE' }, { id: 'iron_skin', name: 'Iron Skin', type: 'PASSIVE' }] }))",
    h.context
  );

  const validTradeoffCatalog = {
    talents: [
      {
        id: "glass_flame",
        name: "Glass Flame",
        rarity: "rare",
        descriptionOverride: "High risk Fire start.",
        effects: [
          { id: "add_max_hp", amount: -10 },
          { id: "add_spirit_root", element: "fire", amount: 8 },
          { id: "add_spirit_root", element: "water", amount: -4 }
        ]
      },
      {
        id: "blade_gift",
        name: "Blade Gift",
        rarity: "uncommon",
        effects: [{ id: "grant_ability_reward", abilityId: "basic_1_attack" }]
      },
      {
        id: "passive_gift",
        name: "Passive Gift",
        rarity: "legendary",
        effects: [{ id: "grant_ability_reward", abilityId: "iron_skin" }]
      }
    ]
  };
  const okResult = JSON.parse(vm.runInContext(
    "candidate = JSON.parse(candidateJson); JSON.stringify(analyzeCatalog(candidate))",
    Object.assign(h.context, { candidateJson: JSON.stringify(validTradeoffCatalog) })
  ));
  assert.equal(okResult.errors.length, 0, JSON.stringify(okResult.errors));
  assert.equal(okResult.warnings.length, 1);
  assert.match(okResult.warnings[0], /PASSIVE ability/);
  assert.equal(
    vm.runInContext("effectiveTalentDescription(candidate.talents[0])", h.context),
    "High risk Fire start."
  );
  assert.equal(
    vm.runInContext("effectiveTalentDescription(candidate.talents[1])", h.context),
    "Begin each run with: Offer Basic Attack as a starting reward."
  );

  const invalidCatalog = {
    talents: [
      { id: "dup", name: "Zero HP", rarity: "mythic", effects: [{ id: "add_max_hp", amount: 0 }] },
      { id: "dup", name: "Bad Cult", rarity: "common", descriptionOverride: "   ", effects: [{ id: "add_cultivation_points", amount: 0 }, { id: "unknown_eff" }] }
    ]
  };
  const badResult = JSON.parse(vm.runInContext(
    "JSON.stringify(analyzeCatalog(JSON.parse(badCandidateJson)))",
    Object.assign(h.context, { badCandidateJson: JSON.stringify(invalidCatalog) })
  ));
  assert.ok(badResult.errors.some(e => /at least 3/.test(e)));
  assert.ok(badResult.errors.some(e => /duplicate Talent ID "dup"/.test(e)));
  assert.ok(badResult.errors.some(e => /\.rarity: must be one of/.test(e)));
  assert.ok(badResult.errors.some(e => /non-zero integer/.test(e)));
  assert.ok(badResult.errors.some(e => /descriptionOverride/.test(e)));
  assert.ok(badResult.errors.some(e => /integer >= 1/.test(e)));
  assert.ok(badResult.errors.some(e => /unknown run-start effect ID "unknown_eff"/.test(e)));
});

test("reload preserves selection and protects concurrent edits", async () => {
  const initial = JSON.stringify({
    talents: [
      { id: "t1", name: "One", rarity: "common", effects: [{ id: "add_max_hp", amount: 5 }] },
      { id: "t2", name: "Two", rarity: "uncommon", effects: [{ id: "add_all_spirit_roots", amount: 1 }] },
      { id: "t3", name: "Three", rarity: "rare", effects: [{ id: "add_cultivation_points", amount: 1 }] }
    ]
  });
  const h = createEditorHarness({ fetches: { "../data/talents.json": initial } });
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

  let release;
  const fileHandle = {
    name: "talents.json",
    getFile: () => new Promise(resolve => { release = resolve; })
  };
  h.state.files.push({
    name: "talents.json",
    getFile: async () => ({ name: "talents.json", text: async () => initial })
  });
  await h.nodes.btnOpen.onclick();
  vm.runInContext("talentSource = { handle: injectedHandle }", Object.assign(h.context, { injectedHandle: fileHandle }));
  const pending = h.nodes.btnReload.onclick();
  vm.runInContext("docRoot.talents[0].name = 'Local Draft'; documentRevision++; dirty = true;", h.context);
  release({ name: "talents.json", text: async () => initial });
  await pending;
  assert.equal(vm.runInContext("docRoot.talents[0].name", h.context), "Local Draft");
  assert.match(h.alerts.at(-1), /current edits were kept/);
});
