"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const localizationDir = path.join(__dirname, "..", "data", "localization");

function harness(prefix = "ability") {
  const actions = Object.fromEntries(
    ["open", "new", "save", "download", "status", "file", "warning"].map(name => [name, {}])
  );
  const toolbar = { querySelector: selector => actions[selector.match(/"([^"]+)"/)[1]] };
  const alerts = [];
  const listeners = {};
  const state = { name: "fr.json", disk: "{}", confirm: true, prompt: "fr", downloads: [] };
  const fileHandle = {
    get name() { return state.name; },
    getFile: async () => ({ name: state.name, text: async () => state.disk }),
    createWritable: async () => ({
      write: async value => {
        if (state.failWrite) throw new Error("write denied");
        state.pending = value;
      },
      close: async () => { state.disk = state.pending; }
    })
  };
  const document = {
    getElementById: () => toolbar,
    createElement: type => ({
      type, dataset: {}, setAttribute() {}, append(...children) { this.children = children; },
      click() { if (type === "a") state.downloads.push(this.download); }
    })
  };
  const window = {
    showOpenFilePicker: async () => [fileHandle],
    showSaveFilePicker: async () => fileHandle,
    addEventListener: (name, callback) => { listeners[name] = callback; }
  };
  const context = {
    window, document, Intl, Blob, URL: { createObjectURL: () => "blob:test", revokeObjectURL() {} },
    setTimeout: callback => callback(), confirm: () => state.confirm,
    prompt: () => state.prompt, alert: message => alerts.push(message)
  };
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, "locale-editor.js"), "utf8"), context);
  const component = window.KarmicLocaleEditor.create({
    prefix, onCatalogChange() {}, isValidId: item => item.valid !== false
  });
  function field(item) {
    const container = { dataset: {}, append(...children) { this.children = children; } };
    component.renderItem(container, item);
    return container.children[1];
  }
  return { actions, alerts, component, field, listeners, state, window };
}

const BASIC_ATTACK = { id: "basic_attack", name: "Basic Attack" };

async function openCatalog(h, catalog, name = "fr.json") {
  h.state.name = name;
  h.state.disk = typeof catalog === "string" ? catalog : JSON.stringify(catalog);
  await h.actions.open.onclick();
}

function translate(h, item, value) {
  const input = h.field(item);
  input.value = value;
  input.oninput();
}

async function dirtyDraft(prefix) {
  const h = harness(prefix);
  await openCatalog(h, { "ability.basic_attack.name": "Original" });
  translate(h, BASIC_ATTACK, "Changed");
  return h;
}

test("opening a locale shows the existing translation for an item's key", async () => {
  const h = harness();
  await openCatalog(h, { "ability.basic_attack.name": "Attaque" });
  assert.equal(h.field(BASIC_ATTACK).value, "Attaque");
});

test("editing a translation marks the locale as unsaved", async () => {
  const h = await dirtyDraft();
  assert.match(h.actions.status.textContent, /unsaved/);
});

test("saving a blank translation removes its key while preserving unrelated keys and UTF-8", async () => {
  const h = harness();
  await openCatalog(h, {
    "ability.basic_attack.name": "Attaque",
    "enemy.1.name": "Épéiste",
    "ui.title": "Accueil"
  });
  translate(h, BASIC_ATTACK, "  ");
  await h.actions.save.onclick();
  assert.deepEqual(JSON.parse(h.state.disk), { "enemy.1.name": "Épéiste", "ui.title": "Accueil" });
  assert.match(h.actions.status.textContent, /Saved locale/);
});

for (const [name, text, filename, alert] of [
  ["duplicate keys", '{"a":"1","\\u0061":"2"}', "fr.json", /Duplicate locale key/],
  ["non-string values", '{"a":1}', "fr.json", /non-empty strings/],
  ["blank values", '{"a":""}', "fr.json", /non-empty strings/],
  ["nested objects", '{"a":{}}', "fr.json", /non-empty strings/],
  ["malformed JSON", "{", "fr.json", /Could not open locale/],
  ["the English base catalog", "{}", "en.json", /other than en/]
]) {
  test(`opening a catalog with ${name} is rejected and keeps the current draft`, async () => {
    const h = harness();
    await openCatalog(h, { "ability.basic_attack.name": "Original" });
    await openCatalog(h, text, filename);
    assert.equal(h.alerts.length, 1);
    assert.match(h.alerts[0], alert);
    assert.equal(h.field(BASIC_ATTACK).value, "Original");
  });
}

