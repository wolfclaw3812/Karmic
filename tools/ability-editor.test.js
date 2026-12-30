"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "ability-editor.html"), "utf8");
const script = html.match(/<script>\s*("use strict";[\s\S]*?)<\/script>/)[1];
const coreScript = script.slice(0, script.indexOf('$("btnOpen").onclick'));

function readGeneratedCatalog(file, globalName) {
  return JSON.parse(
    fs.readFileSync(path.join(__dirname, file), "utf8")
      .replace(new RegExp(`^window\\.${globalName}\\s*=\\s*`), "")
      .replace(/;\s*$/, "")
  );
}

class Element {
  constructor() {
    this.nodes = {};
    this.children = [];
    this.value = "";
    this.innerHTML = "";
  }
  querySelector(selector) {
    return this.nodes[selector] ||= new Element();
  }
  querySelectorAll(selector) {
    if (selector !== "[data-param]") return [];
    return [...this.innerHTML.matchAll(/data-param="([^"]+)"/g)].map(([, key]) => {
      const element = this.querySelector(`[data-param="${key}"]`);
      element.dataset = { param: key };
      return element;
    });
  }
  appendChild(child) { this.children.push(child); }
}

// Resolves selectors against rendered children first so nested effect lists can be reached.
class TreeElement extends Element {
  querySelector(selector) {
    return this.findExisting(selector) || (this.nodes[selector] ||= new TreeElement());
  }
  findExisting(selector) {
    for (const child of this.children) {
      const found = child.findExisting(selector);
      if (found) return found;
    }
    return this.nodes[selector] || null;
  }
  querySelectorAll(selector) {
    const own = super.querySelectorAll(selector);
    const nested = this.children.flatMap(child => child.querySelectorAll(selector));
    return [...own, ...nested];
  }
}

const DEFAULT_STATUSES = ["poison", "strength", "vulnerable", "weak"];

function harness(catalog = ["next_attack_damage"], options = {}) {
  const { stubRenderMain = true, statusCatalog = DEFAULT_STATUSES, ElementType = Element, extraGlobals = {} } = options;
  const byId = {};
  const context = vm.createContext({
    window: { KarmicLingeringEffects: catalog, KarmicStatusEffects: statusCatalog },
    document: { createElement: () => new ElementType(), getElementById: id => byId[id] ||= new ElementType() },
    ...extraGlobals
  });
  vm.runInContext(coreScript, context);
  vm.runInContext(stubRenderMain ? "changed = () => {}; renderMain = () => {};" : "changed = () => {};", context);
  context.byId = byId;
  return context;
}

function render(context, effects, label = "Effects") {
  const main = new Element();
  context.renderEffects(effects, label, main);
  const card = main.children[0];
  return { card, box: card.querySelector(".effects").children[0] };
}

function setParam(box, key, value) {
  const input = box.querySelector(`[data-param="${key}"]`);
  input.value = value;
  input.oninput();
}

function addPreset(card, preset) {
  card.querySelector(".preset").value = preset;
  card.querySelector(".add").onclick();
}

function active(id, effects, extra = {}) {
  return { id, name: id, type: "ACTIVE", cost: [], effects, ...extra };
}

function passive(id, effects, extra = {}) {
  return { id, name: id, type: "PASSIVE", cost: [], effects, ...extra };
}

function validateAbilities(context, abilities) {
  context.testDoc = { abilities };
  vm.runInContext("docRoot = testDoc;", context);
  return [...context.validate()];
}

function assertValid(context, abilities) {
  assert.deepEqual(validateAbilities(context, abilities), []);
}

function assertError(context, abilities, fragment) {
  const errors = validateAbilities(context, abilities);
  assert.ok(errors.some(error => error.includes(fragment)), JSON.stringify(errors));
}

