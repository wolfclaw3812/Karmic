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

function readDataText(file) {
  return fs.readFileSync(path.join(__dirname, "..", "data", file), "utf8");
}

function deferred() {
  let release;
  const promise = new Promise(resolve => { release = resolve; });
  return { promise, release: value => release(value) };
}

function abilityContext(fetch) {
  const messages = [];
  return {
    fetch, messages, documentRevision: 0, docRoot: { abilities: [] }, selectedIndex: 0,
    isObject: value => value !== null && typeof value === "object" && !Array.isArray(value),
    setStatus: (message, kind) => messages.push({ message, kind }),
    alert: message => messages.push({ alert: message }),
    renderAll: () => messages.push({ rendered: true })
  };
}

async function runAbilityStartup(fetch) {
  const context = abilityContext(fetch);
  await vm.runInNewContext(abilityValidation + abilityStartup, context);
  return context;
}

test("ability startup loads the project abilities.json", async () => {
  const data = JSON.parse(readDataText("abilities.json"));
  const context = await runAbilityStartup(async url => {
    assert.equal(url, "../data/abilities.json");
    return { ok: true, json: async () => data };
  });
  assert.deepEqual(context.docRoot, data);
  assert.match(context.messages[0].message, /Loaded project abilities/);
});

test("ability startup failure reports the HTTP status, guides file selection, and leaves the document empty", async () => {
  const context = await runAbilityStartup(async () => ({ ok: false, status: 500 }));
  assert.match(context.messages[0].message, /not loaded/);
  assert.match(context.messages[1].alert, /HTTP 500/);
  assert.match(context.messages[1].alert, /Open abilities\.json.*data\\abilities\.json/);
  assert.equal(context.docRoot.abilities.length, 0);
});

