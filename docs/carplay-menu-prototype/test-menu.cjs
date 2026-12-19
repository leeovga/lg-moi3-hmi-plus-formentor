/* Run: node --test docs/carplay-menu-prototype/test-menu.cjs */
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const assert = require("node:assert/strict");
const {test} = require("node:test");
const source = fs.readFileSync(path.join(__dirname,"preview.html"),"utf8");
const script = source.match(/<script id="menu-model">([\s\S]*?)<\/script>/)[1];
const M = vm.runInNewContext(script+"\nMenuModel;");
const a = (s,type,extra={})=>M.reduce(s,{type,...extra});
const send = (s,type,extra={})=>a(s,type,{ticket:s.ticket,seq:s.sequence+1,...extra});
const armed = () => a(M.initial(undefined,"compatible"),"arm",{value:true});
const start = () => a(a(armed(),"ask"),"confirm");
const ready = () => send(start(),"ready",{gate:true,native:true});
const liveEvidence = {gate:true,owner:true,video:true,generation:true,presented:true,fresh:true};
const recoveryEvidence = {boot:true,guard:true,released:true,native:true,receipt:true,unaffected:true,after:true};
const live = () => send(ready(),"live",liveEvidence);
test("default unavailable, unarmed and no positive physical evidence",()=>{
  const s=M.initial(),v=M.view(s);
  assert.equal(s.phase,"unavailable");assert.equal(s.prefs.allowTrial,false);
  assert.equal(v.startAllowed,false);assert.equal(v.reason,"missing");
  assert.equal(v.source,"sourceUnknown");assert.equal(v.checks.route,null);
});
test("strict preferences reject invalid schema, types and unknown fields",()=>{
  for(const p of [null,[],{}, {schema:2,allowTrial:true},{schema:1,allowTrial:"true"},{schema:1,allowTrial:true,autoStart:true}]){
    assert.equal(M.parsePrefs(p).allowTrial,false);
  }
  assert.equal(M.parsePrefs({schema:1,allowTrial:true}).allowTrial,true);
});
test("loading enabled preference never starts automatically",()=>{
  const s=M.initial({schema:1,allowTrial:true},"compatible");
  assert.equal(s.phase,"idle");assert.equal(s.ticket,null);assert.equal(s.pending,false);
});
test("arm with missing assets is still blocked",()=>{
  const s=a(M.initial(),"arm",{value:true});assert.equal(M.view(s).reason,"missing");
  assert.equal(a(s,"ask"),s);assert.equal(a(s,"confirm"),s);
});
test("all admission blockers and source AA preservation",()=>{
  for(const [fixture,reason] of [["pending","missing"],["aa","aaBusy"],["unknown","notParked"],["foreign","routeUnknown"],["receipt","recoveryRequired"]]){
    const s=M.initial({schema:1,allowTrial:true},fixture);
    assert.equal(M.block(s),reason);assert.equal(a(s,"ask"),s);
    assert.notEqual(s.phase,"starting");
    if(fixture==="aa")assert.equal(M.view(s).source,"sourceAA");
  }
});
test("compatible requires preference and explicit confirmation",()=>{
  const idle=M.initial(undefined,"compatible");assert.equal(M.block(idle),"notEnabled");
  const s=armed();assert.equal(a(s,"confirm"),s);
  const pending=a(s,"ask");assert.equal(pending.pending,true);assert.equal(pending.phase,"idle");
  const next=a(pending,"confirm");assert.equal(next.phase,"starting");assert.equal(next.ticket,1);
});
test("cancel confirmation leaves original source and no ticket",()=>{
  const s=a(a(armed(),"ask"),"cancel");
  assert.equal(s.pending,false);assert.equal(s.ticket,null);assert.equal(M.view(s).source,"sourceNative");
});
test("fixture changes cancel pending request; no stale confirm",()=>{
  const s=a(a(armed(),"ask"),"fixture",{value:"aa"});
  assert.equal(s.pending,false);assert.equal(a(s,"confirm"),s);
});
test("preference, scenario and duplicate requests locked while active",()=>{
  const s=start();
  for(const e of [{type:"arm",value:false},{type:"fixture",value:"aa"},{type:"resetPrefs"},{type:"ask"},{type:"confirm"}])assert.equal(M.reduce(s,e),s);
});
test("ready requires channel and native route, stays native",()=>{
  const s=start();assert.equal(send(s,"ready",{gate:true,native:false}),s);
  const r=ready();assert.equal(r.phase,"ready");assert.equal(M.view(r).source,"sourceNative");
  assert.equal(M.view(r).checks.video,false);
});
test("live requires every proof; partial proof restores",()=>{
  for(const key of Object.keys(liveEvidence)){
    const s=send(ready(),"live",{...liveEvidence,[key]:false});
    assert.equal(s.phase,"restoring");assert.equal(M.view(s).source,"sourceUnknown");
  }
  const s=live();assert.equal(s.phase,"live");assert.equal(M.view(s).source,"sourceCarplay");
});
test("live cannot be promoted before ready or by stale observation",()=>{
  const s=start();assert.equal(send(s,"live",liveEvidence),s);
  const r=ready();assert.equal(send(r,"live",{...liveEvidence,seq:r.sequence}),r);
  assert.equal(send(r,"live",{...liveEvidence,ticket:999}),r);
});
test("manual stop and recovery require proof and return idle",()=>{
  const stop=a(live(),"stop");assert.equal(stop.phase,"restoring");
  assert.equal(a(stop,"stop"),stop);assert.equal(a(stop,"ask"),stop);
  const end=send(stop,"recovered",recoveryEvidence);
  assert.equal(end.phase,"idle");assert.equal(end.ticket,null);assert.equal(M.view(end).source,"sourceNative");
});
test("disconnect in Starting, Ready and Live restores once then error",()=>{
  for(const s of [start(),ready(),live()]){
    const r=send(s,"disconnect");assert.equal(r.phase,"restoring");
    assert.equal(send(r,"disconnect"),r);
    const end=send(r,"recovered",recoveryEvidence);
    assert.equal(end.phase,"error");assert.equal(end.ticket,null);assert.equal(end.pending,false);
  }
});
test("any missing recovery evidence blocks new session",()=>{
  for(const k of Object.keys(recoveryEvidence)){
    const s=send(a(live(),"stop"),"recovered",{...recoveryEvidence,[k]:false});
    assert.equal(s.phase,"recoveryRequired");
    assert.equal(a(s,"ask"),s);assert.equal(a(s,"fixture",{value:"compatible"}),s);
    assert.equal(a(s,"resetPrefs"),s);assert.equal(M.view(s).source,"sourceUnknown");
  }
});
test("unknown boot blocks when active or restoring",()=>{
  for(const s of [start(),ready(),live(),a(live(),"stop")]){
    const r=send(s,"boot");assert.equal(r.phase,"recoveryRequired");assert.equal(M.view(r).startAllowed,false);
  }
});
test("old session events cannot alter a newer session",()=>{
  let end=send(a(live(),"stop"),"recovered",recoveryEvidence);
  const n=a(a(end,"ask"),"confirm");
  assert.equal(n.ticket,2);assert.equal(send(n,"disconnect",{ticket:1}),n);
});
test("reset preference is local and never starts",()=>{
  const s=a(armed(),"resetPrefs");assert.equal(s.prefs.allowTrial,false);
  assert.equal(s.phase,"idle");assert.equal(s.ticket,null);
});
test("event log bounded at 30 entries",()=>{
  let s=M.initial();
  for(let i=0;i<60;i++)s=a(s,"arm",{value:i%2===0});
  assert.equal(s.events.length,30);assert.equal(s.events.at(-1).code,"PREF_OFF");
});
test("arbitrary event and unknown fixture ignored",()=>{
  const s=armed();assert.equal(a(s,"unsafe"),s);assert.equal(a(s,"fixture",{value:"__proto__"}),s);
});

