package com.bspsms.android

import org.json.JSONObject

object HprcIndividualJs {

    /** Remembers (and outlines) the last student row the teacher tapped. Safe to run repeatedly. */
    const val TRACKER: String = """
(function() {
    var W = window;
    var docs = [document];
    Array.from(document.querySelectorAll('iframe')).forEach(function(fr) {
        try { if (fr.contentDocument && fr.contentDocument.body) docs.push(fr.contentDocument); } catch (e) {}
    });
    docs.forEach(function(d) {
        if (d.__bspIndTracker) return;
        d.__bspIndTracker = true;
        var handler = function(ev) {
            var el = ev.target;
            if (!el || !el.closest) return;
            var tr = el.closest('tr');
            if (!tr) return;
            if (!tr.querySelector('input, select, textarea')) return;
            if (W.__bspSelTr && W.__bspSelTr !== tr) {
                try { W.__bspSelTr.style.outline = ''; } catch (e) {}
            }
            W.__bspSelTr = tr;
            tr.style.outline = '3px solid #2563eb';
        };
        d.addEventListener('focusin', handler, true);
        d.addEventListener('click', handler, true);
        d.addEventListener('touchstart', handler, true);
    });
    return 'ok';
})();
"""

    private const val COMMON: String = """
var W = window;
var docs = [document];
Array.from(document.querySelectorAll('iframe')).forEach(function(fr) {
    try { if (fr.contentDocument && fr.contentDocument.body) docs.push(fr.contentDocument); } catch (e) {}
});
function isW(el) {
    if (!el || el.disabled || el.readOnly) return false;
    if (el.offsetParent === null) return false;
    if (el.tagName === 'SELECT' || el.tagName === 'TEXTAREA') return true;
    if (el.tagName === 'INPUT') {
        var t = (el.type || 'text').toLowerCase();
        if (t !== 'text' && t !== 'number' && t !== 'tel' && t !== '') return false;
        var meta = ((el.name || '') + ' ' + (el.id || '') + ' ' + (el.className || '')).toLowerCase();
        if (/search|filter|captcha|password|login/.test(meta)) return false;
        return true;
    }
    return false;
}
var best = null, bestCount = 0, bestDoc = document;
docs.forEach(function(d) {
    Array.from(d.querySelectorAll('table')).forEach(function(tbl) {
        var c = Array.from(tbl.querySelectorAll('tr input, tr select, tr textarea')).filter(isW).length;
        if (c > bestCount) { bestCount = c; best = tbl; bestDoc = d; }
    });
});
var dataTrs = [];
if (best) {
    var bodyRows = Array.from(best.querySelectorAll('tbody tr'));
    if (bodyRows.length === 0) bodyRows = Array.from(best.querySelectorAll('tr')).slice(1);
    dataTrs = bodyRows.filter(function(tr) {
        return Array.from(tr.querySelectorAll('input, select, textarea')).some(isW);
    });
}
var selIdx = W.__bspSelTr ? dataTrs.indexOf(W.__bspSelTr) : -1;
if (selIdx < 0) {
    for (var di = 0; di < docs.length; di++) {
        var ae = docs[di].activeElement;
        if (ae && ae.closest) {
            var atr = ae.closest('tr');
            var ai = dataTrs.indexOf(atr);
            if (ai >= 0) { selIdx = ai; W.__bspSelTr = atr; break; }
        }
    }
}
"""

