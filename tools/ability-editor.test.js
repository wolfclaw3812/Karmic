"use strict";

const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "ability-editor.html"), "utf8");
const script = html.match(/<script>\s*("use strict";[\s\S]*?)<\/script>/)[1];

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

function harness(catalog, stubRenderMain = true, statusCatalog = ["poison", "strength", "vulnerable", "weak"]) {
  const byId = {};
  const context = vm.createContext({
    window: { KarmicLingeringEffects: catalog, KarmicStatusEffects: statusCatalog },
    document: { createElement: () => new Element(), getElementById: id => byId[id] ||= new Element() }
  });
  vm.runInContext(script.slice(0, script.indexOf('$("btnOpen").onclick')), context);
  vm.runInContext(stubRenderMain ? "changed = () => {}; renderMain = () => {};" : "changed = () => {};", context);
  return context;
}

test("registered lingering effects can be added directly or selected for apply_lingering", () => {
  const context = harness(["next_attack_damage", "another_effect"]);
  const effects = [{ id: "apply_lingering", lingeringId: "old_custom_effect", stacks: 1 }];
  const main = new Element();
  context.renderEffects(effects, "Bonus Effects", main);
  const card = main.children[0];
  assert.match(card.innerHTML, /lingering:next_attack_damage/);
  assert.match(card.innerHTML, /lingering:another_effect/);
  const box = card.querySelector(".effects").children[0];
  assert.match(box.innerHTML, /<input data-param="lingeringId"[^>]+list="lingering-Bonus-Effects-0"/);
  assert.match(box.innerHTML, /<datalist id="lingering-Bonus-Effects-0">/);
  assert.match(box.innerHTML, /value="old_custom_effect"/);
  assert.match(box.innerHTML, /<option value="another_effect">/);
  const selector = box.querySelector('[data-param="lingeringId"]');
  selector.value = "another_effect";
  selector.oninput();
  assert.equal(effects[0].lingeringId, "another_effect");

  card.querySelector(".preset").value = "lingering:next_attack_damage";
  card.querySelector(".add").onclick();
  assert.deepEqual(JSON.parse(JSON.stringify(effects[1])), { id: "next_attack_damage", stacks: 1 });
});

test("a missing catalog leaves existing lingering IDs editable as text", () => {
  const context = harness(undefined);
  const main = new Element();
  const effects = [{ id: "apply_lingering", lingeringId: "custom", stacks: 1 }];
  context.renderEffects(effects, "Effects", main);
  const box = main.children[0].querySelector(".effects").children[0];
  assert.match(box.innerHTML, /<input data-param="lingeringId"/);
  const input = box.querySelector('[data-param="lingeringId"]');
  input.value = "other";
  input.oninput();
  assert.equal(effects[0].lingeringId, "other");
});

test("descriptionOverride can be set, cleared, and validated in Ability Details", () => {
  const context = harness(["next_attack_damage"], false);
  const ability = { id: "strike", name: "Strike", type: "ACTIVE", cost: [], effects: [{ id: "attack", amount: 3 }] };
  context.testAbility = ability;
  vm.runInContext("docRoot = { abilities: [testAbility] }; selectedIndex = 0;", context);
  context.localeEditor = { renderItem() {}, idChanged() {}, deletionWarning() { return ""; } };
  context.renderMain();
  const main = context.document.getElementById("editorMain");
  const core = main.children[0];
  assert.match(core.innerHTML, /id="abilityDescriptionOverride"/);
  const textarea = core.querySelector("#abilityDescriptionOverride");

  textarea.oninput({ target: { value: "Deal 3 damage with a custom summary." } });
  assert.equal(ability.descriptionOverride, "Deal 3 damage with a custom summary.");
  assert.equal(context.validate().length, 0);

  textarea.oninput({ target: { value: "   " } });
  assert.equal(ability.descriptionOverride, "   ");
  assert.ok(context.validate().some(error => error.includes("descriptionOverride must be a non-empty string")));

  textarea.oninput({ target: { value: "" } });
  assert.equal("descriptionOverride" in ability, false);
  assert.equal(context.validate().length, 0);
});

