const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

test('loading earlier messages keeps the boundary when a refresh finishes first', async () => {
  const source = fs.readFileSync(path.join(__dirname, '../msgflow-app/src/main/resources/static/assets/desktop.js'), 'utf8');
  const start = source.indexOf('  let historyEpoch=');
  const end = source.indexOf('  async function loadNewer()', start);
  assert.ok(start >= 0 && end > start, 'desktop history functions are available');
  const message = n => ({ messageId: String(n), senderSubjectId: 'alice', createdAt: `time${n}`, content: `message ${n}` });
  const state = { conversation: 'room', generation: 1, items: Array.from({length: 50}, (_, i) => message(100 - i)), selected: new Set(), browsingHistory: false, hasOlder: true, hasNewer: false };
  let releaseOlder;
  const older = new Promise(resolve => { releaseOlder = resolve; });
  const box = { scrollHeight: 100, clientHeight: 100, scrollTop: 0 };
  const draft = { classList: { contains: () => true } };
  const ctx = {
    state, encodeURIComponent, Set,
    $: id => id === 'messages' ? box : draft,
    api: url => url.includes('beforeTime=') ? older : Promise.resolve(Array.from({length: 50}, (_, i) => message(101 - i))),
    captureMessagePosition: () => null, restoreMessagePosition: () => {}, drawMessages: () => {},
    selectedLabel: () => {}, clearDraft: () => {}, markCurrentRead: () => {}, notice: () => {},
    handleConversationFailure: error => { throw error; }, show: () => {},
  };
  vm.createContext(ctx);
  vm.runInContext(source.slice(start, end) + '\nthis.loadOlder=loadOlder; this.refreshMessages=refreshMessages;', ctx);
  const loading = ctx.loadOlder();
  await ctx.refreshMessages();
  releaseOlder([message(50), message(49)]);
  await loading;
  assert.deepEqual(Array.from(state.items, x => x.messageId).slice(-4), ['52', '51', '50', '49']);
  assert.equal(state.browsingHistory, true);
});
