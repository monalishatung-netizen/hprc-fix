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

// BCO / DPLS filler: finds the student rows by itself, fills EVERY editable box of every row with A/B/C/D by your rules.
// It never submits anything.

function isBoxCandidate(el){
 if(!(el instanceof HTMLInputElement||el instanceof HTMLTextAreaElement)) return false;
 if(el instanceof HTMLInputElement){
  const t=(el.type||"text").toLowerCase();
  if(t!=="text"&&t!=="search"&&t!=="") return false;
 }
 if(el.disabled||el.readOnly||!el.getClientRects().length) return false;
 const meta=((el.name||"")+" "+(el.id||"")+" "+(el.className||"")+" "+(el.placeholder||"")).toLowerCase();
 if(/captcha|password|login|filter|search|keyword/.test(meta)) return false;
 return true;
}
function allBoxes(root){
 return Array.from(root.querySelectorAll('input:not([type]),input[type="text"],input[type="search"],textarea')).filter(isBoxCandidate);
}
function visibleTextInputs(root) {
 return allBoxes(root);
}
function cssEscape(s){return CSS.escape(s);}
function cssPath(el){
 const parts=[];
 let cur=el;
 while(cur&&cur.nodeType===1&&cur!==document.documentElement){
  if(cur.id&&document.querySelectorAll("#"+cssEscape(cur.id)).length===1){parts.unshift("#"+cssEscape(cur.id));break;}
  let i=1,sib=cur;
  while((sib=sib.previousElementSibling)) if(sib.tagName===cur.tagName) i++;
  parts.unshift(cur.tagName.toLowerCase()+":nth-of-type("+i+")");
  cur=cur.parentElement;
 }
 return parts.join(" > ");
}
// Finds the list of student rows: the parent whose children are the most repeated "rows with several boxes".
// Any number of students (no limit) and any number of boxes per student (11, 15, ...).
function detectGroups(){
 const boxes=allBoxes(document.body);
 if(boxes.length<2) return null;
 const parents=new Map();
 for(const box of boxes){
  let child=box,depth=0;
  while(child&&child.parentElement&&depth<14){
   const p=child.parentElement;
   let m=parents.get(p);
   if(!m){m=new Map();parents.set(p,m);}
   m.set(child,(m.get(child)||0)+1);
   child=p;depth++;
  }
 }
 let best=null;
 parents.forEach((kids,P)=>{
  if(P===document.body||P===document.documentElement) return;
  const counted=[];
  kids.forEach((n,el)=>{ if(n>=2) counted.push({el,n}); });
  if(counted.length<2) return;
  const freq=new Map();
  counted.forEach(x=>freq.set(x.n,(freq.get(x.n)||0)+1));
  let modal=0,mf=0;
  freq.forEach((f,n)=>{ if(f>mf||(f===mf&&n>modal)){mf=f;modal=n;} });
  const keep=counted.filter(x=>x.n>=Math.max(2,Math.floor(modal/2)));
  const score=keep.length*modal;
  if(!best||score>best.score) best={P,rows:keep.map(x=>x.el),modal,score,freq};
 });
 if(!best||best.rows.length<2) return null;
 // document order
 best.rows.sort((a,b)=>(a.compareDocumentPosition(b)&Node.DOCUMENT_POSITION_FOLLOWING)?-1:1);
 const tag=best.rows[0].tagName.toLowerCase();
 const mixed=[];
 best.freq.forEach((f,n)=>mixed.push(n+" boxes x "+f));
 return {
  row: cssPath(best.P)+" > "+tag,
  fields:'input:not([type]),input[type="text"],input[type="search"],textarea',
  rows:best.rows,
  count:best.rows.length,
  modal:best.modal,
  mixedText:mixed.join(", ")
 };
}
function setValue(el,value){
 const proto=el instanceof HTMLTextAreaElement?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
 const setter=Object.getOwnPropertyDescriptor(proto,"value")?.set;
 if(setter) setter.call(el,value); else el.value=value;
 el.dispatchEvent(new Event("input",{bubbles:true}));
 el.dispatchEvent(new Event("change",{bubbles:true}));
}
// ---- Manual mode: tap a box inside a student's row, then pick A / B / C / D from a dropdown ----
window.__abManual = window.__abManual || {enabled:false,rowSelector:"",menu:null,target:null,touched:[],lastDetect:0};
function abManualResolveRow(preferred){
 const st=window.__abManual;
 st.lastDetect=Date.now();
 if(preferred){
  try{ if(document.querySelector(preferred)){ st.rowSelector=preferred; return true; } }catch(e){}
 }
 const d=detectGroups();
 if(d){ st.rowSelector=d.row; return true; }
 st.rowSelector="";
 return false;
}
function abManualCandidate(el){
 const st=window.__abManual;
 if(!(el instanceof HTMLInputElement||el instanceof HTMLTextAreaElement)) return false;
 if(el instanceof HTMLInputElement){
  const t=(el.type||"text").toLowerCase();
  if(t!=="text"&&t!=="search"&&t!=="") return false;
 }
 if(el.disabled||el.readOnly||!el.getClientRects().length) return false;
 const meta=((el.name||"")+" "+(el.id||"")+" "+(el.className||"")).toLowerCase();
 if(/captcha|password|login|filter/.test(meta)) return false;
 // Only boxes inside a student's row are handled, never the page's search or filter boxes
 if(!st.rowSelector && Date.now()-st.lastDetect>1500) abManualResolveRow("");
 if(!st.rowSelector) return false;
 try{ return !!el.closest(st.rowSelector); }catch(e){ return false; }
}
function abManualClose(){
 const st=window.__abManual;
 if(st.menu&&st.menu.parentNode) st.menu.parentNode.removeChild(st.menu);
 if(st.target){ try{ st.target.style.outline=""; }catch(e){} }
 st.menu=null; st.target=null;
}
function abManualChoose(letter){
 const st=window.__abManual;
 const el=st.target;
 if(!el) return;
 setValue(el,letter);
 abManualClose();
 try{ el.style.outline="2px solid #16a34a"; setTimeout(()=>{ try{ el.style.outline=""; }catch(e){} },700); }catch(e){}
}
function abManualOpen(el){
 abManualClose();
 const st=window.__abManual;
 st.target=el;
 try{ el.style.outline="2px solid #1769aa"; }catch(e){}
 const m=document.createElement("div");
 m.setAttribute("style","position:fixed;z-index:2147483647;background:#fff;border:1px solid #1769aa;border-radius:10px;box-shadow:0 6px 20px rgba(0,0,0,.35);padding:4px;display:flex;flex-direction:column;gap:4px;min-width:96px;");
 ["A","B","C","D"].forEach(L=>{
  const b=document.createElement("button");
  b.type="button";
  b.textContent=L;
  const on=(el.value||"").trim().toUpperCase()===L;
  b.setAttribute("style","height:42px;font:700 20px Arial,sans-serif;border:0;border-radius:7px;cursor:pointer;color:"+(on?"#fff":"#1769aa")+";background:"+(on?"#1769aa":"#eaf2fb")+";");
  b.addEventListener("click",ev=>{ev.preventDefault();ev.stopPropagation();abManualChoose(L);});
  m.appendChild(b);
 });
 document.body.appendChild(m);
 const r=el.getBoundingClientRect();
 const mw=m.offsetWidth,mh=m.offsetHeight;
 const left=Math.min(Math.max(4,r.left+r.width/2-mw/2),Math.max(4,window.innerWidth-mw-4));
 let top=r.bottom+4;
 if(top+mh>window.innerHeight-4) top=Math.max(4,r.top-mh-4);
 m.style.left=left+"px";
 m.style.top=top+"px";
 st.menu=m;
}
function abManualOnPointerDown(e){
 const st=window.__abManual;
 if(!st.enabled) return;
 const t=e.target;
 if(st.menu&&st.menu.contains(t)) return;
 if(abManualCandidate(t)){
  // Stop the phone keyboard from opening; the dropdown is used instead
  if(!st.touched.some(x=>x.el===t)) st.touched.push({el:t,prev:t.getAttribute("inputmode")});
  t.setAttribute("inputmode","none");
 }
}
function abManualOnClick(e){
 const st=window.__abManual;
 if(!st.enabled) return;
 const t=e.target;
 if(st.menu&&st.menu.contains(t)) return;
 if(abManualCandidate(t)){
  e.preventDefault();
  e.stopPropagation();
  try{ t.blur(); }catch(err){}
  abManualOpen(t);
 }else{
  abManualClose();
 }
}
function abManualOn(preferredRow){
 const st=window.__abManual;
 const found=abManualResolveRow(preferredRow||"");
 if(!st.enabled){
  document.addEventListener("pointerdown",abManualOnPointerDown,true);
  document.addEventListener("click",abManualOnClick,true);
  window.addEventListener("scroll",abManualClose,true);
  st.enabled=true;
 }
 return found;
}
function abManualOff(){
 const st=window.__abManual;
 document.removeEventListener("pointerdown",abManualOnPointerDown,true);
 document.removeEventListener("click",abManualOnClick,true);
 window.removeEventListener("scroll",abManualClose,true);
 abManualClose();
 st.touched.forEach(x=>{
  try{ if(x.prev===null) x.el.removeAttribute("inputmode"); else x.el.setAttribute("inputmode",x.prev); }catch(e){}
 });
 st.touched=[];
 st.enabled=false;
}
// Keep manual mode on after the portal page reloads (only becomes active on pages that contain BCO student rows)
try{
 chrome.storage.local.get({manualMode:false,row:""},saved=>{
  if(saved&&saved.manualMode) abManualOn(saved.row||"");
 });
}catch(e){}

