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
