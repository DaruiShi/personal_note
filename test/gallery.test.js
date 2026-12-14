'use strict';
/* NotesGallery — the browser pure module from public/gallery.js, plus
 * parity tests against the server copy in lib/gallery.js. */

const test = require('node:test');
const assert = require('node:assert/strict');
const G = require('../public/gallery');
const serverGallery = require('../lib/gallery');

test('parity: PALETTE identical to the server copy', () => {
  assert.deepEqual(G.PALETTE, serverGallery.PALETTE);
  assert.equal(G.PALETTE.length, 12);
});

test('parity: fallbackTitle agrees on a sample table', () => {
  const samples = [
    'Simple ASCII sentence. And another one that follows it.',
    'One sentence with no terminator at all',
    '中文内容没有任何句号也没有空格这是一段很长很长的文字用来验证按字符截断的行为是否完全一致而且还要更长一些',
    'Emoji start 🎉 party time 🥳 with more text after the emoji so it truncates',
    'word ',                       // trims to empty-ish
    '',
    'A single verylongwordwithoutanyspacesatallthatkeepsgoingandgoingandgoingandgoing on and on',
    'Trailing punctuation...?!',
    'Mixed 中文 and english words in one sentence.',
    '2026-10-31 meeting notes',
  ];
  for (const s of samples) {
    assert.strictEqual(
      G.fallbackTitle(s),
      serverGallery.fallbackTitle(s),
      `fallbackTitle disagrees on: ${JSON.stringify(s.slice(0, 40))}`,
    );
  }
  // and both honor maxWords
  assert.strictEqual(G.fallbackTitle('a b c d e f g h i j k', 3), serverGallery.fallbackTitle('a b c d e f g h i j k', 3));
});

test('fallbackTitle: sentence, word cap, ellipsis rules', () => {
  assert.equal(G.fallbackTitle('First sentence here. Second.'), 'First sentence here…');
  assert.equal(G.fallbackTitle('Exactly two words'), 'Exactly two words');
  assert.equal(G.fallbackTitle('one two three four five six seven eight nine ten'), 'one two three four five six seven eight nine…');
  assert.equal(G.fallbackTitle(''), 'Untitled card');
  assert.equal(G.fallbackTitle(null), 'Untitled card');
});

test('previewText: word-boundary cut, CJK, surrogate pairs, no cut', () => {
  assert.equal(G.previewText('short text'), 'short text');
  const words = Array.from({ length: 60 }, (_, i) => `word${i}`).join(' ');
  const p = G.previewText(words, 40);
  assert.ok(p.length < words.length);
  assert.ok(p.endsWith('…'));
  assert.ok(!p.slice(0, -1).endsWith(' '), 'does not end mid-word');
  assert.ok(p.split(' ').every((w) => words.includes(w.replace('…', '')) || w === '…' || words.includes(w)), 'only whole words');
  // CJK: character-budgeted cut
  const cjk = '字'.repeat(300);
  const cp = G.previewText(cjk, 50);
  assert.equal(Array.from(cp).length, 51); // 50 chars + ellipsis
  // surrogate pair never split: 90 emoji, cut at 40 chars → 40 emoji + …
  const emoji = '🎉'.repeat(90);
  const ep = G.previewText(emoji, 40);
  assert.equal(Array.from(ep).length, 41);
  assert.ok(ep.endsWith('🎉…') || ep.endsWith('…'));
});

test('normalizeTags: strings, arrays, dedupe, cap, #, CJK comma', () => {
  assert.deepEqual(G.normalizeTags('#Work, ideas,, work'), ['Work', 'ideas']);
  assert.deepEqual(G.normalizeTags('a b a B'), ['a', 'b']);
  assert.deepEqual(G.normalizeTags(['x', '#Y', ' x ', '']), ['x', 'Y']);
  assert.deepEqual(G.normalizeTags('唯一，标签，唯一'), ['唯一', '标签']);
  const many = Array.from({ length: 20 }, (_, i) => `t${i}`);
  assert.equal(G.normalizeTags(many).length, 10);
  const long = G.normalizeTags(['x'.repeat(50)]);
  assert.equal(long[0].length, 32);
  assert.deepEqual(G.normalizeTags(null), []);
  assert.deepEqual(G.normalizeTags('   '), []);
});

