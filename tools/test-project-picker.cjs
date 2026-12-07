const { test } = require('node:test');
const assert = require('node:assert/strict');
const { createProjectPicker, confirmDraftDiscard } = require('../msgflow-app/src/main/resources/static/assets/project-picker.js');

function fixture(load) {
  const select = { children: [], value: '', title: '', disabled: false, listeners: {}, addEventListener(name, fn) { this.listeners[name] = fn; }, replaceChildren(...items) { this.children = items; this.value = items[0]?.value || ''; }, append(item) { this.children.push(item); } };
  const status = { textContent: '' }, more = { disabled: false, hidden: false };
  const picker = createProjectPicker({ select, status, more, createElement: () => ({ value: '', textContent: '', title: '' }), load });
  return { select, status, more, picker };
}

test('keeps loading available through empty pages and safely displays names', async () => {
  const calls = [];
  const view = fixture(async cursor => { calls.push(cursor); return cursor === null ? { items: [], nextCursor: 'next' } : { items: [{ id: 'p', name: '<研发>' }], nextCursor: null }; });
  await view.picker.start();
  assert.equal(view.more.hidden, false);
  assert.match(view.status.textContent, /更多/);
  await view.picker.next();
  assert.deepEqual(calls, [null, 'next']);
  assert.equal(view.select.children[1].textContent, '<研发>');
  assert.equal(view.select.children[1].title, '<研发>');
  view.select.value = 'p'; view.select.listeners.change();
  assert.equal(view.select.title, '<研发>');
  view.picker.reset(); assert.equal(view.select.title, '');
  assert.equal(view.more.hidden, true);
});

test('clears stale choices on errors and ignores a late response after closing', async () => {
  let resolve;
  const view = fixture(() => new Promise(done => { resolve = done; }));
  const pending = view.picker.start();
  view.picker.reset();
  resolve({ items: [{ id: 'old', name: '旧项目' }], nextCursor: null });
  await pending;
  assert.equal(view.select.children.length, 1);
  assert.equal(view.select.disabled, true);
  assert.equal(view.more.hidden, true);
  const failed = fixture(async () => { const e = new Error('forbidden'); e.status = 403; throw e; });
  await failed.picker.start();
  assert.equal(failed.select.disabled, true);
  assert.match(failed.status.textContent, /连接|权限/);
  assert.equal(failed.more.hidden, false);
});

test('requires confirmation before discarding an edited draft', () => {
  let calls = 0; const deny = () => { calls++; return false; };
  assert.equal(confirmDraftDiscard(false, 'edited', 'original', deny), true);
  assert.equal(confirmDraftDiscard(true, 'original', 'original', deny), true);
  assert.equal(confirmDraftDiscard(true, 'edited', 'original', deny), false);
  assert.equal(calls, 1);
  assert.equal(confirmDraftDiscard(true, 'edited', 'original', () => true), true);
});
