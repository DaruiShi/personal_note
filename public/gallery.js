/* NotesGallery — pure browser logic for gallery notes: the colour palette,
 * card CRUD and reordering (immutable), tag normalisation, text previews,
 * and the deterministic fallback title. UMD like public/links.js: sets
 * window.NotesGallery and, when module exists, module.exports for
 * node:test. No DOM access, no imports; PALETTE and fallbackTitle must
 * stay byte-compatible with lib/gallery.js (there is a parity test).
 */
(function (root, factory) {
  'use strict';
  const api = factory();
  if (typeof module === 'object' && module.exports) module.exports = api;
  root.NotesGallery = api;
})(typeof self !== 'undefined' ? self : globalThis, function () {
  'use strict';

  const PALETTE = [
    'amber', 'rose', 'violet', 'indigo', 'sky', 'teal',
    'emerald', 'lime', 'orange', 'fuchsia', 'slate', 'sand',
  ];
  const PALETTE_SET = new Set(PALETTE);

  const isPaletteKey = (k) => PALETTE_SET.has(k);

  const MAX_STATUSES = 12;
  const MAX_STATUS_LEN = 32;
  const MAX_PRIORITIES = 12;
  const MAX_PRIORITY_LEN = 32;
  const MAX_DEPARTMENTS = 12;
  const MAX_DEPARTMENT_LEN = 32;
  const STATUS_ID_RE = /^[\w:-]+$/;

  /**
   * The palette key used least among `list` (statuses, cards), with `rand`
   * breaking ties — byte-compatible with lib/gallery.js (parity test).
   */
  function nextColor(list, rand = (n) => Math.floor(Math.random() * n)) {
    const counts = new Map(PALETTE.map((k) => [k, 0]));
    for (const it of list || []) {
      if (counts.has(it.color)) counts.set(it.color, counts.get(it.color) + 1);
    }
    let min = Infinity;
    for (const n of counts.values()) if (n < min) min = n;
    const least = PALETTE.filter((k) => counts.get(k) === min);
    return least[rand(least.length)];
  }

  /**
   * Normalise a status list — same rules as lib/gallery.js (parity-tested):
   * skip junk entries and empty labels, collapse whitespace, cap labels,
   * drop duplicate labels case-insensitively, keep well-shaped unique ids,
   * regenerate the rest, palette colours or least-used.
   */
  function normalizeStatuses(raw, opts = {}) {
    const rand = opts.rand || ((n) => Math.floor(Math.random() * n));
    const list = Array.isArray(raw) ? raw : (raw && Array.isArray(raw.statuses) ? raw.statuses : []);
    const out = [];
    const seenIds = new Set();
    const seenLabels = new Set();
    for (const s of list) {
      if (out.length >= MAX_STATUSES) break;
      if (!s || typeof s !== 'object' || typeof s.label !== 'string') continue;
      const label = s.label.replace(/\s+/g, ' ').trim().slice(0, MAX_STATUS_LEN);
      if (!label) continue;
      const key = label.toLowerCase();
      if (seenLabels.has(key)) continue;
      seenLabels.add(key);
      let id = (typeof s.id === 'string' && s.id.length >= 1 && s.id.length <= 64 &&
        STATUS_ID_RE.test(s.id) && !seenIds.has(s.id)) ? s.id : null;
      if (!id) id = 's:' + (++tmpSeq).toString(36) + Math.random().toString(36).slice(2, 8);
      seenIds.add(id);
      const color = isPaletteKey(s.color) ? s.color : nextColor(out, rand);
      out.push({ id, label, color });
    }
    return out;
  }

  /** Priority definitions — identical rules to normalizeStatuses. */
  function normalizePriorities(raw, opts = {}) {
    return normalizeStatuses(raw, opts);
  }

  /** Department definitions — identical rules to normalizeStatuses. */
  function normalizeDepartments(raw, opts = {}) {
    return normalizeStatuses(raw, opts);
  }

  /**
   * Deterministic title from content — byte-for-byte the same behaviour as
   * lib/gallery.js (parity-tested): first sentence, first maxWords words
   * (first 24 characters when the sentence has no spaces), an ellipsis only
   * when something was cut, never empty.
   */
  function fallbackTitle(content, maxWords = 9) {
    const s = String(content == null ? '' : content).replace(/\s+/g, ' ').trim();
    if (!s) return 'Untitled card';
    const sm = s.match(/^[^.。!?！？]*[.。!?！？]?/);
    const sentence = (sm && sm[0]) || s;
    const cutSentence = sentence.length < s.length;
    const stripTail = (t) => t.replace(/[.。!?！？…、,，;；:\s]+$/, '').trim();
    if (!sentence.includes(' ')) {
      // no whitespace: CJK-style, count characters (surrogate-safe)
      const chars = Array.from(sentence);
      const cut = cutSentence || chars.length > 24;
      const t = stripTail(chars.slice(0, 24).join(''));
      if (!t) return 'Untitled card';
      return cut ? t + '…' : t;
    }
    const words = sentence.split(' ');
    const cut = cutSentence || words.length > maxWords;
    const t = stripTail(words.slice(0, maxWords).join(' '));
    if (!t) return 'Untitled card';
    return cut ? t + '…' : t;
  }

  /**
   * One-line preview: whitespace collapsed, cut on a word boundary when one
   * sits in the last ~40% of the budget, ellipsis only when truncated, and
   * never inside a surrogate pair (characters are counted, not UTF-16
   * units).
   */
  function previewText(content, maxChars = 180) {
    const s = String(content == null ? '' : content).replace(/\s+/g, ' ').trim();
    if (!s) return '';
    const chars = Array.from(s);
    if (chars.length <= maxChars) return s;
    let cut = chars.slice(0, maxChars).join('');
    const lastSpace = cut.lastIndexOf(' ');
    if (lastSpace > maxChars * 0.6) cut = cut.slice(0, lastSpace);
    return cut.replace(/[\s…]+$/, '') + '…';
  }

  const MAX_TAGS = 10;
  const MAX_TAG_LEN = 32;

  /** Array or comma/space/#-separated string -> clean tag array. */
  function normalizeTags(input) {
    const raw = Array.isArray(input)
      ? input.map((t) => t)
      : String(input == null ? '' : input).split(/[,，#\s]+/);
    const seen = new Set();
    const out = [];
    for (let t of raw) {
      if (typeof t !== 'string') continue;
      t = t.replace(/^#+/, '').trim().slice(0, MAX_TAG_LEN);
      if (!t) continue;
      const key = t.toLowerCase();
      if (seen.has(key)) continue;
      seen.add(key);
      out.push(t);
      if (out.length >= MAX_TAGS) break;
    }
    return out;
  }

  let tmpSeq = 0;

  /** New card with a temporary id (the server assigns a UUID on save). */
  function newCard({ title = '', content = '', tags = [], color, progress = null, statusId = null, priorityId = null, departmentId = null, now = Date.now(), id } = {}) {
    return {
      id: id || 'g:' + (++tmpSeq).toString(36) + Math.random().toString(36).slice(2, 8),
      title: String(title || '').trim(),
      content: String(content || '').trim(),
      tags: normalizeTags(tags),
      color: isPaletteKey(color) ? color : PALETTE[Math.floor(Math.random() * PALETTE.length)],
      progress: clampProgress(progress),
      statusId: typeof statusId === 'string' ? statusId : null,
      priorityId: typeof priorityId === 'string' ? priorityId : null,
      departmentId: typeof departmentId === 'string' ? departmentId : null,
      createdAt: now,
      updatedAt: now,
    };
  }

  /** Optional 0-100 whole percent, else null — same rule as the server. */
  function clampProgress(v) {
    return (Number.isInteger(v) && v >= 0 && v <= 100) ? v : null;
  }

  /** Set one card's progress (null or 0-100; clamped); returns a new array. */
  function setProgress(items, id, progress) {
    return updateCard(items, id, { progress: clampProgress(progress) });
  }

  /* ------------------------------------------------------------ statuses */

  /**
   * New status with a temporary id (well-shaped, so the server keeps it on
   * save). Label is whitespace-collapsed/trimmed/capped; colour defaults to
   * the palette key used least among `statuses`.
   */
  function newStatus({ label = '', color } = {}, statuses = []) {
    return {
      id: 's:' + (++tmpSeq).toString(36) + Math.random().toString(36).slice(2, 8),
      label: String(label).replace(/\s+/g, ' ').trim().slice(0, MAX_STATUS_LEN),
      color: isPaletteKey(color) ? color : nextColor(statuses),
    };
  }

  /** The status definition a card's statusId points at, or null. */
  function statusOf(statuses, statusId) {
    return (statuses || []).find((s) => s.id === statusId) || null;
  }

  /**
   * Patch one status; returns a new array. Labels are collapsed/trimmed/
   * capped (an empty result keeps the old label); colours must be palette
   * keys.
   */
  function updateStatus(statuses, id, patch) {
    return (statuses || []).map((s) => {
      if (s.id !== id) return s;
      const next = { ...s };
      if (patch.label != null) {
        const label = String(patch.label).replace(/\s+/g, ' ').trim().slice(0, MAX_STATUS_LEN);
        if (label) next.label = label;
      }
      if ('color' in patch && isPaletteKey(patch.color)) next.color = patch.color;
      return next;
    });
  }

  /** Drop one status; returns a new array (cards keep a dangling statusId
   *  until detachStatus / the server's normalisation clears it). */
  function removeStatus(statuses, id) {
    return (statuses || []).filter((s) => s.id !== id);
  }

  /** Clear one status from every card that had it; returns a new array. */
  function detachStatus(items, statusId) {
    return (items || []).map((c) =>
      c.statusId === statusId ? { ...c, statusId: null, updatedAt: Date.now() } : c);
  }

  /** Assign a status to one card; an unknown statusId clears it. New array. */
  function setCardStatus(items, statuses, id, statusId) {
    return updateCard(items, id, { statusId: statusOf(statuses, statusId) ? statusId : null });
  }

  /** Assign a priority to one card; an unknown priorityId clears it. */
  function setCardPriority(items, priorities, id, priorityId) {
    return updateCard(items, id, { priorityId: statusOf(priorities, priorityId) ? priorityId : null });
  }

  /** Clear one priority from every card that had it; returns a new array. */
  function detachPriority(items, priorityId) {
    return (items || []).map((c) =>
      c.priorityId === priorityId ? { ...c, priorityId: null, updatedAt: Date.now() } : c);
  }

  /** Assign a department to one card; an unknown departmentId clears it. */
  function setCardDepartment(items, departments, id, departmentId) {
    return updateCard(items, id, { departmentId: statusOf(departments, departmentId) ? departmentId : null });
  }

  /** Clear one department from every card that had it; returns a new array. */
  function detachDepartment(items, departmentId) {
    return (items || []).map((c) =>
      c.departmentId === departmentId ? { ...c, departmentId: null, updatedAt: Date.now() } : c);
  }

  /** Patch one card (bumping updatedAt); returns a new array. */
  function updateCard(items, id, patch) {
    return (items || []).map((c) =>
      c.id === id ? { ...c, ...patch, updatedAt: Date.now() } : c);
  }

  function removeCard(items, id) {
    return (items || []).filter((c) => c.id !== id);
  }

  /** Move one card to an index (clamped); returns a new array. */
  function reorder(items, fromId, toIndex) {
    const list = [...(items || [])];
    const from = list.findIndex((c) => c.id === fromId);
    if (from < 0) return list;
    list.splice(from, 1);
    const to = Math.max(0, Math.min(Math.trunc(toIndex) || 0, list.length));
    list.splice(to, 0, items[from]);
    return list;
  }

  /** Keyboard/button path: move a card delta positions (clamped). */
  function moveBy(items, id, delta) {
    const list = items || [];
    const from = list.findIndex((c) => c.id === id);
    if (from < 0 || !delta) return list;
    return reorder(list, id, from + delta);
  }

  /**
   * Merge an AI suggestion into a card: only fields that were requested and
   * are still empty are filled — a title the user typed is never
   * overwritten.
   */
  function applySuggestion(items, id, { title, tags } = {}) {
    return (items || []).map((c) => {
      if (c.id !== id) return c;
      const patch = {};
      if (title && !c.title.trim()) patch.title = title;
      if (Array.isArray(tags) && tags.length && c.tags.length === 0) patch.tags = tags;
      if (!Object.keys(patch).length) return c;
      return { ...c, ...patch, updatedAt: Date.now() };
    });
  }

  /** { total, tagCount, colors } for the gallery toolbar. */
  function summary(items) {
    const list = items || [];
    const tags = new Set();
    const colors = new Set();
    for (const c of list) {
      colors.add(c.color);
      for (const t of c.tags || []) tags.add(t.toLowerCase());
    }
    return { total: list.length, tagCount: tags.size, colors: colors.size };
  }

  return {
    PALETTE, isPaletteKey, fallbackTitle, previewText, normalizeTags,
    MAX_STATUSES, MAX_STATUS_LEN, MAX_PRIORITIES, MAX_PRIORITY_LEN,
    MAX_DEPARTMENTS, MAX_DEPARTMENT_LEN,
    nextColor, normalizeStatuses, normalizePriorities, normalizeDepartments,
    newCard, updateCard, setProgress, clampProgress, removeCard, reorder, moveBy,
    newStatus, statusOf, updateStatus, removeStatus, detachStatus, setCardStatus,
    setCardPriority, detachPriority, setCardDepartment, detachDepartment,
    applySuggestion, summary,
  };
});