test("status catalog populates apply_status dropdown and transfer_random_debuff preset works", () => {
  const context = harness(["next_attack_damage"], true, ["poison", "strength", "vulnerable", "weak"]);
  const effects = [{ id: "apply_status", statusId: "weak", stacks: 2 }];
  const main = new Element();
  context.renderEffects(effects, "Effects", main);
  const card = main.children[0];
  const box = card.querySelector(".effects").children[0];
  assert.match(box.innerHTML, /<select data-param="statusId"/);
  assert.match(box.innerHTML, /<option value="poison">/);
  assert.match(box.innerHTML, /<option value="strength">/);
  assert.match(box.innerHTML, /<option value="vulnerable">/);
  assert.match(box.innerHTML, /<option value="weak" selected>/);

  const select = box.querySelector('[data-param="statusId"]');
  select.value = "strength";
  select.oninput();
  assert.equal(effects[0].statusId, "strength");

  card.querySelector(".preset").value = "transfer_random_debuff";
  card.querySelector(".add").onclick();
  assert.deepEqual(JSON.parse(JSON.stringify(effects[1])), { id: "transfer_random_debuff", stacks: 1 });
});

test("validates per-effect bonusConditions, rejects legacy bonusEffects, and validates inline hybrid_lingering", () => {
  const context = harness(["next_attack_damage"]);
  context.testDoc = {
    abilities: [
      {
        id: "combo",
        name: "Combo",
        type: "ACTIVE",
        cost: [],
        effects: [
          {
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
          }
        ]
      },
      {
        id: "passive_hybrid",
        name: "Passive Hybrid",
        type: "PASSIVE",
        cost: [],
        effects: [
          {
            id: "hybrid_lingering",
            trigger: "ON_ANY_PARTICIPANT_DEFEATED",
            stacks: 2,
            scaling: "PER_STACK",
            stackLoss: { kind: "ON_EVENT", event: "ON_TURN_END", amount: 1 },
            effects: [
              {
                id: "attack",
                amount: 3,
                targeting: "EVENT_SOURCE",
                bonusConditions: { combinator: "OR", conditions: [{ type: "ID_EQUALS", value: "starter" }] }
              }
            ]
          }
        ]
      }
    ]
  };
  vm.runInContext("docRoot = testDoc;", context);
  assert.equal(context.validate().length, 0);

  context.badDoc = {
    abilities: [
      {
        id: "legacy",
        name: "Legacy",
        type: "ACTIVE",
        cost: [],
        effects: [{ id: "attack", amount: 3 }],
        bonusEffects: { previousAbilityId: "a", effects: [{ id: "attack", amount: 1 }] }
      },
      {
        id: "passive_bad",
        name: "Passive Bad",
        type: "PASSIVE",
        cost: [],
        effects: [{ id: "attack", amount: 1, bonusConditions: { combinator: "OR", conditions: [{ type: "ID_EQUALS", value: "a" }] } }]
      }
    ]
  };
  vm.runInContext("docRoot = badDoc;", context);
  const errors = context.validate();
  assert.ok(errors.some(e => e.includes("top-level bonusEffects is no longer supported")));
  assert.ok(errors.some(e => e.includes("passive abilities cannot have top-level bonus conditions")));
});

test("reloadLingeringEffects reloads lingering-effects.js without discarding edits and handles errors", async () => {
  const byId = {};
  const head = new Element();
  const alerts = [];
  let renderCount = 0;
  const context = vm.createContext({
    window: { KarmicLingeringEffects: ["next_attack_damage"], KarmicStatusEffects: ["poison"] },
    alert: msg => alerts.push(msg),
    document: {
      head,
      createElement: () => new Element(),
      getElementById: id => byId[id] ||= new Element()
    }
  });
  vm.runInContext(script.slice(0, script.indexOf('$("btnOpen").onclick')), context);
  context.renderMain = () => { renderCount++; };

  const okPromise = context.reloadLingeringEffects();
  const scriptTag = head.children[0];
  assert.match(scriptTag.src, /^lingering-effects\.js\?t=\d+$/);
  context.window.KarmicLingeringEffects = ["ferocity", "next_attack_damage", "sharpness"];
  scriptTag.onload();
  assert.equal(await okPromise, true);
  assert.equal(byId.lingeringStatus.textContent, "Lingering effects: 3 loaded");
  assert.equal(renderCount, 1);

  const errPromise = context.reloadLingeringEffects();
  head.children[1].onerror();
  assert.equal(await errPromise, false);
  assert.equal(alerts.length, 1);
  assert.equal(byId.lingeringStatus.textContent, "Lingering effects: 3 loaded");
});

