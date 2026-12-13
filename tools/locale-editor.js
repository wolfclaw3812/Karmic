(function () {
  "use strict";

  function localeTag(value) {
    let tag;
    try {
      [tag] = Intl.getCanonicalLocales(value);
    } catch (error) {
      throw new Error("Enter a valid locale tag, such as fr or fr-CA.");
    }
    if (!tag || tag === "en" || new Intl.Locale(tag).baseName !== tag) {
      throw new Error("Choose a locale other than en, without locale extensions.");
    }
    return tag;
  }

  function parseCatalog(text) {
    const parsed = JSON.parse(text);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      throw new Error("The locale catalog must be a flat JSON object.");
    }
    for (const [key, value] of Object.entries(parsed)) {
      if (!key.trim() || typeof value !== "string" || !value.trim()) {
        throw new Error("Locale keys and values must be non-empty strings.");
      }
    }

    // JSON.parse accepts duplicate keys, but the game rejects them.
    const keys = new Set();
    const token = /"(?:[^"\\]|\\.)*"/gy;
    let position = text.indexOf("{") + 1;
    const whitespace = () => { while (/\s/.test(text[position] || "") && position < text.length) position++; };
    const readString = () => {
      token.lastIndex = position;
      const match = token.exec(text);
      if (!match) throw new Error("Locale catalogs must contain only string values.");
      position = token.lastIndex;
      return JSON.parse(match[0]);
    };
    whitespace();
    while (text[position] !== "}") {
      const key = readString();
      if (keys.has(key)) throw new Error(`Duplicate locale key: ${key}`);
      keys.add(key);
      whitespace();
      position++; // colon
      whitespace();
      readString();
      whitespace();
      if (text[position] === ",") { position++; whitespace(); }
    }
    return Object.assign(Object.create(null), parsed);
  }

  function create(options) {
    const toolbar = document.getElementById("localeToolbar");
    toolbar.innerHTML = `
      <button type="button" data-action="open">Open locale JSON</button>
      <button type="button" data-action="new">New locale</button>
      <button type="button" data-action="save" disabled>Save locale</button>
      <button type="button" data-action="download" disabled>Download locale</button>
      <span class="status-pill" data-action="status" aria-live="polite">Locale: not open</span>
      <input type="file" accept=".json,application/json" class="hidden" data-action="file">
      <span class="muted" data-action="warning" aria-live="polite"></span>`;
    const element = action => toolbar.querySelector(`[data-action="${action}"]`);
    let tag = null;
    let catalog = null;
    let handle = null;
    let originalText = null;
    let dirty = false;
    let saving = false;
    let warning = "";

    function status(message) {
      element("status").textContent = message || (tag
        ? `Locale: ${tag}${dirty ? " (unsaved changes)" : ""}`
        : "Locale: not open");
      element("status").className = "status-pill" + (dirty ? " warn" : "");
      element("open").disabled = saving;
      element("new").disabled = saving;
      element("save").disabled = !catalog || saving;
      element("download").disabled = !catalog || saving;
      element("warning").textContent = warning;
    }

    function canDiscard() {
      return !dirty || confirm("Discard unsaved locale changes?");
    }

    function filenameTag(filename) {
      if (!filename.endsWith(".json")) throw new Error("The locale filename must end in .json.");
      const original = filename.slice(0, -5);
      const canonical = localeTag(original);
      if (original !== canonical) throw new Error(`Use the canonical locale filename ${canonical}.json.`);
      return canonical;
    }

    async function openFile(file, fileHandle) {
      try {
        const nextTag = filenameTag(file.name);
        const text = await file.text();
        const nextCatalog = parseCatalog(text);
        tag = nextTag;
        catalog = nextCatalog;
        handle = fileHandle;
        originalText = text;
        dirty = false;
        warning = "";
        status();
        options.onCatalogChange();
      } catch (error) {
        alert(`Could not open locale: ${error.message}`);
      }
    }

    function serialized() {
      return JSON.stringify(catalog, null, 2) + "\n";
    }

    function download() {
      const url = URL.createObjectURL(new Blob([serialized()], { type: "application/json" }));
      const link = document.createElement("a");
      link.href = url;
      link.download = `${tag}.json`;
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      status(`Downloaded ${tag}.json${dirty ? " (draft still unsaved)" : ""}`);
    }

    element("open").onclick = async () => {
      if (!canDiscard()) return;
      if (window.showOpenFilePicker) {
        try {
          const [nextHandle] = await window.showOpenFilePicker({
            types: [{ description: "Locale JSON", accept: { "application/json": [".json"] } }]
          });
          await openFile(await nextHandle.getFile(), nextHandle);
          return;
        } catch (error) {
          if (error.name === "AbortError") return;
          alert(`Could not open locale picker: ${error.message}. Choose a file using the fallback picker.`);
        }
      }
      element("file").click();
    };
    element("file").onchange = async event => {
      const file = event.target.files[0];
      if (file) await openFile(file, null);
      event.target.value = "";
    };
    element("new").onclick = () => {
      if (!canDiscard()) return;
      const value = prompt("Locale tag (for example fr or fr-CA):");
      if (value === null) return;
      try {
        const nextTag = localeTag(value.trim());
        tag = nextTag;
        catalog = Object.create(null);
        handle = null;
        originalText = null;
        dirty = true;
        warning = "";
        status();
        options.onCatalogChange();
      } catch (error) {
        alert(error.message);
      }
    };
    element("save").onclick = async () => {
      const text = serialized();
      let savedMessage;
      saving = true;
      status();
      try {
        let destination = handle;
        if (!destination && originalText === null && window.showSaveFilePicker) {
          destination = await window.showSaveFilePicker({
            suggestedName: `${tag}.json`,
            types: [{ description: "Locale JSON", accept: { "application/json": [".json"] } }]
          });
          if (destination.name !== `${tag}.json`) throw new Error(`Save the catalog as ${tag}.json.`);
          const existing = await (await destination.getFile()).text();
          if (existing.trim() && !confirm(
            `${tag}.json already has content. Overwrite it? Open the existing catalog instead to preserve its entries.`
          )) return;
        }
        if (!destination || !destination.createWritable) {
          download();
          return;
        }
        if (handle && await (await handle.getFile()).text() !== originalText
            && !confirm(`The file ${tag}.json changed on disk. Overwrite those changes?`)) return;
        const writable = await destination.createWritable();
        await writable.write(text);
        await writable.close();
        handle = destination;
        originalText = text;
        dirty = serialized() !== text;
        if (!dirty) savedMessage = `Saved locale: ${tag}.json`;
      } catch (error) {
        if (error.name !== "AbortError") alert(`Could not save locale: ${error.message}`);
      } finally {
        saving = false;
        status(savedMessage);
      }
    };
    element("download").onclick = download;
    window.addEventListener("beforeunload", event => {
      if (dirty) { event.preventDefault(); event.returnValue = ""; }
    });

    function renderItem(container, item) {
      container.innerHTML = "";
      container.dataset.localeItem = "";
      const label = document.createElement("label");
      label.setAttribute("for", "localizedName");
      label.textContent = tag ? `Name (${tag})` : "Translated name";
      const input = document.createElement("input");
      input.id = "localizedName";
      input.type = "text";
      const note = document.createElement("div");
      note.className = "muted";
      const valid = item && options.isValidId(item);
      const key = valid ? `${options.prefix}.${item.id}.name` : null;
      input.disabled = !catalog || !key;
      input.value = key && catalog && Object.prototype.hasOwnProperty.call(catalog, key) ? catalog[key] : "";
      input.placeholder = item && item.name ? `English fallback: ${item.name}` : "English fallback";
      note.textContent = !catalog ? "Open or create a locale to edit translations."
        : !key ? "Use a valid, unique ID before editing a translation."
        : `Key: ${key}. Blank uses the English name.`;
      input.oninput = () => {
        if (input.value.trim()) catalog[key] = input.value;
        else delete catalog[key];
        dirty = true;
        status();
      };
      container.append(label, input, note);
    }

    function idChanged(oldId, newId) {
      if (oldId !== newId && oldId !== "" && oldId != null) {
        warning = "ID changes do not move translations. Review old keys in every locale file.";
        status();
      }
    }

    function deletionWarning(item) {
      return `Translations for ${options.prefix}.${item.id}.name remain in locale files and may become orphaned.`;
    }

    return { renderItem, idChanged, deletionWarning };
  }

  window.KarmicLocaleEditor = { create };
})();