test("New locale keeps the unsaved draft when discarding is declined", async () => {
  const h = await dirtyDraft();
  h.state.confirm = false;
  h.state.prompt = "de";
  h.actions.new.onclick();
  assert.equal(h.field(BASIC_ATTACK).value, "Changed");
});

test("beforeunload is prevented while the locale has unsaved changes", async () => {
  const h = await dirtyDraft();
  let prevented = false;
  h.listeners.beforeunload({ preventDefault() { prevented = true; } });
  assert.equal(prevented, true);
});

test("translation fields are disabled for items with invalid IDs", () => {
  const h = harness("enemy");
  h.actions.new.onclick();
  assert.equal(h.field({ id: 1, name: "Fool", valid: false }).disabled, true);
});

test("renaming an item ID warns that translations do not move", () => {
  const h = harness("enemy");
  h.actions.new.onclick();
  h.component.idChanged(1, 2);
  assert.match(h.actions.warning.textContent, /do not move translations/);
});

test("deleting an item warns which translation key may be orphaned", () => {
  const h = harness("enemy");
  assert.match(h.component.deletionWarning({ id: 1 }), /enemy\.1\.name/);
});

test("declining to overwrite an externally changed file keeps the disk file and the draft", async () => {
  const h = await dirtyDraft();
  h.state.disk = '{"ui.title":"External"}';
  h.state.confirm = false;
  await h.actions.save.onclick();
  assert.equal(h.state.disk, '{"ui.title":"External"}');
  assert.match(h.actions.status.textContent, /unsaved/);
});

test("a failed write alerts and leaves both the disk file and draft unsaved", async () => {
  const h = await dirtyDraft();
  h.state.failWrite = true;
  await h.actions.save.onclick();
  assert.match(h.alerts.at(-1), /write denied/);
  assert.match(h.actions.status.textContent, /unsaved/);
  assert.equal(h.state.disk, '{"ability.basic_attack.name":"Original"}');
});

test("canceling the open picker keeps the unsaved draft", async () => {
  const h = await dirtyDraft();
  h.window.showOpenFilePicker = async () => { const error = new Error("cancel"); error.name = "AbortError"; throw error; };
  await h.actions.open.onclick();
  assert.equal(h.field(BASIC_ATTACK).value, "Changed");
  assert.match(h.actions.status.textContent, /unsaved/);
});

test("downloading a draft names the file by locale and keeps it marked unsaved", async () => {
  const h = await dirtyDraft();
  h.actions.download.onclick();
  assert.deepEqual(h.state.downloads, ["fr.json"]);
  assert.match(h.actions.status.textContent, /draft still unsaved/);
});

test("saving a new draft does not overwrite an existing file without confirmation", async () => {
  const h = harness();
  h.state.disk = '{"ui.title":"Existing"}';
  h.actions.new.onclick();
  h.state.confirm = false;
  await h.actions.save.onclick();
  assert.equal(h.state.disk, '{"ui.title":"Existing"}');
  assert.match(h.actions.status.textContent, /unsaved/);
});

test("regional English locales such as en-US can be opened", async () => {
  const h = harness();
  await openCatalog(h, {}, "en-US.json");
  assert.deepEqual(h.alerts, []);
  assert.match(h.actions.status.textContent, /en-US/);
});

test("noncanonical locale filenames are rejected with the canonical name", async () => {
  const h = harness();
  await openCatalog(h, {}, "fr-ca.json");
  assert.match(h.alerts.at(-1), /fr-CA\.json/);
});

test("locale filenames with extensions are rejected and keep the open locale", async () => {
  const h = harness();
  await openCatalog(h, {}, "en-US.json");
  await openCatalog(h, {}, "en-US-u-nu-latn.json");
  assert.match(h.alerts.at(-1), /without locale extensions/);
  assert.match(h.actions.status.textContent, /en-US/);
});

test("every non-English project localization file opens cleanly in the locale editor", async () => {
  const files = fs.readdirSync(localizationDir).filter(file => file.endsWith(".json") && file !== "en.json");
  assert.ok(files.length > 0, "expected at least one translation in data/localization");
  for (const file of files) {
    const h = harness();
    await openCatalog(h, fs.readFileSync(path.join(localizationDir, file), "utf8"), file);
    assert.deepEqual(h.alerts, [], file);
    assert.match(h.actions.status.textContent, new RegExp(`Locale: ${file.slice(0, -5)}`), file);
  }
});