// Keep manual mode on after the portal page reloads (only becomes active on pages that contain BCO student rows)
try{
 chrome.storage.local.get({manualMode:false,row:""},saved=>{
  if(saved&&saved.manualMode) abManualOn(saved.row||"");
 });
}catch(e){}

function abFillAll(settings){
 settings=settings||{};
 const rules=abNormalizeRules(settings.rules);
 let rows=null,note="";
 if(settings.manualRow&&settings.manualFields){
  try{ rows=Array.from(document.querySelectorAll(settings.manualRow)); note="Using your manual selectors. "; }catch(e){ rows=null; }
 }
 let det=null;
 if(!rows||!rows.length){
  det=detectGroups();
  if(!det) return {message:"Could not find the student rows on this page. Open the marks page (the one with the boxes) and try again, or use Manual selector settings."};
  rows=det.rows;
 }
 const limit=Number(settings.limit)>0?Number(settings.limit):Infinity;
 let filled=0,skipped=0,boxes=0,lastN=0;
 rows.slice(0,limit).forEach((row,index)=>{
  let fields;
  if(settings.manualRow&&settings.manualFields&&!det){
   fields=Array.from(row.querySelectorAll(settings.manualFields)).filter(isBoxCandidate);
  }else{
   fields=allBoxes(row);
  }
  if(fields.length<2){skipped++;return;}
  const vals=abLetters(index,fields.length,rules);
  fields.forEach((f,i)=>setValue(f,vals[i]));
  filled++;boxes+=fields.length;lastN=fields.length;
 });
 try{ chrome.storage.local.set({lastN:lastN||(det&&det.modal)||11}); }catch(e){}
 return {message:note+"Filled "+filled+" student(s), "+boxes+" boxes ("+(filled?Math.round(boxes/filled*10)/10:0)+" per student)"+(skipped?"; skipped "+skipped+" row(s) with fewer than 2 boxes":"")+". Nothing was submitted. Please review all entries before submitting on the website."};
}