    /** Returns JSON about the selected row: student, page category/subject and its writable boxes. */
    fun readSelectionJs(): String = "(function() {\n" + COMMON + """
function selectedLabel(patterns) {
    var result = '';
    docs.forEach(function(d) {
        Array.from(d.querySelectorAll('select')).forEach(function(sel) {
            var meta = ((sel.name || '') + ' ' + (sel.id || '')).toLowerCase();
            var lab = '';
            if (sel.id) {
                var l = d.querySelector('label[for="' + sel.id + '"]');
                if (l) lab = l.innerText || '';
            }
            var all = (meta + ' ' + lab).toLowerCase();
            if (patterns.some(function(p) { return p.test(all); })) {
                var opt = sel.options[sel.selectedIndex];
                if (opt && !result) result = (opt.text || '').trim();
            }
        });
    });
    return result;
}
var scopeParts = [];
docs.forEach(function(d) {
    Array.from(d.querySelectorAll('h1, h2, h3, h4, h5, .box-title, .page-title, .panel-title, caption, legend')).forEach(function(h) {
        scopeParts.push((h.innerText || '').replace(/\s+/g, ' ').trim());
    });
});
var headerLabels = [];
if (best) {
    headerLabels = Array.from(best.querySelectorAll('thead tr:last-child th, thead th, tr:first-child th'))
        .map(function(th) { return (th.innerText || '').replace(/\s+/g, ' ').trim(); });
    scopeParts.push(headerLabels.join(' '));
}
scopeParts.push(selectedLabel([/evaluation|assessment|category|exam/]));
var pageText = scopeParts.join('\n');
var urlLower = (location.href || '').toLowerCase();
var cat = 'Summative';
if (/formative/.test(urlLower) || /formative/i.test(pageText) && !/summative/i.test(pageText)) cat = 'Formative';
else if (/lpcd/.test(urlLower) || /\blpcd\b|learning\s+perspective/i.test(pageText)) cat = 'LPCD';
else if (/bco/.test(urlLower) || /\bbco\b|co-?curricular|behavio/i.test(pageText)) cat = 'BCO';
else if (/dpls/.test(urlLower) || /\bdpls\b|developmental profile|life skills/i.test(pageText)) cat = 'DPLS';
var out = {
    ok: true, hasTable: bestCount > 0, selected: selIdx >= 0, rowIndex: selIdx,
    studentName: '', roll: '', studentCode: '', category: cat,
    subject: selectedLabel([/subject|language/]), fields: [],
    term: selectedLabel([/term|phase|evaluation|summative/]), className: selectedLabel([/\bclass\b|grade/]),
    pageText: pageText.slice(0, 600)
};
if (selIdx >= 0) {
    var tr = dataTrs[selIdx];
    var tds = Array.from(tr.children);
    tds.forEach(function(td, ci) {
        if (td.querySelector('input, select, textarea')) return;
        var t = (td.innerText || '').replace(/\s+/g, ' ').trim();
        if (!t) return;
        if (!/\D/.test(t) && t.length >= 10 && t.length <= 18) { if (!out.studentCode) out.studentCode = t; return; }
        if (!/\D/.test(t) && t.length <= 4 && ci <= 2) { if (!out.roll) out.roll = t; return; }
        if (/[A-Za-z\u0980-\u09FF]{2,}/.test(t) && !out.studentName && !/^(male|female|other)/i.test(t)) out.studentName = t;
    });
    var ctrls = Array.from(tr.querySelectorAll('input, select, textarea')).filter(isW);
    ctrls.forEach(function(el, fi) {
        var cell = el.closest('td');
        var ci = cell ? tds.indexOf(cell) : -1;
        var label = (ci >= 0 && headerLabels[ci]) ? headerLabels[ci] : (el.getAttribute('placeholder') || el.getAttribute('aria-label') || el.name || '');
        out.fields.push({ idx: fi, label: String(label), max: String(el.getAttribute('max') || el.getAttribute('maxlength') || '') });
    });
}
return JSON.stringify(out);
})();
"""

    /** Types the values into the SELECTED row only; refuses if the selection moved since the scan. */
    fun applyJs(planJson: String): String = "(function() {\n" + COMMON + """
var plan = JSON.parse(""" + JSONObject.quote(planJson) + """);
if (selIdx < 0 || selIdx !== plan.expectedRow) {
    return JSON.stringify({ ok: false, error: 'selection changed' });
}
function setVal(el, value) {
    try {
        var v = String(value);
        if (el.tagName === 'SELECT') {
            var matched = false;
            Array.from(el.options).forEach(function(o) {
                if (!matched && ((o.value || '').trim().toLowerCase() === v.toLowerCase() || (o.text || '').trim().toLowerCase() === v.toLowerCase())) {
                    el.value = o.value; matched = true;
                }
            });
            if (!matched) return false;
        } else {
            var maxAttr = parseFloat(el.getAttribute('max'));
            var num = parseFloat(v);
            if (el.type === 'number' || el.getAttribute('max')) {
                if (!isNaN(maxAttr) && !isNaN(num) && num > maxAttr) return false;
            }
            var proto = Object.getPrototypeOf(el);
            var desc = Object.getOwnPropertyDescriptor(proto, 'value');
            if (desc && desc.set) { desc.set.call(el, v); } else { el.value = v; }
        }
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
        el.dispatchEvent(new Event('blur', { bubbles: true }));
        return true;
    } catch (e) { return false; }
}
var trSel = dataTrs[selIdx];
var ctrls = Array.from(trSel.querySelectorAll('input, select, textarea')).filter(isW);
var filled = 0, skipped = 0;
(plan.writes || []).forEach(function(w) {
    var el = ctrls[w.fieldIdx];
    if (el && setVal(el, w.value)) filled++; else skipped++;
});
trSel.style.outline = '3px solid #16a34a';
return JSON.stringify({ ok: true, filled: filled, skipped: skipped });
})();
"""
}
