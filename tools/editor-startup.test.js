"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const abilityHtml = fs.readFileSync(path.join(__dirname, "ability-editor.html"), "utf8");
const abilityValidation = abilityHtml.slice(
  abilityHtml.indexOf("function checkImport(parsed)"),
  abilityHtml.indexOf("async function openFile(")
);
const abilityStartup = abilityHtml.slice(
  abilityHtml.indexOf("async function loadProjectAbilities()"),
  abilityHtml.indexOf("loadProjectAbilities();") + "loadProjectAbilities();".length
);
const enemyHtml = fs.readFileSync(path.join(__dirname, "enemy-editor.html"), "utf8");
const enemyStartup = enemyHtml.slice(
  enemyHtml.indexOf("async function loadProjectData("),
  enemyHtml.indexOf('loadProjectData("enemies.json"')
);
const enemyStartupWithCalls = enemyHtml.slice(
  enemyHtml.indexOf("async function loadProjectData("),
  enemyHtml.indexOf("</script>", enemyHtml.indexOf("async function loadProjectData("))
);

function abilityContext(fetch) {
  const messages = [];
  const context = {
    fetch, messages, documentRevision: 0, docRoot: { abilities: [] }, selectedIndex: 0,
    isObject: value => value !== null && typeof value === "object" && !Array.isArray(value),
    setStatus: (message, kind) => messages.push({ message, kind }),
    alert: message => messages.push({ alert: message }),
    renderAll: () => messages.push({ rendered: true })
  };
  return context;
}

test("ability startup loads the actual project document", async () => {
  const data = JSON.parse(fs.readFileSync(path.join(__dirname, "..", "data", "abilities.json"), "utf8"));
  const context = abilityContext(async url => {
    assert.equal(url, "../data/abilities.json");
    return { ok: true, json: async () => data };
  });
  await vm.runInNewContext(abilityValidation + abilityStartup, context);
  assert.deepEqual(context.docRoot, data);
  assert.match(context.messages[0].message, /Loaded project abilities/);
});

test("ability startup reports failure and does not replace newer edits", async () => {
  const failed = abilityContext(async () => ({ ok: false, status: 500 }));
  await vm.runInNewContext(abilityValidation + abilityStartup, failed);
  assert.match(failed.messages[0].message, /not loaded/);
  assert.match(failed.messages[1].alert, /HTTP 500/);
  assert.match(failed.messages[1].alert, /Open abilities\.json.*data\\abilities\.json/);
  assert.equal(failed.docRoot.abilities.length, 0);

  let release;
  const waiting = abilityContext(() => new Promise(resolve => { release = resolve; }));
  const pending = vm.runInNewContext(abilityValidation + abilityStartup, waiting);
  waiting.documentRevision++;
  waiting.docRoot.abilities.push({ id: "draft" });
  release({ ok: true, json: async () => ({ abilities: [] }) });
  await pending;
  assert.equal(waiting.docRoot.abilities[0].id, "draft");
  assert.equal(waiting.messages.length, 0);
});

test("enemy startup guides file selection when local reads are blocked", async () => {
  const alerts = [];
  const requests = [];
  const abilityStatus = {};
  const context = {
    fetch: async url => { requests.push(url); throw new TypeError("Failed to fetch"); },
    enemyLoadRevision: 0, abilityLoadRevision: 0, enemiesDirty: false,
    setFileStatus: (message, kind) => { context.enemyStatus = { message, kind }; },
    document: { getElementById: () => abilityStatus },
    alert: message => alerts.push(message)
  };
  vm.runInNewContext(enemyStartupWithCalls, context);
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(requests, ["../data/enemies.json", "../data/abilities.json"]);
  assert.match(context.enemyStatus.message, /not loaded/);
  assert.match(abilityStatus.textContent, /not loaded/);
  assert.match(alerts[0], /Open enemies\.json.*data\\enemies\.json/);
  assert.match(alerts[1], /Open abilities\.json.*data\\abilities\.json/);
});

test("enemy startup loads both project documents when local reads are allowed", async () => {
  const loaded = {};
  const context = {
    fetch: async url => ({
      ok: true,
      text: async () => fs.readFileSync(path.join(__dirname, url), "utf8")
    }),
    enemyLoadRevision: 0, abilityLoadRevision: 0, enemiesDirty: false,
    loadEnemiesText: text => { loaded.enemies = JSON.parse(text); return true; },
    loadAbilitiesText: text => { loaded.abilities = JSON.parse(text); return true; },
    enemiesFileHandle: "previous",
    alert: message => { throw new Error(message); }
  };
  vm.runInNewContext(enemyStartupWithCalls, context);
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(loaded.enemies, JSON.parse(fs.readFileSync(path.join(__dirname, "..", "data", "enemies.json"), "utf8")));
  assert.deepEqual(loaded.abilities, JSON.parse(fs.readFileSync(path.join(__dirname, "..", "data", "abilities.json"), "utf8")));
  assert.equal(context.enemiesFileHandle, null);
});