test('newCard: defaults, normalization, palette guard', () => {
  const c = G.newCard({ title: '  T  ', content: ' body ', tags: '#a, b', color: 'nope' });
  assert.equal(c.title, 'T');
  assert.equal(c.content, 'body');
  assert.deepEqual(c.tags, ['a', 'b']);
  assert.ok(G.isPaletteKey(c.color));
  assert.notEqual(c.id, G.newCard({}).id);
  const fixed = G.newCard({ color: 'teal', id: 'kept' });
  assert.equal(fixed.color, 'teal');
  assert.equal(fixed.id, 'kept');
});

test('updateCard / removeCard are immutable', () => {
  const a = G.newCard({ title: 'a', id: 'a' });
  const b = G.newCard({ title: 'b', id: 'b' });
  const items = [a, b];
  const updated = G.updateCard(items, 'a', { title: 'A!' });
  assert.equal(updated[0].title, 'A!');
  assert.equal(items[0].title, 'a');
  assert.ok(updated[0].updatedAt >= a.updatedAt);
  assert.deepEqual(G.removeCard(items, 'a').map((c) => c.id), ['b']);
});

test('reorder to start, end, same index; clamped', () => {
  const items = [1, 2, 3, 4].map((n) => G.newCard({ title: `c${n}`, id: `c${n}` }));
  const ids = (l) => l.map((c) => c.id);
  assert.deepEqual(ids(G.reorder(items, 'c3', 0)), ['c3', 'c1', 'c2', 'c4']);
  assert.deepEqual(ids(G.reorder(items, 'c1', 3)), ['c2', 'c3', 'c4', 'c1']);
  assert.deepEqual(ids(G.reorder(items, 'c2', 1)), ['c1', 'c2', 'c3', 'c4']); // same place
  assert.deepEqual(ids(G.reorder(items, 'c2', 99)), ['c1', 'c3', 'c4', 'c2']); // clamped
  assert.deepEqual(ids(G.reorder(items, 'zz', 0)), ['c1', 'c2', 'c3', 'c4']); // unknown id: no-op
});

test('moveBy: both directions and clamping', () => {
  const items = [1, 2, 3].map((n) => G.newCard({ title: `c${n}`, id: `c${n}` }));
  const ids = (l) => l.map((c) => c.id);
  assert.deepEqual(ids(G.moveBy(items, 'c1', 1)), ['c2', 'c1', 'c3']);
  assert.deepEqual(ids(G.moveBy(items, 'c3', -2)), ['c3', 'c1', 'c2']);
  assert.deepEqual(ids(G.moveBy(items, 'c1', -5)), ['c1', 'c2', 'c3']); // clamp at start
  assert.deepEqual(ids(G.moveBy(items, 'c3', 5)), ['c1', 'c2', 'c3']); // clamp at end
  assert.deepEqual(ids(G.moveBy(items, 'c2', 0)), ['c1', 'c2', 'c3']); // no-op
});

test('applySuggestion fills only empty requested fields', () => {
  const typed = G.newCard({ title: 'User typed', content: 'x', id: 'c1' });
  const empty = G.newCard({ content: 'x', id: 'c2' });
  let items = [typed, empty];
  items = G.applySuggestion(items, 'c1', { title: 'AI title', tags: ['ai'] });
  assert.equal(items[0].title, 'User typed'); // never overwritten
  assert.deepEqual(items[0].tags, ['ai']);   // tags were empty → filled
  items = G.applySuggestion(items, 'c2', { title: 'AI title', tags: ['ai', 'ai', 'notes'] });
  assert.equal(items[1].title, 'AI title');
  // empty suggestion values fill nothing
  const untouched = G.applySuggestion(items, 'c2', { title: '', tags: [] });
  assert.equal(untouched[1].updatedAt, items[1].updatedAt);
});