test("ability realm field can be set, cleared, and validated as an integer", () => {
  const context = harness(["next_attack_damage"], false);
  const ability = { id: "strike", name: "Strike", type: "ACTIVE", cost: [], effects: [{ id: "attack", amount: 3 }] };
  context.testAbility = ability;
  vm.runInContext("docRoot = { abilities: [testAbility] }; selectedIndex = 0;", context);
  context.localeEditor = { renderItem() {}, idChanged() {}, deletionWarning() { return ""; } };
  context.renderMain();
  const core = context.document.getElementById("editorMain").children[0];
  const realmInput = core.querySelector("#abilityRealm");

  realmInput.oninput({ target: { value: "3" } });
  assert.equal(ability.realm, 3);
  assert.equal(context.validate().length, 0);

  realmInput.oninput({ target: { value: "2.5" } });
  assert.ok(context.validate().some(error => error.includes("realm must be an integer")));

  realmInput.oninput({ target: { value: "" } });
  assert.equal("realm" in ability, false);
  assert.equal(context.validate().length, 0);
});

test("ability use_conditions validates allowed values and rejects passive abilities", () => {
  const context = harness(["next_attack_damage"]);
  context.validDoc = {
    abilities: [
      { id: "a1", name: "A1", type: "ACTIVE", cost: [], use_conditions: ["once_per_turn", "once_per_combat"], effects: [{ id: "attack", amount: 3 }] }
    ]
  };
  vm.runInContext("docRoot = validDoc;", context);
  assert.equal(context.validate().length, 0);

  context.invalidDoc = {
    abilities: [
      { id: "a_bad", name: "Bad", type: "ACTIVE", cost: [], use_conditions: ["unknown_limit"], effects: [{ id: "attack", amount: 3 }] },
      { id: "p_bad", name: "PBad", type: "PASSIVE", cost: [], use_conditions: ["once_per_turn"], effects: [{ id: "attack", amount: 3 }] }
    ]
  };
  vm.runInContext("docRoot = invalidDoc;", context);
  const errors = context.validate();
  assert.ok(errors.some(error => error.includes("invalid use_conditions")));
  assert.ok(errors.some(error => error.includes("passive abilities cannot have use_conditions")));
});