test("enemy startup fetch helper reports errors and ignores stale responses", async () => {
  let release;
  const context = {
    fetch: () => new Promise(resolve => { release = resolve; }),
    current: 0, applied: [], errors: []
  };
  vm.runInNewContext(enemyStartup, context);
  const pending = context.loadProjectData("enemies.json", 0, () => context.current,
    text => context.applied.push(text), error => context.errors.push(error.message));
  context.current = 1;
  release({ ok: true, text: async () => "old" });
  await pending;
  assert.deepEqual(context.applied, []);

  context.fetch = async () => ({ ok: false, status: 404 });
  await context.loadProjectData("enemies.json", 1, () => context.current,
    text => context.applied.push(text), error => context.errors.push(error.message));
  assert.deepEqual(context.errors, ["HTTP 404"]);
});

function reloadHarness(html, isAbility) {
  const script = html.match(/<script>\s*((?:"use strict";|const ELEMENTS)[\s\S]*?)<\/script>/)[1];
  const nodes = {};
  const alerts = [];
  const state = { confirm: true, files: [], fetches: {} };
  const context = vm.createContext({
    window: { showOpenFilePicker: async () => [state.files.shift()] },
    document: {
      getElementById: id => nodes[id] ||= { value: "", click() {} },
      createElement: () => ({})
    },
    fetch: async url => {
      if (!(url in state.fetches)) throw new Error("offline");
      return { ok: true, text: async () => state.fetches[url] };
    },
    confirm: () => state.confirm,
    alert: message => alerts.push(message)
  });
  vm.runInContext(script.slice(0, script.indexOf("window.addEventListener")), context);
  vm.runInContext(isAbility
    ? "renderAll = () => {}; renderSidebar = () => {}; refreshPreview = () => {};"
    : "renderAll = () => {};", context);
  return { context, nodes, alerts, state };
}

function mutableFile(name, text) {
  const state = { text };
  const handle = {
    name,
    getFile: async () => {
      const snapshot = state.text;
      return { name, text: async () => snapshot };
    }
  };
  return { handle, state };
}

test("ability reload rereads its handle, preserves selection, and protects dirty edits", async () => {
  const h = reloadHarness(abilityHtml, true);
  const file = mutableFile("abilities.json", JSON.stringify({ abilities: [
    { id: "one", name: "One", type: "ACTIVE", cost: [], effects: ["attack"] },
    { id: "two", name: "Two", type: "ACTIVE", cost: [], effects: ["attack"] }
  ] }));
  h.state.files.push(file.handle);
  await h.nodes.btnOpen.onclick();
  vm.runInContext("selectedIndex = 1", h.context);
  file.state.text = JSON.stringify({ abilities: [
    { id: "two", name: "Updated", type: "ACTIVE", cost: [], effects: ["attack"] }
  ] });
  await h.nodes.btnReload.onclick();
  assert.equal(vm.runInContext("docRoot.abilities[selectedIndex].name", h.context), "Updated");
  assert.equal(vm.runInContext("fileHandle !== null", h.context), true);

  vm.runInContext("dirty = true; docRoot.abilities[0].name = 'Draft'; documentRevision++", h.context);
  h.state.confirm = false;
  await h.nodes.btnReload.onclick();
  assert.equal(vm.runInContext("docRoot.abilities[0].name", h.context), "Draft");
  h.state.confirm = true;
  file.state.text = "{";
  await h.nodes.btnReload.onclick();
  assert.equal(vm.runInContext("docRoot.abilities[0].name", h.context), "Draft");
  assert.match(h.alerts.at(-1), /Could not reload abilities file/);
});

test("ability reload rejects stale reads and explains missing reusable handles", async () => {
  const h = reloadHarness(abilityHtml, true);
  const file = mutableFile("abilities.json", '{"abilities":[]}');
  h.state.files.push(file.handle);
  await h.nodes.btnOpen.onclick();
  let release;
  file.handle.getFile = () => new Promise(resolve => { release = resolve; });
  const pending = h.nodes.btnReload.onclick();
  vm.runInContext("docRoot.abilities.push({id:'draft'}); documentRevision++", h.context);
  release({ name: "abilities.json", text: async () => '{"abilities":[]}' });
  await pending;
  assert.equal(vm.runInContext("docRoot.abilities[0].id", h.context), "draft");
  assert.match(h.alerts.at(-1), /current edits were kept/);
  vm.runInContext("abilitySource = {reselect:true}", h.context);
  await h.nodes.btnReload.onclick();
  assert.match(h.alerts.at(-1), /Use Open abilities.json/);
});