test('summary counts cards, distinct tags and colours', () => {
  const s = G.summary([
    G.newCard({ title: 'a', tags: ['x', 'y'], color: 'amber' }),
    G.newCard({ title: 'b', tags: ['X', 'z'], color: 'amber' }),
    G.newCard({ title: 'c', color: 'teal' }),
  ]);
  assert.deepEqual(s, { total: 3, tagCount: 3, colors: 2 });
  assert.deepEqual(G.summary([]), { total: 0, tagCount: 0, colors: 0 });
});

test('isPaletteKey', () => {
  assert.equal(G.isPaletteKey('teal'), true);
  assert.equal(G.isPaletteKey('#ff0000'), false);
  assert.equal(G.isPaletteKey('Teal'), false); // keys are lowercase
  assert.equal(G.isPaletteKey(undefined), false);
});

/* ------------------------------------------------------ progress */

test('parity: clampProgress agrees with the server copy', () => {
  for (const v of [0, 1, 50, 100, -1, 101, 40.5, '40', null, undefined, NaN, Infinity]) {
    assert.strictEqual(G.clampProgress(v), serverGallery.clampProgress(v), `clampProgress(${v}) disagrees`);
  }
});

test('setProgress: clamped, immutable, clears with null; 0 stays tracked', () => {
  const a = G.newCard({ title: 'a', id: 'a' });
  const b = G.newCard({ title: 'b', id: 'b' });
  let items = G.setProgress([a, b], 'a', 45);
  assert.equal(items[0].progress, 45);
  assert.equal(a.progress, null);        // original untouched
  assert.equal(items[1].progress, null); // sibling untouched
  assert.ok(items[0].updatedAt >= a.updatedAt);
  items = G.setProgress(items, 'a', 250);
  assert.equal(items[0].progress, null); // out of range clears
  items = G.setProgress(items, 'a', 0);
  assert.equal(items[0].progress, 0);    // 0 is a valid tracked value
});

test('newCard keeps a valid progress and drops junk', () => {
  assert.equal(G.newCard({ content: 'x', progress: 30 }).progress, 30);
  assert.equal(G.newCard({ content: 'x', progress: 101 }).progress, null);
  assert.equal(G.newCard({ content: 'x', progress: 'half' }).progress, null);
  assert.equal(G.newCard({ content: 'x' }).progress, null);
});

/* ------------------------------------------------------------- statuses */

test('parity: nextColor + normalizeStatuses agree with the server copies', () => {
  // nextColor is fully determined by rand — compare on a colour soup; each
  // side gets its own identically-seeded rand
  const mkRand = (seed) => {
    let i = 0;
    return (n) => seed[i++ % seed.length] % Math.max(n, 1);
  };
  for (const seed of [[0, 0], [1, 2], [3, 1], [7, 5]]) {
    const list = [
      { color: 'amber' }, { color: 'teal' }, { color: 'amber' }, {}, { color: 'nope' },
    ];
    assert.equal(G.nextColor(list.slice(), mkRand(seed)), serverGallery.nextColor(list.slice(), mkRand(seed)));
  }
  // normalizeStatuses: labels/dedupe/order/kept ids are deterministic; only
  // regenerated ids and rand colours differ, so compare those fields only
  const sample = [
    { id: 's-1', label: '  In   progress ', color: 'sky' },
    { label: 'in PROGRESS' },              // dup dropped
    { id: 'bad id', label: 'Done' },       // junk id regenerated both sides
    { label: '' }, null, { label: 'Todo', color: 'slate' },
  ];
  const a = G.normalizeStatuses(sample, { rand: () => 0 });
  const b = serverGallery.normalizeStatuses(sample, { rand: () => 0 });
  assert.deepEqual(a.map((s) => [s.label, s.color, s.id === 's-1']), b.map((s) => [s.label, s.color, s.id === 's-1']));
  assert.deepEqual(a.map((s) => s.label), ['In progress', 'Done', 'Todo']);
  assert.equal(a[0].id, 's-1');
  assert.equal(a[0].color, 'sky');
  assert.notEqual(a[1].id, 'bad id');
});