function abilityDetails() {
  const context = harness(["next_attack_damage"], { stubRenderMain: false });
  const ability = active("strike", [{ id: "attack", amount: 3 }]);
  context.testAbility = ability;
  vm.runInContext("docRoot = { abilities: [testAbility] }; selectedIndex = 0;", context);
  context.localeEditor = { renderItem() {}, idChanged() {}, deletionWarning() { return ""; } };
  context.renderMain();
  const core = context.document.getElementById("editorMain").children[0];
  return { context, ability, core };
}

test("registered lingering effects are offered as direct-add presets", () => {
  const context = harness(["next_attack_damage", "another_effect"]);
  const effects = [];
  const { card } = render(context, effects, "Bonus Effects");
  assert.match(card.innerHTML, /lingering:next_attack_damage/);
  assert.match(card.innerHTML, /lingering:another_effect/);
  addPreset(card, "lingering:next_attack_damage");
  assert.deepEqual(JSON.parse(JSON.stringify(effects[0])), { id: "next_attack_damage", stacks: 1 });
});

test("apply_lingering lingeringId offers registered effects in a datalist and keeps unknown IDs", () => {
  const context = harness(["next_attack_damage", "another_effect"]);
  const { box } = render(context, [{ id: "apply_lingering", lingeringId: "old_custom_effect", stacks: 1 }], "Bonus Effects");
  assert.match(box.innerHTML, /<input data-param="lingeringId"[^>]+list="lingering-Bonus-Effects-0"/);
  assert.match(box.innerHTML, /<datalist id="lingering-Bonus-Effects-0">/);
  assert.match(box.innerHTML, /value="old_custom_effect"/);
  assert.match(box.innerHTML, /<option value="another_effect">/);
});

test("editing apply_lingering lingeringId updates the effect", () => {
  const context = harness(["next_attack_damage", "another_effect"]);
  const effects = [{ id: "apply_lingering", lingeringId: "old_custom_effect", stacks: 1 }];
  setParam(render(context, effects).box, "lingeringId", "another_effect");
  assert.equal(effects[0].lingeringId, "another_effect");
});

test("a missing lingering catalog leaves existing lingering IDs editable as text", () => {
  const context = harness(undefined);
  const effects = [{ id: "apply_lingering", lingeringId: "custom", stacks: 1 }];
  const { box } = render(context, effects);
  assert.match(box.innerHTML, /<input data-param="lingeringId"/);
  setParam(box, "lingeringId", "other");
  assert.equal(effects[0].lingeringId, "other");
});

function lingeringReloadHarness() {
  const head = new Element();
  const alerts = [];
  let renders = 0;
  const context = harness(["next_attack_damage"], { extraGlobals: { alert: message => alerts.push(message) } });
  context.document.head = head;
  context.renderMain = () => { renders++; };
  return { context, head, alerts, renders: () => renders };
}

test("reloadLingeringEffects loads a cache-busted script and refreshes the catalog", async () => {
  const { context, head, renders } = lingeringReloadHarness();
  const loaded = context.reloadLingeringEffects();
  const scriptTag = head.children[0];
  assert.match(scriptTag.src, /^lingering-effects\.js\?t=\d+$/);
  context.window.KarmicLingeringEffects = ["ferocity", "next_attack_damage", "sharpness"];
  scriptTag.onload();
  assert.equal(await loaded, true);
  assert.equal(context.byId.lingeringStatus.textContent, "Lingering effects: 3 loaded");
  assert.equal(renders(), 1);
});

test("reloadLingeringEffects failure alerts and keeps the previous catalog status", async () => {
  const { context, head, alerts } = lingeringReloadHarness();
  const loaded = context.reloadLingeringEffects();
  head.children[0].onload();
  await loaded;
  const failed = context.reloadLingeringEffects();
  head.children[1].onerror();
  assert.equal(await failed, false);
  assert.equal(alerts.length, 1);
  assert.equal(context.byId.lingeringStatus.textContent, "Lingering effects: 1 loaded");
});