test("enemy editor independently reloads its opened enemies and ability catalog", async () => {
  const h = reloadHarness(enemyHtml, false);
  const enemies = JSON.parse(fs.readFileSync(path.join(__dirname, "..", "data", "enemies.json"), "utf8"));
  const enemyFile = mutableFile("enemies.json", JSON.stringify(enemies));
  const abilityFile = mutableFile("abilities.json", '{"abilities":[{"id":"a","name":"Old","type":"ACTIVE"}]}');
  h.state.files.push(enemyFile.handle, abilityFile.handle);
  await h.nodes.btnOpenEnemies.onclick();
  await h.nodes.btnOpenAbilities.onclick();
  enemyFile.state.text = JSON.stringify({ ...enemies, enemies: enemies.enemies.map((enemy, index) =>
    index === 0 ? { ...enemy, name: "Updated enemy" } : enemy) });
  abilityFile.state.text = '{"abilities":[{"id":"a","name":"Updated ability","type":"ACTIVE"}]}';
  await h.nodes.btnReloadAbilities.onclick();
  assert.equal(vm.runInContext("abilityCatalog[0].name", h.context), "Updated ability");
  await h.nodes.btnReloadEnemies.onclick();
  assert.equal(vm.runInContext("docRoot.enemies[0].name", h.context), "Updated enemy");
  assert.equal(vm.runInContext("enemiesFileHandle !== null", h.context), true);

  vm.runInContext("docRoot.enemies[0].name = 'Draft'; enemiesDirty = true", h.context);
  h.state.confirm = false;
  await h.nodes.btnReloadEnemies.onclick();
  assert.equal(vm.runInContext("docRoot.enemies[0].name", h.context), "Draft");
  h.state.confirm = true;
  enemyFile.state.text = "{";
  await h.nodes.btnReloadEnemies.onclick();
  assert.equal(vm.runInContext("docRoot.enemies[0].name", h.context), "Draft");
  assert.match(h.alerts.at(-1), /Failed to parse JSON/);
});

test("reload can refetch project files and reports unavailable sources", async () => {
  const h = reloadHarness(enemyHtml, false);
  h.state.fetches["../data/abilities.json"] = '{"abilities":[{"id":"new","name":"New","type":"ACTIVE"}]}';
  vm.runInContext("abilitiesSource = {url:'../data/abilities.json'}", h.context);
  await h.nodes.btnReloadAbilities.onclick();
  assert.equal(vm.runInContext("abilityCatalog[0].id", h.context), "new");
  vm.runInContext("abilitiesSource = {reselect:true}", h.context);
  await h.nodes.btnReloadAbilities.onclick();
  assert.match(h.alerts.at(-1), /Use Open abilities.json/);
});

test("reload does not replace enemy edits made while a file is being read", async () => {
  const h = reloadHarness(enemyHtml, false);
  const enemies = fs.readFileSync(path.join(__dirname, "..", "data", "enemies.json"), "utf8");
  const file = mutableFile("enemies.json", enemies);
  h.state.files.push(file.handle);
  await h.nodes.btnOpenEnemies.onclick();
  let release;
  file.handle.getFile = () => new Promise(resolve => { release = resolve; });
  const pending = h.nodes.btnReloadEnemies.onclick();
  vm.runInContext("docRoot.enemies[0].name = 'New draft'; enemiesDirty = true", h.context);
  release({ name: "enemies.json", text: async () => enemies });
  await pending;
  assert.equal(vm.runInContext("docRoot.enemies[0].name", h.context), "New draft");
  assert.match(h.alerts.at(-1), /current edits were kept/);
});

test("ability project reload reports read errors without replacing the document", async () => {
  const h = reloadHarness(abilityHtml, true);
  h.state.fetches["../data/abilities.json"] = '{"abilities":[{"id":"current","name":"Current","type":"ACTIVE","cost":[],"effects":["attack"]}]}';
  vm.runInContext("abilitySource = {url:'../data/abilities.json'}", h.context);
  await h.nodes.btnReload.onclick();
  assert.equal(vm.runInContext("docRoot.abilities[0].id", h.context), "current");
  delete h.state.fetches["../data/abilities.json"];
  await h.nodes.btnReload.onclick();
  assert.equal(vm.runInContext("docRoot.abilities[0].id", h.context), "current");
  assert.match(h.alerts.at(-1), /Could not reload abilities file: offline/);
});

test("saving while an ability reload is pending keeps the saved draft", async () => {
  const h = reloadHarness(abilityHtml, true);
  const file = mutableFile("abilities.json",
    '{"abilities":[{"id":"one","name":"Old","type":"ACTIVE","cost":[],"effects":[{"id":"attack","amount":3}]}]}');
  h.state.files.push(file.handle);
  await h.nodes.btnOpen.onclick();
  vm.runInContext("docRoot.abilities[0].name = 'Draft'; dirty = true; documentRevision++", h.context);
  let release;
  file.handle.getFile = () => new Promise(resolve => { release = resolve; });
  file.handle.createWritable = async () => ({
    write: async text => { file.state.text = text; },
    close: async () => {}
  });
  const pending = h.nodes.btnReload.onclick();
  await h.nodes.btnSave.onclick();
  release({ name: "abilities.json", text: async () =>
    '{"abilities":[{"id":"one","name":"Old","type":"ACTIVE","cost":[],"effects":[{"id":"attack","amount":3}]}]}' });
  await pending;
  assert.equal(vm.runInContext("docRoot.abilities[0].name", h.context), "Draft");
  assert.equal(JSON.parse(file.state.text).abilities[0].name, "Draft");
  assert.match(h.alerts.at(-1), /current edits were kept/);
});