// UI binding tests with a tiny DOM double, not a rendering engine.
function uiFixture() {
  const ui=source.match(/<script id="menu-ui">([\s\S]*?)<\/script>/)[1];
  const markup=source.split('<script id="menu-model">')[0];
  const ids=[...markup.matchAll(/\bid="([^"]+)"/g)].map(m=>m[1]);
  assert.equal(new Set(ids).size,ids.length,"unique HTML ids");
  class Element {
    constructor(){this.textContent="";this.hidden=false;this.disabled=false;this.checked=false;this.value="";
      this.dataset={};this.attributes={};this.children=[];this.handlers={};
      this.classList={toggle:()=>{}};this.open=false;}
    setAttribute(k,v){this.attributes[k]=v;}
    replaceChildren(...c){this.children=c;}
    append(...c){this.children.push(...c);}
    addEventListener(event,handler){this.handlers[event]=handler;}
    showModal(){this.open=true;}
    close(){this.open=false;}
    focus(){this.focused=true;}
  }
  const elements=Object.fromEntries(ids.map(id=>[id,new Element()]));
  const translations=[...markup.matchAll(/data-t="([^"]+)"/g)].map(m=>Object.assign(new Element(),{dataset:{t:m[1]}}));
  const document={documentElement:{},getElementById:id=>elements[id]??null,createElement:()=>new Element(),
    querySelectorAll:()=>translations};
  const context=vm.createContext({document});
  vm.runInContext(script+"\n"+ui,context);
  const get=id=>elements[id];
  const click=id=>get(id).onclick();
  const select=(id,value)=>get(id).onchange({target:{value,checked:value}});
  return {get,click,select,document,translations,context};
}
test("every static translation key exists in both languages; dictionaries match",()=>{
  const u=uiFixture();
  const keys=vm.runInContext("Object.keys(dict.es).sort().join(',')===Object.keys(dict.en).sort().join(',')",u.context);
  assert.equal(keys,true);
  for(const item of u.translations){
    const key=item.dataset.t;
    assert.equal(vm.runInContext("Object.hasOwn(dict.es,"+JSON.stringify(key)+")",u.context),true,key);
    assert.equal(vm.runInContext("Object.hasOwn(dict.en,"+JSON.stringify(key)+")",u.context),true,key);
  }
});
test("UI links and state reflect real project default, blocked arm, and scenario selection",()=>{
  const u=uiFixture();assert.equal(u.get("status").textContent,"No disponible");
  assert.equal(u.get("mainAction").disabled,true);u.select("armed",true);
  assert.equal(u.get("mainAction").disabled,true);u.select("fixture","aa");
  assert.equal(u.get("activeSource").textContent,"Android Auto (simulado)");
  u.select("fixture","compatible");assert.equal(u.get("mainAction").disabled,false);
});
test("UI buttons invoke confirmation, cancellation, ready/live, and diagnostics",()=>{
  const u=uiFixture();u.select("fixture","compatible");u.select("armed",true);
  u.click("mainAction");assert.equal(u.get("confirm").open,true);u.click("cancel");
  assert.equal(u.get("status").textContent,"Sin sesión");u.click("mainAction");u.click("confirmed");
  assert.equal(u.get("status").textContent,"Iniciando");u.click("ready");assert.equal(u.get("status").textContent,"Preparado");
  assert.equal(u.get("activeSource").textContent,"Original (simulada)");
  u.click("live");assert.equal(u.get("activeSource").textContent,"CarPlay (simulado)");
  u.click("diagnosticShortcut");assert.equal(u.get("diag").hidden,false);
  assert.equal(u.get("events").children[0].children[1].children[1].textContent,"LIVE");
});
test("UI disconnection, recovery failure, language, reset, and navigation",()=>{
  const u=uiFixture();u.select("fixture","compatible");u.select("armed",true);u.click("mainAction");u.click("confirmed");
  u.click("disconnect");assert.equal(u.get("status").textContent,"Restaurando");u.click("fail");
  assert.equal(u.get("status").textContent,"Recuperación requerida");assert.equal(u.get("mainAction").disabled,true);
  u.select("lang","en");assert.equal(u.get("status").textContent,"Recovery required");u.click("resetSim");
  assert.equal(u.get("status").textContent,"Unavailable");assert.equal(u.get("armed").checked,false);
  assert.equal(u.document.documentElement.lang,"en");u.click("navBack");assert.equal(u.get("heading").textContent,"Navigation & maps");assert.equal(u.get("tabs").hidden,true);
  u.click("openMenu");assert.equal(u.get("heading").textContent,"CarPlay Digital Cockpit");assert.equal(u.get("config").hidden,false);
});