test('newStatus / updateStatus / removeStatus / statusOf', () => {
  const existing = [G.newStatus({ label: 'A', color: 'amber' })];
  const s = G.newStatus({ label: '  B  x  ' }, existing);
  assert.equal(s.label, 'B x');
  assert.ok(G.isPaletteKey(s.color));
  assert.notEqual(s.color, 'amber'); // least-used among the rest, randomly picked
  assert.match(s.id, /^s:/);
  // explicit colour wins
  const teal = G.newStatus({ label: 'T', color: 'teal' }, existing);
  assert.equal(teal.color, 'teal');
  // rename trims and caps; empty keeps the old label
  let list = G.updateStatus(existing, existing[0].id, { label: '  Renamed  ' });
  assert.equal(list[0].label, 'Renamed');
  list = G.updateStatus(list, list[0].id, { label: '   ' });
  assert.equal(list[0].label, 'Renamed');
  // junk colour ignored
  list = G.updateStatus(list, list[0].id, { color: 'nope' });
  assert.equal(list[0].color, 'amber');
  // immutable
  assert.equal(existing[0].label, 'A');
  // removeStatus + statusOf
  list = G.removeStatus(list, list[0].id);
  assert.deepEqual(list, []);
  assert.equal(G.statusOf(existing, existing[0].id), existing[0]);
  assert.equal(G.statusOf([], 'x'), null);
});

test('setCardStatus validates against the list; detachStatus clears matching cards', () => {
  const st = [{ id: 's-1', label: 'A', color: 'teal' }, { id: 's-2', label: 'B', color: 'rose' }];
  const cards = [G.newCard({ content: 'x', id: 'c1' }), G.newCard({ content: 'y', id: 'c2' })];
  let items = G.setCardStatus(cards, st, 'c1', 's-2');
  assert.equal(items[0].statusId, 's-2');
  assert.equal(items[1].statusId, null);
  assert.equal(cards[0].statusId, null); // original untouched
  // unknown status id clears
  items = G.setCardStatus(items, st, 'c1', 's-nope');
  assert.equal(items[0].statusId, null);
  // null clears
  items = G.setCardStatus(items, st, 'c1', 's-1');
  items = G.setCardStatus(items, st, 'c1', null);
  assert.equal(items[0].statusId, null);
  // detach wipes only the matching status, bumping updatedAt
  const both = [
    { ...G.newCard({ content: 'x', id: 'c1' }), statusId: 's-1' },
    { ...G.newCard({ content: 'y', id: 'c2' }), statusId: 's-2' },
  ];
  const detached = G.detachStatus(both, 's-1');
  assert.equal(detached[0].statusId, null);
  assert.equal(detached[1].statusId, 's-2');
  assert.equal(both[0].statusId, 's-1');
});

test('newCard keeps a statusId string, nulls junk', () => {
  assert.equal(G.newCard({ content: 'x', statusId: 's-1' }).statusId, 's-1');
  assert.equal(G.newCard({ content: 'x', statusId: 7 }).statusId, null);
  assert.equal(G.newCard({ content: 'x' }).statusId, null);
});

/* ----------------------------------------------------------- priorities */

test('setCardPriority / detachPriority are immutable and validate ids', () => {
  const pr = [{ id: 'p-1', label: 'High', color: 'rose' }, { id: 'p-2', label: 'Low', color: 'teal' }];
  const cards = [G.newCard({ content: 'x', id: 'c1' }), G.newCard({ content: 'y', id: 'c2' })];
  let items = G.setCardPriority(cards, pr, 'c1', 'p-1');
  assert.equal(items[0].priorityId, 'p-1');
  assert.equal(cards[0].priorityId, null); // original untouched
  items = G.setCardPriority(items, pr, 'c1', 'p-junk');
  assert.equal(items[0].priorityId, null); // unknown clears
  items = G.setCardPriority(items, pr, 'c1', 'p-2');
  const detached = G.detachPriority(items, 'p-2');
  assert.equal(detached[0].priorityId, null);
  assert.equal(detached[1].priorityId, null);
  assert.equal(items[0].priorityId, 'p-2'); // original untouched
  // statuses and priorities are independent on the same card
  const st = [{ id: 's-1', label: 'Doing', color: 'sky' }];
  let both = G.setCardStatus(cards, st, 'c1', 's-1');
  both = G.setCardPriority(both, pr, 'c1', 'p-1');
  assert.equal(both[0].statusId, 's-1');
  assert.equal(both[0].priorityId, 'p-1');
});

