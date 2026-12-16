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

test("status catalog populates apply_status datalist and transfer_random_debuff preset works", () => {
  const context = harness(["next_attack_damage"], true, ["poison", "strength", "vulnerable", "weak"]);
  const effects = [{ id: "apply_status", statusId: "weak", stacks: 2 }];
  const main = new Element();
  context.renderEffects(effects, "Effects", main);
  const card = main.children[0];
  const box = card.querySelector(".effects").children[0];
  assert.match(box.innerHTML, /<input data-param="statusId"[^>]+list="status-Effects-0"/);
  assert.match(box.innerHTML, /<option value="strength">/);
  assert.match(box.innerHTML, /<option value="weak">/);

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
