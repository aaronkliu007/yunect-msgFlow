((root, factory) => {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else { const exports = factory(); root.createProjectPicker = exports.createProjectPicker; root.confirmDraftDiscard = exports.confirmDraftDiscard; }
})(typeof globalThis === 'object' ? globalThis : this, () => {
  'use strict';
  function createProjectPicker({ select, status, more, createElement, load, onLogin = () => {} }) {
    let generation = 0, cursor = null, busy = false, failed = false, count = 0, seen = new Set(), cursors = new Set();
    function clear() {
      const placeholder = createElement('option'); placeholder.value = ''; placeholder.textContent = '请选择项目';
      select.replaceChildren(placeholder); select.value = ''; select.title = ''; select.disabled = true;
      cursor = null; count = 0; seen = new Set(); cursors = new Set(); more.hidden = true; more.disabled = false;
    }
    function reset() { generation++; busy = false; failed = false; clear(); status.textContent = ''; }
    async function page() {
      if (busy) return;
      const current = generation, requested = cursor; busy = true; more.disabled = true; status.textContent = '正在加载项目…';
      try {
        const result = await load(requested);
        if (current !== generation) return;
        if (!result || !Array.isArray(result.items) || result.items.length > 20 ||
            !(result.nextCursor === null || typeof result.nextCursor === 'string' && result.nextCursor.length > 0 && result.nextCursor.length <= 512) ||
            result.nextCursor !== null && (result.nextCursor === requested || cursors.has(result.nextCursor))) throw new Error('invalid page');
        const nextSeen = new Set(seen);
        for (const item of result.items) {
          if (!item || typeof item.id !== 'string' || !item.id || typeof item.name !== 'string' || !item.name || nextSeen.has(item.id)) throw new Error('invalid project');
          nextSeen.add(item.id);
        }
        for (const item of result.items) {
          const option = createElement('option'); option.value = item.id; option.textContent = item.name; option.title = item.name; select.append(option); count++;
        }
        seen = nextSeen; if (requested !== null) cursors.add(requested); cursor = result.nextCursor;
        select.disabled = count === 0; more.hidden = cursor === null; more.textContent = '加载更多'; failed = false;
        status.textContent = count ? '' : cursor ? '本页没有可选项目，可继续加载更多。' : '暂无可创建工作项的项目。';
      } catch (error) {
        if (current !== generation) return;
        clear(); failed = true; more.hidden = false; more.textContent = '重新加载';
        status.textContent = error.status === 403 ? '无法获取项目，请检查 DevFlow 连接和权限。' : '项目暂不可用，请稍后重试。';
        if (error.login) onLogin(error);
      } finally { if (current === generation) { busy = false; more.disabled = false; } }
    }
    function start() { reset(); return page(); }
    function next() { if (failed) return start(); if (cursor !== null) return page(); }
    select.addEventListener('change', () => { const selected = Array.from(select.children).find(option => option.value === select.value); select.title = select.value && selected ? selected.textContent : ''; });
    reset();
    return { start, next, reset };
  }
  function confirmDraftDiscard(visible, current, original, confirm) {
    return !visible || current === original || confirm('草稿已有修改，继续将丢弃这些修改。是否继续？');
  }
  return { createProjectPicker, confirmDraftDiscard };
});