test('newCard keeps a priorityId string, nulls junk; parity of normalizePriorities', () => {
  assert.equal(G.newCard({ content: 'x', priorityId: 'p-1' }).priorityId, 'p-1');
  assert.equal(G.newCard({ content: 'x', priorityId: 5 }).priorityId, null);
  assert.equal(G.newCard({ content: 'x' }).priorityId, null);
  const sample = [
    { id: 'p-1', label: ' High ', color: 'rose' },
    { label: 'high' },
    { label: 'Low' },
  ];
  const a = G.normalizePriorities(sample, { rand: () => 0 });
  const b = serverGallery.normalizePriorities(sample, { rand: () => 0 });
  // regenerated ids differ by design (browser s: ids vs server UUIDs) —
  // compare the deterministic fields
  assert.deepEqual(a.map((p) => [p.label, p.color]), b.map((p) => [p.label, p.color]));
  assert.deepEqual(a.map((p) => p.id === 'p-1'), b.map((p) => p.id === 'p-1'));
});

/* --------------------------------------------------------- departments */

test('setCardDepartment / detachDepartment are immutable and validate ids', () => {
  const dep = [{ id: 'd-1', label: 'Design', color: 'violet' }, { id: 'd-2', label: 'Ops', color: 'teal' }];
  const cards = [G.newCard({ content: 'x', id: 'c1' }), G.newCard({ content: 'y', id: 'c2' })];
  let items = G.setCardDepartment(cards, dep, 'c1', 'd-1');
  assert.equal(items[0].departmentId, 'd-1');
  assert.equal(cards[0].departmentId, null); // original untouched
  items = G.setCardDepartment(items, dep, 'c1', 'd-junk');
  assert.equal(items[0].departmentId, null); // unknown clears
  items = G.setCardDepartment(items, dep, 'c1', 'd-2');
  const detached = G.detachDepartment(items, 'd-2');
  assert.equal(detached[0].departmentId, null);
  assert.equal(cards[0].departmentId, null); // original untouched
  // all three label kinds coexist independently on one card
  const st = [{ id: 's-1', label: 'Doing', color: 'sky' }];
  const pr = [{ id: 'p-1', label: 'High', color: 'rose' }];
  let all = G.setCardStatus(cards, st, 'c1', 's-1');
  all = G.setCardPriority(all, pr, 'c1', 'p-1');
  all = G.setCardDepartment(all, dep, 'c1', 'd-1');
  assert.equal(all[0].statusId, 's-1');
  assert.equal(all[0].priorityId, 'p-1');
  assert.equal(all[0].departmentId, 'd-1');
});

test('newCard keeps a departmentId string, nulls junk; parity of normalizeDepartments', () => {
  assert.equal(G.newCard({ content: 'x', departmentId: 'd-1' }).departmentId, 'd-1');
  assert.equal(G.newCard({ content: 'x', departmentId: true }).departmentId, null);
  assert.equal(G.newCard({ content: 'x' }).departmentId, null);
  const sample = [
    { id: 'd-1', label: ' Design ', color: 'violet' },
    { label: 'design' },
    { label: 'Ops' },
  ];
  const a = G.normalizeDepartments(sample, { rand: () => 0 });
  const b = serverGallery.normalizeDepartments(sample, { rand: () => 0 });
  // regenerated ids differ by design — compare the deterministic fields
  assert.deepEqual(a.map((d) => [d.label, d.color]), b.map((d) => [d.label, d.color]));
  assert.deepEqual(a.map((d) => d.id === 'd-1'), b.map((d) => d.id === 'd-1'));
});