test("apply_status statusId renders a select of catalog statuses with the current one selected", () => {
  const { box } = render(harness(), [{ id: "apply_status", statusId: "weak", stacks: 2 }]);
  assert.match(box.innerHTML, /<select data-param="statusId"/);
  for (const status of ["poison", "strength", "vulnerable"]) {
    assert.match(box.innerHTML, new RegExp(`<option value="${status}">`));
  }
  assert.match(box.innerHTML, /<option value="weak" selected>/);
});

test("choosing an apply_status statusId updates the effect", () => {
  const effects = [{ id: "apply_status", statusId: "weak", stacks: 2 }];
  setParam(render(harness(), effects).box, "statusId", "strength");
  assert.equal(effects[0].statusId, "strength");
});

test("transfer_random_debuff preset adds one stack", () => {
  const effects = [{ id: "attack", amount: 1 }];
  addPreset(render(harness(), effects).card, "transfer_random_debuff");
  assert.deepEqual(JSON.parse(JSON.stringify(effects[1])), { id: "transfer_random_debuff", stacks: 1 });
});

test("setting descriptionOverride in Ability Details stores it and validates", () => {
  const { context, ability, core } = abilityDetails();
  assert.match(core.innerHTML, /id="abilityDescriptionOverride"/);
  core.querySelector("#abilityDescriptionOverride").oninput({ target: { value: "Deal 3 damage with a custom summary." } });
  assert.equal(ability.descriptionOverride, "Deal 3 damage with a custom summary.");
  assert.deepEqual([...context.validate()], []);
});

test("a whitespace-only descriptionOverride fails validation", () => {
  const { context, ability, core } = abilityDetails();
  core.querySelector("#abilityDescriptionOverride").oninput({ target: { value: "   " } });
  assert.equal(ability.descriptionOverride, "   ");
  assert.ok(context.validate().some(error => error.includes("descriptionOverride must be a non-empty string")));
});

test("clearing descriptionOverride removes the key", () => {
  const { context, ability, core } = abilityDetails();
  const textarea = core.querySelector("#abilityDescriptionOverride");
  textarea.oninput({ target: { value: "Custom" } });
  textarea.oninput({ target: { value: "" } });
  assert.equal("descriptionOverride" in ability, false);
  assert.deepEqual([...context.validate()], []);
});

test("setting realm in Ability Details stores an integer", () => {
  const { context, ability, core } = abilityDetails();
  core.querySelector("#abilityRealm").oninput({ target: { value: "3" } });
  assert.equal(ability.realm, 3);
  assert.deepEqual([...context.validate()], []);
});

test("a non-integer realm fails validation", () => {
  const { context, core } = abilityDetails();
  core.querySelector("#abilityRealm").oninput({ target: { value: "2.5" } });
  assert.ok(context.validate().some(error => error.includes("realm must be an integer")));
});

test("clearing realm removes the key", () => {
  const { context, ability, core } = abilityDetails();
  const input = core.querySelector("#abilityRealm");
  input.oninput({ target: { value: "3" } });
  input.oninput({ target: { value: "" } });
  assert.equal("realm" in ability, false);
  assert.deepEqual([...context.validate()], []);
});

test("per-effect bonusConditions on active abilities validate cleanly", () => {
  assertValid(harness(), [active("combo", [{
    id: "attack",
    amount: 4,
    bonusConditions: {
      combinator: "AND",
      conditions: [
        { type: "ID_CONTAINS", value: "fire" },
        { type: "ID_NOT_CONTAINS", value: "basic" },
        { type: "ID_NOT_EQUALS", value: "fire_bad" }
      ]
    }
  }])]);
});

test("inline hybrid_lingering with bonusConditions on child effects validates cleanly", () => {
  assertValid(harness(), [passive("passive_hybrid", [{
    id: "hybrid_lingering",
    trigger: "ON_ANY_PARTICIPANT_DEFEATED",
    stacks: 2,
    scaling: "PER_STACK",
    stackLoss: { kind: "ON_EVENT", event: "ON_TURN_END", amount: 1 },
    effects: [{
      id: "attack",
      amount: 3,
      targeting: "EVENT_SOURCE",
      bonusConditions: { combinator: "OR", conditions: [{ type: "ID_EQUALS", value: "starter" }] }
    }]
  }])]);
});

