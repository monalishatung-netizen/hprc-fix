// ---- grade rule engine (pure functions; shared by content.js and popup.js) ----
var AB_GRADES = ["A", "B", "C", "D"];

function abNormalizeRules(r) {
  r = r || {};
  var grades = {A: true, B: true, C: false, D: false};
  if (r.grades) AB_GRADES.forEach(function (g) { grades[g] = !!r.grades[g]; });
  if (!AB_GRADES.some(function (g) { return grades[g]; })) grades.A = true;
  var start = {B: 2, C: 0, D: 0}, step = {B: 1, C: 0, D: 0};
  ["B", "C", "D"].forEach(function (g) {
    if (r.start && r.start[g] !== undefined && r.start[g] !== "") start[g] = Number(r.start[g]) || 0;
    if (r.step && r.step[g] !== undefined && r.step[g] !== "") step[g] = Number(r.step[g]) || 0;
  });
  return {
    block: Math.max(1, Math.floor(Number(r.block) || 10)),
    grades: grades,
    start: start,
    step: step,
    shuffle: r.shuffle !== false,
    ranges: abParseRanges(r.rangesText || "")
  };
}

// lines like "1-5: B=2, C=1"  or  "11+: B=4"  (counts of the grades other than the first enabled one)
function abParseRanges(text) {
  var out = [];
  String(text || "").split(/\n|;/).forEach(function (line) {
    line = line.trim();
    if (!line) return;
    var m = line.match(/^(\d+)\s*(?:-\s*(\d+)|(\+))?\s*[:=]\s*(.+)$/);
    if (!m) return;
    var from = Number(m[1]);
    var to = m[2] ? Number(m[2]) : (m[3] ? Infinity : from);
    var counts = {};
    m[4].split(/[,\s]+/).forEach(function (p) {
      var q = p.match(/^([ABCDabcd])\s*[=:]?\s*(\d+)$/);
      if (q) counts[q[1].toUpperCase()] = Number(q[2]);
    });
    out.push({from: from, to: to, counts: counts});
  });
  return out.sort(function (a, b) { return a.from - b.from; });
}

// how many A/B/C/D one student gets, for N boxes. index is 0-based. The first enabled grade is the "rest" grade.
function abGradeCounts(index, N, rules) {
  var enabled = AB_GRADES.filter(function (g) { return rules.grades[g]; });
  var filler = enabled[0] || "A";
  var others = enabled.slice(1);
  var num = index + 1;
  var want = {};
  if (rules.ranges.length) {
    var r = null;
    for (var i = 0; i < rules.ranges.length; i++) if (num >= rules.ranges[i].from && num <= rules.ranges[i].to) r = rules.ranges[i];
    if (!r) r = num < rules.ranges[0].from ? rules.ranges[0] : rules.ranges[rules.ranges.length - 1];
    others.forEach(function (g) { want[g] = Number(r.counts[g] || 0); });
  } else {
    var block = Math.floor(index / Math.max(1, rules.block));
    others.forEach(function (g) { want[g] = Number(rules.start[g] || 0) + Number(rules.step[g] || 0) * block; });
  }
  var sum = 0;
  others.forEach(function (g) { want[g] = Math.max(0, Math.round(want[g])); sum += want[g]; });
  for (var k = others.length - 1; k >= 0 && sum > N; k--) {
    var g2 = others[k];
    var cut = Math.min(want[g2], sum - N);
    want[g2] -= cut;
    sum -= cut;
  }
  want[filler] = N - sum;
  AB_GRADES.forEach(function (g) { if (want[g] === undefined) want[g] = 0; });
  return want;
}

function abShuffle(a) {
  for (var i = a.length - 1; i > 0; i--) {
    var j = Math.floor(Math.random() * (i + 1));
    var t = a[i]; a[i] = a[j]; a[j] = t;
  }
  return a;
}

function abLetters(index, N, rules) {
  var counts = abGradeCounts(index, N, rules);
  var vals = [];
  AB_GRADES.forEach(function (g) { for (var i = 0; i < counts[g]; i++) vals.push(g); });
  return rules.shuffle ? abShuffle(vals) : vals;
}