test("hybrid child effects add button and param inputs stay scoped to the hybrid child list", () => {
  class TreeElement extends Element {
    querySelector(selector) {
      for (const child of this.children) {
        const found = child.findExisting(selector);
        if (found) return found;
      }
      return this.nodes[selector] ||= new TreeElement();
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
  const byId = {};
  const context = vm.createContext({
    window: { KarmicLingeringEffects: ["next_attack_damage"], KarmicStatusEffects: ["poison"] },
    document: { createElement: () => new TreeElement(), getElementById: id => byId[id] ||= new TreeElement() }
  });
  vm.runInContext(script.slice(0, script.indexOf('$("btnOpen").onclick')), context);
  vm.runInContext("changed = () => {}; renderMain = () => {};", context);

  const effects = [
    {
      id: "hybrid_lingering",
      trigger: "ON_TURN_START",
      stacks: 1,
      scaling: "FIXED",
      stackLoss: { kind: "NONE" },
      effects: [{ id: "attack", amount: 3, targeting: "RANDOM_ENEMY" }]
    }
  ];
  const main = new TreeElement();
  context.renderEffects(effects, "Effects", main);

  const outerCard = main.children[0];
  const outerBox = outerCard.nodes[".effects"].children[0];
  const hybridWrap = outerBox.nodes[".extra-editors"].children[0];
  const childCard = hybridWrap.nodes[".hybrid-children"].children[0];

  // Adding via the hybrid child card pushes to hybrid.effects, not the outer ability effects.
  childCard.nodes[".preset"].value = "defend";
  childCard.nodes[".add"].onclick();
  assert.equal(effects.length, 1);
  assert.equal(effects[0].effects.length, 2);
  assert.equal(effects[0].effects[1].id, "defend");

  // Adding via the outer card still pushes to the outer ability effects.
  outerCard.nodes[".preset"].value = "attack";
  outerCard.nodes[".add"].onclick();
  assert.equal(effects.length, 2);
  assert.equal(effects[1].id, "attack");

  // Editing a child effect's param input updates the child effect without throwing.
  const childBox = childCard.nodes[".effects"].children[0];
  const amountInput = childBox.nodes['[data-param="amount"]'];
  amountInput.value = "7";
  amountInput.oninput();
  assert.equal(effects[0].effects[0].amount, 7);
});

test("scaled_effect preset and validation enforce effect, source, metric, and dependent params", () => {
  const context = harness(["next_attack_damage"]);
  context.validDoc = {
    abilities: [
      {
        id: "monolith",
        name: "Monolith",
        type: "ACTIVE",
        cost: [],
        effects: [
          { id: "scaled_effect", effect: "attack", source: "SELF", metric: "BLOCK", percent: 125 },
          { id: "scaled_effect", effect: "apply_status", statusId: "weak", source: "TARGET", metric: "STATUS_STACKS", metricStatusId: "poison", percent: 50 }
        ]
      }
    ]
  };
  vm.runInContext("docRoot = validDoc;", context);
  assert.equal(context.validate().length, 0);

  context.invalidDoc = {
    abilities: [
      {
        id: "bad_scaled",
        name: "Bad Scaled",
        type: "ACTIVE",
        cost: [],
        effects: [
          { id: "scaled_effect", effect: "unknown", source: "NOPE", metric: "BAD_METRIC" },
          { id: "scaled_effect", effect: "apply_status", source: "SELF", metric: "BLOCK", percent: 100 }
        ]
      }
    ]
  };
  vm.runInContext("docRoot = invalidDoc;", context);
  const errors = context.validate();
  assert.ok(errors.some(e => e.includes(".effect: choose")));
  assert.ok(errors.some(e => e.includes(".source: choose")));
  assert.ok(errors.some(e => e.includes(".metric: choose")));
  assert.ok(errors.some(e => e.includes(".statusId: non-empty string is required for apply_status")));
});

test("scaled_effect renders dropdowns for effect, source, and metric and surfaces dependent fields", () => {
  const context = harness(["next_attack_damage"]);
  const effects = [{ id: "scaled_effect", effect: "attack", source: "SELF", metric: "BLOCK", percent: 100 }];
  const main = new Element();
  context.renderEffects(effects, "Effects", main);

  const box = main.children[0].querySelector(".effects").children[0];
  assert.match(box.innerHTML, /<select data-param="effect"/);
  assert.match(box.innerHTML, /<select data-param="source"/);
  assert.match(box.innerHTML, /<select data-param="metric"/);
  assert.match(box.innerHTML, /<option value="apply_status">/);
  assert.match(box.innerHTML, /<option value="ALL_ENEMIES">/);
  assert.match(box.innerHTML, /<option value="NEGATIVE_STATUS_TYPES">/);

  const effectSelect = box.querySelector('[data-param="effect"]');
  effectSelect.value = "apply_status";
  effectSelect.oninput();
  assert.equal(effects[0].effect, "apply_status");

  const sourceSelect = box.querySelector('[data-param="source"]');
  sourceSelect.value = "TARGET";
  sourceSelect.oninput();
  assert.equal(effects[0].source, "TARGET");

  const metricSelect = box.querySelector('[data-param="metric"]');
  metricSelect.value = "STATUS_STACKS";
  metricSelect.oninput();
  assert.equal(effects[0].metric, "STATUS_STACKS");

  const rerenderedMain = new Element();
  context.renderEffects(effects, "Effects", rerenderedMain);
  const rerenderedBox = rerenderedMain.children[0].querySelector(".effects").children[0];
  assert.match(rerenderedBox.innerHTML, /data-param="statusId"/);
  assert.match(rerenderedBox.innerHTML, /data-param="metricStatusId"/);
});

test("extended scaled_effect, bonusConditions, runGrowth, and temp_abilities.json all validate cleanly", () => {
  const catalog = JSON.parse(
    fs.readFileSync(path.join(__dirname, "lingering-effects.js"), "utf8")
      .replace(/^window\.KarmicLingeringEffects\s*=\s*/, "")
      .replace(/;\s*$/, "")
  );
  const context = harness(catalog);

  const tempJson = fs.readFileSync(path.join(__dirname, "..", "temp_abilities.json"), "utf8");
  context.loadAbilityText(tempJson, "temp_abilities.json", {});
  assert.deepEqual([...context.validate()], []);

  context.badSpiritDoc = {
    abilities: [
      {
        id: "bad_spirit",
        name: "Bad Spirit",
        type: "ACTIVE",
        cost: [],
        runGrowth: { mode: "GLOBAL", category: "unknown", trigger: "BAD_TRIGGER" },
        effects: [
          { id: "scaled_effect", effect: "attack", source: "SELF", metric: "MAX_HP", consumeMetric: true, repeatMetric: "NOPE" },
          {
            id: "attack",
            amount: 5,
            bonusConditions: {
              combinator: "OR",
              conditions: [{ type: "SELF_HAS_LINGERING", lingeringId: "", minStacks: 0 }]
            }
          }
        ]
      }
    ]
  };
  vm.runInContext("docRoot = badSpiritDoc;", context);
  const errors = [...context.validate()];
  assert.ok(errors.some(e => e.includes("runGrowth.category")));
  assert.ok(errors.some(e => e.includes("runGrowth.trigger")));
  assert.ok(errors.some(e => e.includes("consumeMetric: metric MAX_HP cannot be consumed")));
  assert.ok(errors.some(e => e.includes("repeatMetric")));
  assert.ok(errors.some(e => e.includes("lingeringId: non-empty string is required")));
  assert.ok(errors.some(e => e.includes("minStacks: integer >= 1 is required")));
});

test("abilities can be reordered via sidebar up/down arrows, drag-and-drop, and Sort A-Z while preserving selection", () => {
  const context = harness(["sharpness"]);
  context.initialDoc = {
    abilities: [
      { id: "charlie", name: "Charlie", type: "ACTIVE", cost: [], effects: [{ id: "attack", amount: 3 }] },
      { id: "alpha", name: "Alpha", type: "ACTIVE", cost: [], effects: [{ id: "defend", amount: 4 }] },
      { id: "bravo", name: "Bravo", type: "ACTIVE", cost: [], effects: [{ id: "attack", amount: 5 }] }
    ]
  };
  vm.runInContext("docRoot = initialDoc; selectedIndex = 1;", context);
  context.renderSidebar();

  const list = context.document.getElementById("abilityList");
  assert.equal(list.children.length, 3);
  assert.match(list.children[0].innerHTML, /class="small move-up"[^>]*disabled/);
  assert.match(list.children[2].innerHTML, /class="small move-down"[^>]*disabled/);

  // Move selected "alpha" (index 1) up to index 0 -> selection follows "alpha" to 0.
  list.children[1].querySelector(".move-up").onclick();
  assert.deepEqual(
    vm.runInContext("docRoot.abilities.map(a => a.id)", context),
    ["alpha", "charlie", "bravo"]
  );
  assert.equal(vm.runInContext("selectedIndex", context), 0);

  // Drag "bravo" (index 2) onto index 0 (above selected "alpha" at 0) -> selection shifts to index 1 ("alpha").
  context.renderSidebar();
  list.children[2].ondragstart({});
  list.children[0].ondrop({});
  assert.deepEqual(
    vm.runInContext("docRoot.abilities.map(a => a.id)", context),
    ["bravo", "alpha", "charlie"]
  );
  assert.equal(vm.runInContext("selectedIndex", context), 1);
  assert.equal(vm.runInContext("docRoot.abilities[selectedIndex].id", context), "alpha");

  // Sort A-Z orders abilities alphabetically by ID and keeps "alpha" selected at index 0.
  context.sortAbilitiesById();
  assert.deepEqual(
    vm.runInContext("docRoot.abilities.map(a => a.id)", context),
    ["alpha", "bravo", "charlie"]
  );
  assert.equal(vm.runInContext("selectedIndex", context), 0);
});

test("scaled_effect accepts ONE for metric and repeatMetric in editor and validation", () => {
  const context = harness(["sharpness"]);
  const effects = [{ id: "scaled_effect", effect: "attack", source: "SELF", metric: "ONE", multiplier: 4, repeatMetric: "ONE", repeatMultiplier: 2 }];
  const main = new Element();
  context.renderEffects(effects, "Effects", main);
  const box = main.children[0].querySelector(".effects").children[0];
  assert.match(box.innerHTML, /<option value="ONE" selected>ONE<\/option>/);

  context.validOneDoc = {
    abilities: [
      { id: "multi", name: "Multi", type: "ACTIVE", cost: [], effects }
    ]
  };
  vm.runInContext("docRoot = validOneDoc;", context);
  assert.equal(context.validate().length, 0);
});

test("lose_qi defaults to Random element dropdown and supports specific elements", () => {
  const context = harness(["sharpness"]);
  const effects = [{ id: "lose_qi", amount: 2 }];
  const main = new Element();
  context.renderEffects(effects, "Effects", main);
  const box = main.children[0].querySelector(".effects").children[0];
  assert.match(box.innerHTML, /<select data-param="element"/);
  assert.match(box.innerHTML, /<option value="" selected>Random<\/option>/);

  const select = box.querySelector('[data-param="element"]');
  select.value = "water";
  select.oninput();
  assert.equal(effects[0].element, "water");

  select.value = "";
  select.oninput();
  assert.equal("element" in effects[0], false);

  context.loseDoc = {
    abilities: [
      { id: "drain_qi", name: "Drain Qi", type: "ACTIVE", cost: [], effects: [{ id: "lose_qi", amount: 2 }, { id: "lose_qi", element: "fire", amount: 1 }] }
    ]
  };
  vm.runInContext("docRoot = loseDoc;", context);
  assert.equal(context.validate().length, 0);
});