test("legacy top-level bonusEffects are rejected", () => {
  assertError(harness(), [active("legacy", [{ id: "attack", amount: 3 }], {
    bonusEffects: { previousAbilityId: "a", effects: [{ id: "attack", amount: 1 }] }
  })], "top-level bonusEffects is no longer supported");
});

test("passive abilities cannot use top-level bonus conditions", () => {
  assertError(harness(), [passive("passive_bad", [{
    id: "attack", amount: 1, bonusConditions: { combinator: "OR", conditions: [{ type: "ID_EQUALS", value: "a" }] }
  }])], "passive abilities cannot have top-level bonus conditions");
});

test("use_conditions accept once_per_turn and once_per_combat", () => {
  assertValid(harness(), [active("a1", [{ id: "attack", amount: 3 }], { use_conditions: ["once_per_turn", "once_per_combat"] })]);
});

test("unknown use_conditions values are rejected", () => {
  assertError(harness(), [active("a_bad", [{ id: "attack", amount: 3 }], { use_conditions: ["unknown_limit"] })], "invalid use_conditions");
});

test("passive abilities cannot have use_conditions", () => {
  assertError(harness(), [passive("p_bad", [{ id: "attack", amount: 3 }], { use_conditions: ["once_per_turn"] })],
    "passive abilities cannot have use_conditions");
});

function renderHybrid() {
  const context = harness(["next_attack_damage"], { statusCatalog: ["poison"], ElementType: TreeElement });
  const effects = [{
    id: "hybrid_lingering",
    trigger: "ON_TURN_START",
    stacks: 1,
    scaling: "FIXED",
    stackLoss: { kind: "NONE" },
    effects: [{ id: "attack", amount: 3, targeting: "RANDOM_ENEMY" }]
  }];
  const main = new TreeElement();
  context.renderEffects(effects, "Effects", main);
  const outerCard = main.children[0];
  const outerBox = outerCard.nodes[".effects"].children[0];
  const hybridWrap = outerBox.nodes[".extra-editors"].children[0];
  const childCard = hybridWrap.nodes[".hybrid-children"].children[0];
  const adder = card => preset => { card.nodes[".preset"].value = preset; card.nodes[".add"].onclick(); };
  return { effects, childCard, addToOuter: adder(outerCard), addToChild: adder(childCard) };
}

test("the hybrid child Add button appends to the hybrid's own effects", () => {
  const { effects, addToChild } = renderHybrid();
  addToChild("defend");
  assert.equal(effects.length, 1);
  assert.deepEqual(effects[0].effects.map(effect => effect.id), ["attack", "defend"]);
});

test("the outer Add button appends to the ability effects, not the hybrid's", () => {
  const { effects, addToOuter } = renderHybrid();
  addToOuter("attack");
  assert.equal(effects.length, 2);
  assert.equal(effects[1].id, "attack");
  assert.equal(effects[0].effects.length, 1);
});

test("editing a hybrid child param updates the child effect", () => {
  const { effects, childCard } = renderHybrid();
  const amountInput = childCard.nodes[".effects"].children[0].nodes['[data-param="amount"]'];
  amountInput.value = "7";
  amountInput.oninput();
  assert.equal(effects[0].effects[0].amount, 7);
});

test("scaled_effect validates block-scaled attacks and status-scaled apply_status", () => {
  assertValid(harness(), [active("monolith", [
    { id: "scaled_effect", effect: "attack", source: "SELF", metric: "BLOCK", percent: 125 },
    { id: "scaled_effect", effect: "apply_status", statusId: "weak", source: "TARGET", metric: "STATUS_STACKS", metricStatusId: "poison", percent: 50 }
  ])]);
});