test("ability startup ignores a response that arrives after local edits", async () => {
  const response = deferred();
  const context = abilityContext(() => response.promise);
  const pending = vm.runInNewContext(abilityValidation + abilityStartup, context);
  context.documentRevision++;
  context.docRoot.abilities.push({ id: "draft" });
  response.release({ ok: true, json: async () => ({ abilities: [] }) });
  await pending;
  assert.equal(context.docRoot.abilities[0].id, "draft");
  assert.equal(context.messages.length, 0);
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

test("enemy startup loads the project enemies.json and abilities.json", async () => {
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
  assert.deepEqual(loaded.enemies, JSON.parse(readDataText("enemies.json")));
  assert.deepEqual(loaded.abilities, JSON.parse(readDataText("abilities.json")));
  assert.equal(context.enemiesFileHandle, null);
});

function enemyFetchHelper(fetch) {
  const context = { fetch, current: 0, applied: [], errors: [] };
  vm.runInNewContext(enemyStartup, context);
  context.load = revision => context.loadProjectData("enemies.json", revision, () => context.current,
    text => context.applied.push(text), error => context.errors.push(error.message));
  return context;
}

test("enemy startup fetch helper ignores responses for a stale revision", async () => {
  const response = deferred();
  const context = enemyFetchHelper(() => response.promise);
  const pending = context.load(0);
  context.current = 1;
  response.release({ ok: true, text: async () => "old" });
  await pending;
  assert.deepEqual(context.applied, []);
});

test("enemy startup fetch helper reports HTTP errors", async () => {
  const context = enemyFetchHelper(async () => ({ ok: false, status: 404 }));
  await context.load(0);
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
  const run = code => vm.runInContext(code, context);
  return { context, nodes, alerts, state, run };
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

// Makes the next getFile() wait until the returned release() is called with the file text.
function pauseNextRead(file) {
  const read = deferred();
  file.handle.getFile = () => read.promise;
  return text => read.release({ name: file.handle.name, text: async () => text });
}

function ability(id, name) {
  return { id, name, type: "ACTIVE", cost: [], effects: ["attack"] };
}

async function openAbilityEditor(abilities) {
  const h = reloadHarness(abilityHtml, true);
  const file = mutableFile("abilities.json", JSON.stringify({ abilities }));
  h.state.files.push(file.handle);
  await h.nodes.btnOpen.onclick();
  return { h, file };
}

async function openDirtyAbilityEditor() {
  const opened = await openAbilityEditor([ability("one", "One")]);
  opened.h.run("dirty = true; docRoot.abilities[0].name = 'Draft'; documentRevision++");
  return opened;
}

test("ability reload rereads the opened handle and keeps the selected ability by ID", async () => {
  const { h, file } = await openAbilityEditor([ability("one", "One"), ability("two", "Two")]);
  h.run("selectedIndex = 1");
  file.state.text = JSON.stringify({ abilities: [ability("two", "Updated")] });
  await h.nodes.btnReload.onclick();
  assert.equal(h.run("docRoot.abilities[selectedIndex].name"), "Updated");
  assert.equal(h.run("fileHandle !== null"), true);
});

test("ability reload keeps dirty edits when discarding is declined", async () => {
  const { h } = await openDirtyAbilityEditor();
  h.state.confirm = false;
  await h.nodes.btnReload.onclick();
  assert.equal(h.run("docRoot.abilities[0].name"), "Draft");
});

test("ability reload of an unparseable file alerts and keeps the document", async () => {
  const { h, file } = await openDirtyAbilityEditor();
  file.state.text = "{";
  await h.nodes.btnReload.onclick();
  assert.equal(h.run("docRoot.abilities[0].name"), "Draft");
  assert.match(h.alerts.at(-1), /Could not reload abilities file/);
});

test("ability reload keeps edits made while the file is being read", async () => {
  const { h, file } = await openAbilityEditor([]);
  const release = pauseNextRead(file);
  const pending = h.nodes.btnReload.onclick();
  h.run("docRoot.abilities.push({id:'draft'}); documentRevision++");
  release('{"abilities":[]}');
  await pending;
  assert.equal(h.run("docRoot.abilities[0].id"), "draft");
  assert.match(h.alerts.at(-1), /current edits were kept/);
});

test("ability reload without a reusable source tells the user to open the file", async () => {
  const h = reloadHarness(abilityHtml, true);
  h.run("abilitySource = {reselect:true}");
  await h.nodes.btnReload.onclick();
  assert.match(h.alerts.at(-1), /Use Open abilities.json/);
});

test("ability project reload reports fetch errors without replacing the document", async () => {
  const h = reloadHarness(abilityHtml, true);
  h.state.fetches["../data/abilities.json"] = JSON.stringify({ abilities: [ability("current", "Current")] });
  h.run("abilitySource = {url:'../data/abilities.json'}");
  await h.nodes.btnReload.onclick();
  assert.equal(h.run("docRoot.abilities[0].id"), "current");
  delete h.state.fetches["../data/abilities.json"];
  await h.nodes.btnReload.onclick();
  assert.equal(h.run("docRoot.abilities[0].id"), "current");
  assert.match(h.alerts.at(-1), /Could not reload abilities file: offline/);
});

test("saving while an ability reload is pending keeps and writes the saved draft", async () => {
  const original = JSON.stringify({ abilities: [{ id: "one", name: "Old", type: "ACTIVE", cost: [], effects: [{ id: "attack", amount: 3 }] }] });
  const h = reloadHarness(abilityHtml, true);
  const file = mutableFile("abilities.json", original);
  h.state.files.push(file.handle);
  await h.nodes.btnOpen.onclick();
  h.run("docRoot.abilities[0].name = 'Draft'; dirty = true; documentRevision++");
  const release = pauseNextRead(file);
  file.handle.createWritable = async () => ({
    write: async text => { file.state.text = text; },
    close: async () => {}
  });
  const pending = h.nodes.btnReload.onclick();
  await h.nodes.btnSave.onclick();
  release(original);
  await pending;
  assert.equal(h.run("docRoot.abilities[0].name"), "Draft");
  assert.equal(JSON.parse(file.state.text).abilities[0].name, "Draft");
  assert.match(h.alerts.at(-1), /current edits were kept/);
});

async function openEnemyEditor() {
  const h = reloadHarness(enemyHtml, false);
  const enemiesText = readDataText("enemies.json");
  const enemyFile = mutableFile("enemies.json", enemiesText);
  const abilityFile = mutableFile("abilities.json", '{"abilities":[{"id":"a","name":"Old","type":"ACTIVE"}]}');
  h.state.files.push(enemyFile.handle, abilityFile.handle);
  await h.nodes.btnOpenEnemies.onclick();
  await h.nodes.btnOpenAbilities.onclick();
  return { h, enemyFile, abilityFile, enemies: JSON.parse(enemiesText) };
}

async function openDirtyEnemyEditor() {
  const opened = await openEnemyEditor();
  opened.h.run("docRoot.enemies[0].name = 'Draft'; enemiesDirty = true");
  return opened;
}

test("enemy editor reloads its opened ability catalog", async () => {
  const { h, abilityFile } = await openEnemyEditor();
  abilityFile.state.text = '{"abilities":[{"id":"a","name":"Updated ability","type":"ACTIVE"}]}';
  await h.nodes.btnReloadAbilities.onclick();
  assert.equal(h.run("abilityCatalog[0].name"), "Updated ability");
});

test("enemy editor reloads its opened enemies file and keeps the handle", async () => {
  const { h, enemyFile, enemies } = await openEnemyEditor();
  enemyFile.state.text = JSON.stringify({ ...enemies, enemies: enemies.enemies.map((enemy, index) =>
    index === 0 ? { ...enemy, name: "Updated enemy" } : enemy) });
  await h.nodes.btnReloadEnemies.onclick();
  assert.equal(h.run("docRoot.enemies[0].name"), "Updated enemy");
  assert.equal(h.run("enemiesFileHandle !== null"), true);
});

test("enemy reload keeps dirty edits when discarding is declined", async () => {
  const { h } = await openDirtyEnemyEditor();
  h.state.confirm = false;
  await h.nodes.btnReloadEnemies.onclick();
  assert.equal(h.run("docRoot.enemies[0].name"), "Draft");
});

test("enemy reload of an unparseable file alerts and keeps the document", async () => {
  const { h, enemyFile } = await openDirtyEnemyEditor();
  enemyFile.state.text = "{";
  await h.nodes.btnReloadEnemies.onclick();
  assert.equal(h.run("docRoot.enemies[0].name"), "Draft");
  assert.match(h.alerts.at(-1), /Failed to parse JSON/);
});

test("enemy reload keeps edits made while the file is being read", async () => {
  const { h, enemyFile } = await openEnemyEditor();
  const release = pauseNextRead(enemyFile);
  const pending = h.nodes.btnReloadEnemies.onclick();
  h.run("docRoot.enemies[0].name = 'New draft'; enemiesDirty = true");
  release(readDataText("enemies.json"));
  await pending;
  assert.equal(h.run("docRoot.enemies[0].name"), "New draft");
  assert.match(h.alerts.at(-1), /current edits were kept/);
});

test("enemy editor refetches its ability catalog from the project URL", async () => {
  const h = reloadHarness(enemyHtml, false);
  h.state.fetches["../data/abilities.json"] = '{"abilities":[{"id":"new","name":"New","type":"ACTIVE"}]}';
  h.run("abilitiesSource = {url:'../data/abilities.json'}");
  await h.nodes.btnReloadAbilities.onclick();
  assert.equal(h.run("abilityCatalog[0].id"), "new");
});

test("enemy editor ability reload without a reusable source tells the user to open the file", async () => {
  const h = reloadHarness(enemyHtml, false);
  h.run("abilitiesSource = {reselect:true}");
  await h.nodes.btnReloadAbilities.onclick();
  assert.match(h.alerts.at(-1), /Use Open abilities.json/);
});
