"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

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

test("locale edits preserve unrelated keys and UTF-8 while blank removes a key", async () => {
  const h = harness();
  h.state.disk = JSON.stringify({
    "ability.basic_attack.name": "Attaque",
    "enemy.1.name": "Épéiste",
    "ui.title": "Accueil"
  });
  await h.actions.open.onclick();
  const input = h.field({ id: "basic_attack", name: "Basic Attack" });
  assert.equal(input.value, "Attaque");
  input.value = "  ";
  input.oninput();
  assert.match(h.actions.status.textContent, /unsaved/);
  await h.actions.save.onclick();
  assert.deepEqual(JSON.parse(h.state.disk), { "enemy.1.name": "Épéiste", "ui.title": "Accueil" });
  assert.match(h.actions.status.textContent, /Saved locale/);
});

test("rejects malformed, duplicate, non-flat, blank, and English catalogs without replacing the draft", async () => {
  const h = harness();
  h.state.disk = '{"ability.basic_attack.name":"Original"}';
  await h.actions.open.onclick();
  for (const invalid of ['{"a":"1","\\u0061":"2"}', '{"a":1}', '{"a":""}', '{"a":{}}', '{']) {
    h.state.disk = invalid;
    await h.actions.open.onclick();
    assert.equal(h.field({ id: "basic_attack", name: "Basic Attack" }).value, "Original");
  }
  h.state.name = "en.json";
  h.state.disk = "{}";
  await h.actions.open.onclick();
  assert.equal(h.field({ id: "basic_attack", name: "Basic Attack" }).value, "Original");
  assert.equal(h.alerts.length, 6);
  assert.match(h.alerts[0], /Duplicate locale key/);
});

test("protects dirty changes, warns about IDs, and prevents invalid-ID editing", async () => {
  const h = harness("enemy");
  h.actions.new.onclick();
  const input = h.field({ id: 1, name: "Fool" });
  input.value = "Malchanceux";
  input.oninput();
  h.state.confirm = false;
  h.state.prompt = "de";
  h.actions.new.onclick();
  assert.equal(h.field({ id: 1, name: "Fool" }).value, "Malchanceux");
  assert.equal(h.field({ id: 1, name: "Fool", valid: false }).disabled, true);
  h.component.idChanged(1, 2);
  assert.match(h.actions.warning.textContent, /do not move translations/);
  assert.match(h.component.deletionWarning({ id: 1 }), /enemy\.1\.name/);
  let prevented = false;
  h.listeners.beforeunload({ preventDefault() { prevented = true; } });
  assert.equal(prevented, true);
});

test("preserves dirty state after canceled, failed, or externally conflicting saves", async () => {
  const h = harness();
  h.state.disk = '{"ability.basic_attack.name":"Original"}';
  await h.actions.open.onclick();
  const input = h.field({ id: "basic_attack", name: "Basic Attack" });
  input.value = "Changed";
  input.oninput();
  h.state.disk = '{"ui.title":"External"}';
  h.state.confirm = false;
  await h.actions.save.onclick();
  assert.equal(h.state.disk, '{"ui.title":"External"}');
  assert.match(h.actions.status.textContent, /unsaved/);
  h.state.confirm = true;
  h.state.disk = '{"ability.basic_attack.name":"Original"}';
  h.state.failWrite = true;
  await h.actions.save.onclick();
  assert.match(h.alerts.at(-1), /write denied/);
  assert.match(h.actions.status.textContent, /unsaved/);
  assert.equal(h.state.disk, '{"ability.basic_attack.name":"Original"}');
  h.window.showOpenFilePicker = async () => { const error = new Error("cancel"); error.name = "AbortError"; throw error; };
  await h.actions.open.onclick();
  assert.equal(h.field({ id: "basic_attack", name: "Basic Attack" }).value, "Changed");
  assert.match(h.actions.status.textContent, /unsaved/);
  h.actions.download.onclick();
  assert.deepEqual(h.state.downloads, ["fr.json"]);
  assert.match(h.actions.status.textContent, /draft still unsaved/);
});

test("supports regional English while rejecting noncanonical filenames and locale extensions", async () => {
  const h = harness();
  h.state.name = "en-US.json";
  await h.actions.open.onclick();
  assert.match(h.actions.status.textContent, /en-US/);
  h.state.name = "fr-ca.json";
  await h.actions.open.onclick();
  assert.match(h.alerts.at(-1), /fr-CA\.json/);
  h.state.name = "en-US-u-nu-latn.json";
  await h.actions.open.onclick();
  assert.match(h.alerts.at(-1), /without locale extensions/);
  assert.match(h.actions.status.textContent, /en-US/);
});

test("does not overwrite an existing catalog when saving a new draft without confirmation", async () => {
  const h = harness();
  h.state.disk = '{"ui.title":"Existing"}';
  h.actions.new.onclick();
  h.state.confirm = false;
  await h.actions.save.onclick();
  assert.equal(h.state.disk, '{"ui.title":"Existing"}');
  assert.match(h.actions.status.textContent, /unsaved/);
});
