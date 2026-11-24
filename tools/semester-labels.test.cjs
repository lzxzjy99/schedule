const assert = require('node:assert/strict');
const test = require('node:test');
const fs = require('node:fs');
const path = require('node:path');
const { JSDOM } = require('jsdom');
const script = fs.readFileSync(path.join(__dirname, '../school-browser/src/main/scripts/bit-semester-labels.js'), 'utf8');

function extract(html) {
  const dom = new JSDOM(html, { runScripts: 'outside-only' });
  dom.window.HTMLElement.prototype.getClientRects = function () { return [{ width: 100, height: 20 }]; };
  try { return JSON.parse(dom.window.eval(script)).labels; }
  finally { dom.window.close(); }
}

test('reads the selected term and headings without exposing other options, form inputs or body text', () => {
  const labels = extract('<h2>2026—2027学年第一学期</h2><select><option>2026-2027-2</option>' +
    '<option selected>2026-2027-1</option></select><input value="private-value"><p>body-text</p>');
  assert.deepEqual(labels, ['2026—2027学年第一学期', '2026-2027-1']);
});
test('ignores hidden selections and headings instead of treating them as the active term', () => {
  assert.deepEqual(extract('<select style="display:none"><option selected>2025-2026-1</option></select>' +
    '<h2 style="visibility:hidden">2026-2027-2</h2><h2>2026-2027-1</h2>'), ['2026-2027-1']);
});
test('bounds the number and length of returned labels', () => {
  const labels = extract('<h2>' + '字'.repeat(161) + '</h2>' + '<h2>2026-2027-1</h2>'.repeat(100));
  assert.ok(labels.length <= 40);
  assert.ok(labels.every(label => label.length <= 160));
});
