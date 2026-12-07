const assert=require('node:assert/strict');
const {orderedMessageSelection}=require('../msgflow-app/src/main/resources/static/assets/discussion-selection.js');
const messages=[{messageId:'newest'},{messageId:'middle'},{messageId:'oldest'}];
assert.deepEqual(orderedMessageSelection(messages,new Set(['newest','oldest'])),['oldest','newest']);
assert.deepEqual(orderedMessageSelection(messages,new Set(['oldest','newest'])),['oldest','newest']);
assert.throws(()=>orderedMessageSelection(messages,new Set(['missing'])));
console.log('PASS: discussion selection follows displayed timeline');