for (const field of ["effect", "source", "metric"]) {
  test(`scaled_effect rejects an unknown ${field}`, () => {
    const effect = { id: "scaled_effect", effect: "attack", source: "SELF", metric: "BLOCK", percent: 100, [field]: "UNKNOWN" };
    assertError(harness(), [active("bad_scaled", [effect])], `.${field}: choose`);
  });
}

test("scaled_effect apply_status requires a statusId", () => {
  assertError(harness(), [active("bad_scaled", [{ id: "scaled_effect", effect: "apply_status", source: "SELF", metric: "BLOCK", percent: 100 }])],
    ".statusId: non-empty string is required for apply_status");
});

test("scaled_effect accepts ONE for metric and repeatMetric", () => {
  assertValid(harness(), [active("multi", [
    { id: "scaled_effect", effect: "attack", source: "SELF", metric: "ONE", multiplier: 4, repeatMetric: "ONE", repeatMultiplier: 2 }
  ])]);
});

test("scaled_effect renders ONE as a selectable metric", () => {
  const { box } = render(harness(), [{ id: "scaled_effect", effect: "attack", source: "SELF", metric: "ONE", multiplier: 4 }]);
  assert.match(box.innerHTML, /<option value="ONE" selected>ONE<\/option>/);
});

test("scaled_effect renders dropdowns for effect, source, and metric", () => {
  const { box } = render(harness(), [{ id: "scaled_effect", effect: "attack", source: "SELF", metric: "BLOCK", percent: 100 }]);
  assert.match(box.innerHTML, /<select data-param="effect"/);
  assert.match(box.innerHTML, /<select data-param="source"/);
  assert.match(box.innerHTML, /<select data-param="metric"/);
  assert.match(box.innerHTML, /<option value="apply_status">/);
  assert.match(box.innerHTML, /<option value="ALL_ENEMIES">/);
  assert.match(box.innerHTML, /<option value="NEGATIVE_STATUS_TYPES">/);
});

test("choosing scaled_effect effect, source, and metric updates the effect", () => {
  const effects = [{ id: "scaled_effect", effect: "attack", source: "SELF", metric: "BLOCK", percent: 100 }];
  const { box } = render(harness(), effects);
  setParam(box, "effect", "apply_status");
  setParam(box, "source", "TARGET");
  setParam(box, "metric", "STATUS_STACKS");
  assert.equal(effects[0].effect, "apply_status");
  assert.equal(effects[0].source, "TARGET");
  assert.equal(effects[0].metric, "STATUS_STACKS");
});

test("scaled_effect shows statusId and metricStatusId fields for apply_status with STATUS_STACKS", () => {
  const { box } = render(harness(), [{ id: "scaled_effect", effect: "apply_status", source: "TARGET", metric: "STATUS_STACKS", percent: 100 }]);
  assert.match(box.innerHTML, /data-param="statusId"/);
  assert.match(box.innerHTML, /data-param="metricStatusId"/);
});

test("scaled_effect cannot consume a MAX_HP metric", () => {
  assertError(harness(), [active("bad", [{ id: "scaled_effect", effect: "attack", source: "SELF", metric: "MAX_HP", consumeMetric: true }])],
    "consumeMetric: metric MAX_HP cannot be consumed");
});

test("scaled_effect rejects unknown repeatMetric values", () => {
  assertError(harness(), [active("bad", [{ id: "scaled_effect", effect: "attack", source: "SELF", metric: "BLOCK", repeatMetric: "NOPE" }])],
    "repeatMetric");
});

test("runGrowth rejects unknown categories and triggers", () => {
  const errors = validateAbilities(harness(), [active("bad_spirit", [{ id: "attack", amount: 1 }], {
    runGrowth: { mode: "GLOBAL", category: "unknown", trigger: "BAD_TRIGGER" }
  })]);
  assert.ok(errors.some(e => e.includes("runGrowth.category")), JSON.stringify(errors));
  assert.ok(errors.some(e => e.includes("runGrowth.trigger")), JSON.stringify(errors));
});