chrome.runtime.onMessage.addListener((msg,sender,sendResponse)=>{
 try{
  if(msg.type==="AB_AUTO_DETECT"){
   const d=detectGroups();
   if(!d){sendResponse({message:"Could not find repeated student rows with several text boxes. Make sure the marks page with the boxes is open, or use Manual selector settings."});return true;}
   chrome.storage.local.set({row:d.row,fields:d.fields,lastN:d.modal});
   sendResponse({message:"Found "+d.count+" student row(s) with "+d.modal+" boxes each"+(d.mixedText.indexOf(",")>-1?" (counts: "+d.mixedText+")":"")+". Press Fill to enter A/B/C/D by your rules.",rows:d.count,boxes:d.modal});
   return true;
  }
  if(msg.type==="AB_MANUAL_ON"){
   const found=abManualOn((msg.settings&&msg.settings.row)||"");
   chrome.storage.local.set({manualMode:true});
   sendResponse({enabled:true,message:found
    ?"Manual mode ON. Tap any box in a student's row and choose A, B, C or D from the dropdown. Nothing is submitted."
    :"Manual mode ON, but no student rows were found on this page yet. Open the marks page; it starts working on the student rows automatically."});
   return true;
  }
  if(msg.type==="AB_MANUAL_OFF"){
   abManualOff();
   chrome.storage.local.set({manualMode:false});
   sendResponse({enabled:false,message:"Manual mode OFF. The boxes work normally again."});
   return true;
  }
  if(msg.type==="AB_MANUAL_STATUS"){
   sendResponse({enabled:!!window.__abManual.enabled});
   return true;
  }
  if(msg.type==="AB_FILL"){
   sendResponse(abFillAll(msg.settings));
   return true;
  }
 }catch(e){sendResponse({message:"Error: "+e.message});return true;}
});