const $=id=>document.getElementById(id);
const PRESETS={
 classic:{block:10,grades:{A:true,B:true,C:false,D:false},start:{B:2,C:0,D:0},step:{B:1,C:0,D:0},rangesText:""},
 ab5:{block:5,grades:{A:true,B:true,C:false,D:false},start:{B:2,C:0,D:0},step:{B:1,C:0,D:0},rangesText:""},
 abc5:{block:5,grades:{A:true,B:true,C:true,D:false},start:{B:2,C:1,D:0},step:{B:1,C:0,D:0},rangesText:""}
};
function readRules(){
 return {
  block:Number($("block").value)||10,
  grades:{A:$("gA").checked,B:$("gB").checked,C:$("gC").checked,D:$("gD").checked},
  start:{B:$("sB").value,C:$("sC").value,D:$("sD").value},
  step:{B:$("tB").value,C:$("tC").value,D:$("tD").value},
  shuffle:$("shuffle").checked,
  rangesText:$("ranges").value
 };
}
function writeRules(r){
 r=r||PRESETS.classic;
 $("block").value=r.block||10;
 ["A","B","C","D"].forEach(g=>{$("g"+g).checked=!!(r.grades&&r.grades[g]);});
 ["B","C","D"].forEach(g=>{$("s"+g).value=(r.start&&r.start[g]!==undefined)?r.start[g]:0;$("t"+g).value=(r.step&&r.step[g]!==undefined)?r.step[g]:0;});
 $("shuffle").checked=r.shuffle!==false;
 $("ranges").value=r.rangesText||"";
}
function paintPreview(){
 const rules=abNormalizeRules(readRules());
 const N=Math.max(2,Number($("nBoxes").value)||11);
 const lines=[];
 const fmt=c=>AB_GRADES.filter(g=>c[g]>0).map(g=>g+" "+c[g]).join(" · ")||"-";
 if(rules.ranges.length){
  rules.ranges.slice(0,10).forEach(r=>{
   const c=abGradeCounts(r.from-1,N,rules);
   lines.push("Students "+r.from+(r.to===Infinity?"+":(r.to>r.from?"-"+r.to:""))+": "+fmt(c));
  });
 }else{
  for(let k=0;k<8;k++){
   const from=k*rules.block+1,to=(k+1)*rules.block;
   lines.push("Students "+from+"-"+to+": "+fmt(abGradeCounts(k*rules.block,N,rules)));
  }
  lines.push("... and so on for every next group of "+rules.block+" students");
 }
 const ignored=[];
 if(rules.ranges.length){
  const used={};
  rules.ranges.forEach(r=>Object.keys(r.counts).forEach(g=>{ if(r.counts[g]>0) used[g]=true; }));
  AB_GRADES.forEach(g=>{ if(used[g]&&!rules.grades[g]) ignored.push(g); });
 }
 $("preview").textContent="With "+N+" boxes per student:\n"+lines.join("\n")+
  (ignored.length?"\n\nNote: "+ignored.join(", ")+" is written in your ranges but not ticked in 'Grades to use', so it is ignored. Tick it above.":"");
}
async function saveRules(){
 try{ await chrome.storage.local.set({rules:readRules(),nBoxes:Number($("nBoxes").value)||11}); }catch(e){}
 paintPreview();
}
["block","gA","gB","gC","gD","sB","sC","sD","tB","tC","tD","shuffle","ranges","nBoxes"].forEach(id=>{
 $(id).addEventListener("input",saveRules);
 $(id).addEventListener("change",saveRules);
});
function applyPreset(name){ writeRules(PRESETS[name]); saveRules(); $("status").textContent="Preset loaded. You can still change any number."; }
$("pClassic").onclick=()=>applyPreset("classic");
$("pAB5").onclick=()=>applyPreset("ab5");
$("pABC5").onclick=()=>applyPreset("abc5");

$("manualToggle").onclick=()=>{$("manual").hidden=!$("manual").hidden};
async function getSettings(){
 const saved=await chrome.storage.local.get({row:"",fields:"",manualRow:"",manualFields:""});
 return {
  row:$("row").value.trim()||saved.row,
  fields:$("fields").value.trim()||saved.fields,
  manualRow:saved.manualRow,
  manualFields:saved.manualFields,
  limit:Number($("limit").value)||0,
  rules:readRules()
 };
}
(async()=>{
 const s=await chrome.storage.local.get({row:"",fields:"",manualRow:"",lastN:0,nBoxes:0,rules:null});
 $("row").value=s.manualRow||"";$("fields").value=s.manualRow?(s.fields||""):"";
 writeRules(s.rules);
 $("nBoxes").value=s.nBoxes||s.lastN||11;
 paintPreview();
})();
$("save").onclick=async()=>{
 const row=$("row").value.trim(),fields=$("fields").value.trim();
 await chrome.storage.local.set({row,fields,manualRow:row,manualFields:fields});
 $("status").textContent="Manual selectors saved. They are used instead of automatic detection until you tap 'Go back to automatic detection'.";
};
$("clearManual").onclick=async()=>{
 await chrome.storage.local.set({manualRow:"",manualFields:""});
 $("row").value="";$("fields").value="";
 $("status").textContent="Automatic detection is back on.";
};
async function send(type){
 const [tab]=await chrome.tabs.query({active:true,currentWindow:true});
 if(!tab?.id){$("status").textContent="No active tab.";return;}
 try{
  const result=await chrome.tabs.sendMessage(tab.id,{type,settings:await getSettings()});
  $("status").textContent=result?.message||"Done.";
  if(result&&result.boxes){$("nBoxes").value=result.boxes;saveRules();}
 }catch(e){$("status").textContent="Cannot read this page. Refresh the website and try again. Some browser-internal pages cannot be accessed.";}
}
$("detect").onclick=()=>send("AB_AUTO_DETECT");
$("fill").onclick=()=>send("AB_FILL");

async function sendRaw(type){
 const [tab]=await chrome.tabs.query({active:true,currentWindow:true});
 if(!tab?.id) return null;
 try{ return await chrome.tabs.sendMessage(tab.id,{type,settings:await getSettings()}); }catch(e){ return null; }
}
function paintManual(on){
 const b=$("manualMode");
 b.dataset.on=on?"1":"0";
 b.textContent=on?"Manual A/B/C/D Mode: ON (tap to turn off)":"Manual A/B/C/D Mode: OFF (tap to turn on)";
 b.style.background=on?"#15803d":"#1769aa";
}
$("manualMode").onclick=async()=>{
 const turnOn=$("manualMode").dataset.on!=="1";
 const r=await sendRaw(turnOn?"AB_MANUAL_ON":"AB_MANUAL_OFF");
 if(!r){ $("status").textContent="Cannot read this page. Refresh the website and try again."; return; }
 paintManual(!!r.enabled);
 $("status").textContent=r.message||"Done.";
};
(async()=>{ const r=await sendRaw("AB_MANUAL_STATUS"); paintManual(!!(r&&r.enabled)); })();