test("SELF_HAS_LINGERING bonus conditions require a lingeringId and minStacks >= 1", () => {
  const errors = validateAbilities(harness(), [active("bad", [{
    id: "attack",
    amount: 5,
    bonusConditions: { combinator: "OR", conditions: [{ type: "SELF_HAS_LINGERING", lingeringId: "", minStacks: 0 }] }
  }])]);
  assert.ok(errors.some(e => e.includes("lingeringId: non-empty string is required")), JSON.stringify(errors));
  assert.ok(errors.some(e => e.includes("minStacks: integer >= 1 is required")), JSON.stringify(errors));
});

test("project abilities.json validates cleanly with the generated lingering and status catalogs", () => {
  const context = harness(readGeneratedCatalog("lingering-effects.js", "KarmicLingeringEffects"), {
    statusCatalog: readGeneratedCatalog("status-effects.js", "KarmicStatusEffects")
  });
  context.loadAbilityText(fs.readFileSync(path.join(__dirname, "..", "data", "abilities.json"), "utf8"), "abilities.json", {});
  assert.deepEqual([...context.validate()], []);
});

function sidebar(selectedIndex) {
  const context = harness(["sharpness"]);
  context.initialDoc = {
    abilities: [
      active("charlie", [{ id: "attack", amount: 3 }]),
      active("alpha", [{ id: "defend", amount: 4 }]),
      active("bravo", [{ id: "attack", amount: 5 }])
    ]
  };
  vm.runInContext(`docRoot = initialDoc; selectedIndex = ${selectedIndex};`, context);
  context.renderSidebar();
  return {
    context,
    list: context.document.getElementById("abilityList"),
    ids: () => [...vm.runInContext("docRoot.abilities.map(a => a.id)", context)],
    selectedId: () => vm.runInContext("docRoot.abilities[selectedIndex].id", context)
  };
}

test("sidebar disables move-up on the first ability and move-down on the last", () => {
  const { list } = sidebar(1);
  assert.equal(list.children.length, 3);
  assert.match(list.children[0].innerHTML, /class="small move-up"[^>]*disabled/);
  assert.match(list.children[2].innerHTML, /class="small move-down"[^>]*disabled/);
});

test("sidebar move-up arrow reorders abilities and selection follows the moved ability", () => {
  const { list, ids, selectedId } = sidebar(1);
  list.children[1].querySelector(".move-up").onclick();
  assert.deepEqual(ids(), ["alpha", "charlie", "bravo"]);
  assert.equal(selectedId(), "alpha");
});

test("sidebar drag-and-drop reorders abilities and keeps the selected ability selected", () => {
  const { list, ids, selectedId } = sidebar(0);
  list.children[2].ondragstart({});
  list.children[0].ondrop({});
  assert.deepEqual(ids(), ["bravo", "charlie", "alpha"]);
  assert.equal(selectedId(), "charlie");
});

test("Sort A-Z orders abilities by ID and keeps the selected ability selected", () => {
  const { context, ids, selectedId } = sidebar(1);
  context.sortAbilitiesById();
  assert.deepEqual(ids(), ["alpha", "bravo", "charlie"]);
  assert.equal(selectedId(), "alpha");
});

test("lose_qi renders an element dropdown defaulting to Random", () => {
  const { box } = render(harness(["sharpness"]), [{ id: "lose_qi", amount: 2 }]);
  assert.match(box.innerHTML, /<select data-param="element"/);
  assert.match(box.innerHTML, /<option value="" selected>Random<\/option>/);
});

test("choosing a lose_qi element sets it and choosing Random removes it", () => {
  const effects = [{ id: "lose_qi", amount: 2 }];
  const { box } = render(harness(["sharpness"]), effects);
  setParam(box, "element", "water");
  assert.equal(effects[0].element, "water");
  setParam(box, "element", "");
  assert.equal("element" in effects[0], false);
});

test("lose_qi validates with and without a specific element", () => {
  assertValid(harness(["sharpness"]), [active("drain_qi", [{ id: "lose_qi", amount: 2 }, { id: "lose_qi", element: "fire", amount: 1 }])]);
});
