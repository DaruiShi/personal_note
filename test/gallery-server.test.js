'use strict';
/* Gallery notes on the server: creation + exact mirror, ordering, the
 * Android write guard, validation, conflicts, history, trash/share,
 * session features, and /api/gallery/suggest against a mock LLM. */

const test = require('node:test');
const assert = require('node:assert/strict');
const fsp = require('node:fs/promises');
const http = require('node:http');
const os = require('node:os');
const path = require('node:path');
const gl = require('../lib/gallery');
const { startServer, register, req } = require('./helpers');

function card(content, extra = {}) {
  return { content, ...extra };
}

test('create: ids, palette colours, exact markdown mirror', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gcreate');
    const r = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'Reading list',
      kind: 'gallery',
      content: 'client content that must be ignored',
      gallery: { items: [
        card('First card body.', { title: 'Kept title', tags: ['books'], color: 'teal' }),
        card('Second card body and more.'),
        card('Third 卡片内容。', { title: '第三张', tags: ['a', 'b'] }),
      ] },
      tags: [], pinned: false,
    });
    assert.equal(r.status, 201);
    const note = r.data.note;
    assert.equal(note.kind, 'gallery');
    assert.match(note.gallery.items[0].id, /^[0-9a-f-]{36}$/);
    assert.ok(gl.PALETTE.includes(note.gallery.items[1].color)); // colour assigned
    // the mirror is the exact contract — assert the whole string
    assert.equal(note.content, [
      '## Kept title',
      '',
      'First card body.',
      '',
      'Tags: books',
      '',
      '---',
      '',
      '## Second card body and more',
      '',
      'Second card body and more.',
      '',
      '---',
      '',
      '## 第三张',
      '',
      'Third 卡片内容。',
      '',
      'Tags: a, b',
    ].join('\n'));
    // GET includes kind + gallery
    const one = await req(server.base, cookie, 'GET', `/api/notes/${note.id}`);
    assert.equal(one.data.note.gallery.items.length, 3);
  } finally {
    await server.stop();
  }
});

test('reorder: PUTting a different array order is the new order', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gorder');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'g', kind: 'gallery',
      gallery: { items: [card('one', { title: 'A' }), card('two', { title: 'B' }), card('three', { title: 'C' })] },
      tags: [], pinned: false,
    });
    const moved = [note.gallery.items[2], note.gallery.items[0], note.gallery.items[1]];
    const put = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'g', kind: 'gallery', rev: note.rev, gallery: { items: moved }, tags: [], pinned: false,
    });
    assert.equal(put.status, 200);
    const after = await req(server.base, cookie, 'GET', `/api/notes/${note.id}`);
    assert.deepEqual(after.data.note.gallery.items.map((c) => c.title), ['C', 'A', 'B']);
    // mirror follows the order
    assert.ok(after.data.note.content.indexOf('## C') < after.data.note.content.indexOf('## A'));
  } finally {
    await server.stop();
  }
});

test('PUT without gallery -> 409 code gallery (Android guard), nothing changes', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gguard');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'guarded', kind: 'gallery',
      gallery: { items: [card('kept card', { title: 'Kept' })] },
      tags: [], pinned: false,
    });
    const r = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'guarded', content: '## Kept\n\noverwritten mirror', tags: [], pinned: false, rev: note.rev,
    });
    assert.equal(r.status, 409);
    assert.equal(r.data.code, 'gallery');
    assert.equal(r.data.error, 'This gallery note can only be edited in the web app');
    const after = await req(server.base, cookie, 'GET', `/api/notes/${note.id}`);
    assert.equal(after.data.note.content, '## Kept\n\nkept card');
    assert.equal(after.data.note.rev, note.rev);
    // no history entry was written
    const h = await req(server.base, cookie, 'GET', `/api/notes/${note.id}/history`);
    assert.equal(h.data.revisions.length, 0);
  } finally {
    await server.stop();
  }
});

test('validation: empty content, too many items, unknown colour, tags pipeline', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gvalid');
    const mk = (gallery) => req(server.base, cookie, 'POST', '/api/notes', {
      title: 'v', kind: 'gallery', gallery, tags: [], pinned: false,
    });
    let r = await mk({ items: [card('ok', { title: 'x' }), card('   ')] });
    assert.equal(r.status, 400);
    assert.equal(r.data.code, 'invalid_item_content');
    assert.equal(r.data.index, 1);

    r = await mk({ items: Array.from({ length: gl.MAX_ITEMS + 1 }, (_, i) => card(`c${i}`)) });
    assert.equal(r.status, 400);
    assert.equal(r.data.code, 'too_many_items');

    r = await mk({ items: [card('body', { title: 'ok', color: 'hotpink', tags: '#A, b, a, , #c' })] });
    assert.equal(r.status, 201);
    const c = r.data.note.gallery.items[0];
    assert.ok(gl.PALETTE.includes(c.color)); // unknown colour replaced
    assert.deepEqual(c.tags, ['A', 'b', 'c']); // # stripped, deduped, empties dropped

    // empty title fills from content (fallbackTitle)
    r = await mk({ items: [card('The quick brown fox jumps over the lazy dog again and again.')] });
    assert.equal(r.data.note.gallery.items[0].title, 'The quick brown fox jumps over the lazy dog…');
  } finally {
    await server.stop();
  }
});

test('rev conflict on a gallery note -> 409, items unchanged', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gconf');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'c', kind: 'gallery', gallery: { items: [card('one', { title: 'A' })] }, tags: [], pinned: false,
    });
    const r = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'c', kind: 'gallery', rev: note.rev + 9,
      gallery: { items: [card('one', { title: 'A' }), card('two')] },
      tags: [], pinned: false,
    });
    assert.equal(r.status, 409);
    assert.equal(r.data.code, 'conflict');
    const after = await req(server.base, cookie, 'GET', `/api/notes/${note.id}`);
    assert.equal(after.data.note.gallery.items.length, 1);
  } finally {
    await server.stop();
  }
});

test('history: entries carry noteKind gallery; restore brings back items', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'ghist');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'h', kind: 'gallery', gallery: { items: [card('one', { title: 'A' })] }, tags: [], pinned: false,
    });
    const second = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'h', kind: 'gallery', rev: note.rev,
      gallery: { items: [card('one', { title: 'A' }), card('two', { title: 'B' })] },
      tags: [], pinned: false,
    });
    assert.equal(second.status, 200);
    const h = await req(server.base, cookie, 'GET', `/api/notes/${note.id}/history/${note.rev}`);
    assert.equal(h.data.revision.noteKind, 'gallery');
    assert.equal(h.data.revision.gallery.items.length, 1);
    const restore = await req(server.base, cookie, 'POST',
      `/api/notes/${note.id}/history/${note.rev}/restore`, { rev: second.data.note.rev });
    assert.equal(restore.status, 200);
    assert.equal(restore.data.note.gallery.items.length, 1);
    assert.equal(restore.data.note.content, '## A\n\none');
    assert.equal(restore.data.note.kind, 'gallery');
  } finally {
    await server.stop();
  }
});

test('trash + restore + share work through the mirror', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gshare');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'shared gallery', kind: 'gallery',
      gallery: { items: [card('body one', { title: '公开卡片' }), card('body two', { title: 'Second' })] },
      tags: [], pinned: false,
    });
    const sh = await req(server.base, cookie, 'POST', `/api/notes/${note.id}/share`);
    const pub = await fetch(`${server.base}/api/share/${sh.data.share.token}`);
    const pubData = await pub.json();
    assert.equal(pub.status, 200);
    assert.ok(pubData.content.includes('## 公开卡片'), 'share content has the card title');
    assert.ok(pubData.content.includes('## Second'));
    await req(server.base, cookie, 'DELETE', `/api/notes/${note.id}`);
    const gone = await fetch(`${server.base}/api/share/${sh.data.share.token}`);
    assert.equal(gone.status, 404);
    const back = await req(server.base, cookie, 'POST', `/api/notes/${note.id}/restore`);
    assert.equal(back.status, 200);
    assert.equal(back.data.note.gallery.items.length, 2);
  } finally {
    await server.stop();
  }
});

test('session advertises gallery features', async () => {
  const server = await startServer();
  try {
    const s = await req(server.base, '', 'GET', '/api/session');
    assert.equal(s.data.features.gallery, true);
    assert.equal(s.data.features.gallerySuggest, false); // no config in tests by default
  } finally {
    await server.stop();
  }
});

/* --------------------------------------------------- suggest + mock LLM */

async function withMockLlm(handler, t) {
  const mock = http.createServer(handler);
  await new Promise((r) => mock.listen(0, '127.0.0.1', r));
  const port = mock.address().port;
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'g-cfg-'));
  const cfgFile = path.join(dir, 'config.json');
  await fsp.writeFile(cfgFile, JSON.stringify({
    llm: {
      enabled: true,
      baseUrl: `http://127.0.0.1:${port}`,
      model: 'MiniMax-M3.1-Flash',
      apiKey: 'test-key-do-not-log',
      timeoutMs: 800,
      maxInputChars: 50,
      maxItemsPerRequest: 200,
      requestsPerHourPerUser: 30,
      suggestPerHourPerUser: 2,
    },
  }));
  try {
    await t(cfgFile);
  } finally {
    mock.close();
  }
}

function minimaxBody(content) {
  return JSON.stringify({ choices: [{ message: { content } }], usage: {}, base_resp: { status_code: 0, status_msg: 'ok' } });
}

test('suggest: 503 unconfigured; mock happy path cleans and returns; body carries only the card content', async () => {
  const bare = await startServer();
  try {
    const cookie = await register(bare.base, 'gsug1');
    const r = await req(bare.base, cookie, 'POST', '/api/gallery/suggest', { content: 'x' });
    assert.equal(r.status, 503);
    assert.equal(r.data.code, 'llm_not_configured');
  } finally {
    await bare.stop();
  }

  let captured = null; // the upstream request our client sent
  await withMockLlm((rq, rs) => {
    let raw = '';
    rq.on('data', (c) => { raw += c; });
    rq.on('end', () => {
      captured = { auth: rq.headers.authorization || '', body: JSON.parse(raw) };
      rs.writeHead(200, { 'Content-Type': 'application/json' });
      rs.end(minimaxBody('```json\n{"title":"\\"卡片的一个标题.\\"","tags":["#Work","work","想法","Notes","tips","more","extra"]}\n```'));
    });
  }, async (cfgFile) => {
    const server = await startServer({ env: { CONFIG_FILE: cfgFile } });
    try {
      const cookie = await register(server.base, 'gsug2');
      const r = await req(server.base, cookie, 'POST', '/api/gallery/suggest', {
        content: '卡片正文内容 only this', need: { title: true, tags: true }, maxTags: 5,
      });
      assert.equal(r.status, 200);
      assert.equal(r.data.model, 'MiniMax-M3.1-Flash');
      // quotes stripped, trailing period stripped, tags: # stripped, deduped
      // case-insensitively, capped at maxTags 5
      assert.equal(r.data.title, '卡片的一个标题');
      assert.deepEqual(r.data.tags, ['work', '想法', 'notes', 'tips', 'more']);
      // the upstream request carried ONLY the card content and Bearer auth
      assert.match(captured.auth, /^Bearer test-key-do-not-log$/);
      const msgs = captured.body.messages;
      assert.equal(msgs.length, 2);
      assert.equal(msgs[1].role, 'user');
      assert.equal(msgs[1].content, '卡片正文内容 only this');
      assert.equal(captured.body.thinking, undefined); // never sent unconfigured
      // the response carries no key
      assert.equal(JSON.stringify(r.data).includes('test-key'), false);
    } finally {
      await server.stop();
    }
  });
});

test('suggest: unparsable -> 502, oversized -> 413, empty -> 400, rate limit -> 429, need filters', async () => {
  let mode = 'ok';
  await withMockLlm((rq, rs) => {
    let raw = '';
    rq.on('data', (c) => { raw += c; });
    rq.on('end', () => {
      if (mode === 'ok') {
        rs.writeHead(200, { 'Content-Type': 'application/json' });
        rs.end(minimaxBody('{"title":"Fine title","tags":["a","b"]}'));
      } else if (mode === 'unparsable') {
        rs.writeHead(200, { 'Content-Type': 'application/json' });
        rs.end(minimaxBody('Sure! Here is a title: something.'));
      }
    });
  }, async (cfgFile) => {
    const server = await startServer({ env: { CONFIG_FILE: cfgFile } });
    try {
      const cookie = await register(server.base, 'gsug3');

      let r = await req(server.base, cookie, 'POST', '/api/gallery/suggest', { content: 'abc' });
      assert.equal(r.status, 200);
      assert.equal(r.data.title, 'Fine title');

      // need: tags only -> no title in response
      r = await req(server.base, cookie, 'POST', '/api/gallery/suggest', { content: 'abc', need: { title: false } });
      assert.equal(r.status, 200);
      assert.equal('title' in r.data, false);
      assert.deepEqual(r.data.tags, ['a', 'b']);

      mode = 'unparsable';
      const cUnparsable = await register(server.base, 'gsug5'); // fresh budget: the calls above spent gsug3's
      r = await req(server.base, cUnparsable, 'POST', '/api/gallery/suggest', { content: 'abc' });
      assert.equal(r.status, 502);
      assert.equal(r.data.code, 'llm_unparsable');
      mode = 'ok';

      // body validation (fresh budget — the rate gate runs before it)
      const cVal = await register(server.base, 'gsug6');
      r = await req(server.base, cVal, 'POST', '/api/gallery/suggest', { content: '   ' });
      assert.equal(r.status, 400);
      assert.equal(r.data.code, 'empty_content');
      r = await req(server.base, cVal, 'POST', '/api/gallery/suggest', { content: 'x'.repeat(4001) });
      assert.equal(r.status, 413);
      assert.equal(r.data.code, 'content_too_large');

      // the budget is 2/hour: two ok calls above were the fresh user's;
      // wait — need-only counts too. Use a second user for the rate check.
      const c2 = await register(server.base, 'gsug4');
      await req(server.base, c2, 'POST', '/api/gallery/suggest', { content: 'one' });
      await req(server.base, c2, 'POST', '/api/gallery/suggest', { content: 'two' });
      r = await req(server.base, c2, 'POST', '/api/gallery/suggest', { content: 'three' });
      assert.equal(r.status, 429);
      assert.equal(r.data.code, 'too_many_requests');
      assert.ok(r.data.retryAfter >= 1);
    } finally {
      await server.stop();
    }
  });
});

test('lib/gallery unit: normalizeGallery order, fallbackTitle, nextColor determinism', () => {
  const seq = [0, 0, 0];
  let i = 0;
  const rand = (n) => { const v = [0, 1, 0][i++ % 3] % Math.max(n, 1); return v; };
  const r = gl.normalizeGallery({
    items: [
      card('Body one.', { title: '  Kept  ', tags: '#A, a, b', color: 'rose' }),
      card('Second body'), // no title, no colour
      card('第三卡片，没有句号。', { color: 'rose' }),
      'junk', null,
    ],
  }, { rand });
  assert.ok(r.ok);
  assert.equal(r.items.length, 3); // junk skipped silently
  assert.equal(r.items[0].title, 'Kept');
  assert.deepEqual(r.items[0].tags, ['A', 'b']);
  assert.equal(r.items[1].title, 'Second body'); // short content = whole title, no ellipsis
  assert.notEqual(r.items[1].color, 'rose'); // least-used colour
  assert.equal(r.items[2].color, 'rose'); // now least-used again after one rose
  // mirror exactness
  assert.equal(gl.galleryToMarkdown(r.items), r.markdown);
  // fallbackTitle edge
  assert.equal(gl.fallbackTitle('Hi'), 'Hi');
  assert.equal(gl.fallbackTitle('x'.repeat(100)), Array.from('x'.repeat(100)).slice(0, 24).join('') + '…');
});

test('progress: validated on cards, mirrored as a Progress: NN% line', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gprog');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'g', kind: 'gallery',
      gallery: { items: [
        card('Tracked', { progress: 60, tags: ['x'] }),
        card('Bad value', { progress: 'lots' }),
        card('None'),
      ] },
      tags: [], pinned: false,
    });
    const items = note.gallery.items;
    assert.equal(items[0].progress, 60);
    assert.equal(items[1].progress, null); // junk -> not tracked
    assert.equal(items[2].progress, null);
    assert.equal(note.content, [
      '## Tracked\n\nTracked\n\nProgress: 60%\n\nTags: x',
      '## Bad value\n\nBad value',
      '## None\n\nNone',
    ].join('\n\n---\n\n'));
  } finally {
    await server.stop();
  }
});

test('lib/gallery unit: clampProgress accepts whole 0-100 only', () => {
  assert.equal(gl.clampProgress(0), 0);
  assert.equal(gl.clampProgress(100), 100);
  assert.equal(gl.clampProgress(7), 7);
  assert.equal(gl.clampProgress(-3), null);
  assert.equal(gl.clampProgress(101), null);
  assert.equal(gl.clampProgress(33.3), null);
  assert.equal(gl.clampProgress(true), null);
  assert.equal(gl.clampProgress(null), null);
  assert.equal(gl.clampProgress(undefined), null);
});

/* ------------------------------------------------------------- statuses */

test('statuses: defined on the note, assigned to cards, mirrored', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gstat');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'board', kind: 'gallery',
      gallery: {
        statuses: [
          { id: 's-todo', label: '  To  do ', color: 'slate' },   // label collapses/trim, id kept
          { id: 's-doing', label: 'Doing', color: 'not-a-colour' }, // junk colour -> least-used
          { label: 'Done' },                                        // missing id -> generated
          { label: 'to DO' },                                       // duplicate label dropped
          'junk', { noLabel: true },                                // skipped silently
        ],
        items: [
          card('First body.', { title: 'A', statusId: 's-doing' }),
          card('Second body.', { title: 'B', statusId: 's-unknown' }), // dangling -> null
          card('Third body.', { title: 'C' }),
        ],
      },
      tags: [], pinned: false,
    });
    assert.equal(note.gallery.statuses.length, 3);
    assert.deepEqual(note.gallery.statuses[0], { id: 's-todo', label: 'To do', color: 'slate' });
    assert.equal(note.gallery.statuses[1].label, 'Doing');
    assert.ok(gl.PALETTE.includes(note.gallery.statuses[1].color));
    assert.match(note.gallery.statuses[2].id, /^[\w:-]+$/); // generated, well-shaped
    assert.deepEqual(note.gallery.items.map((c) => c.statusId), ['s-doing', null, null]);
    // the mirror is the exact contract — Status line only on assigned cards
    assert.ok(note.content.includes('## A\n\nFirst body.\n\nStatus: Doing'), note.content);
    assert.ok(note.content.includes('## B\n\nSecond body.\n'));
    assert.ok(!note.content.includes('Status: To do'));

    // rename + reassign through a PUT that carries statuses explicitly
    const put = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'board', kind: 'gallery', rev: note.rev,
      gallery: {
        statuses: note.gallery.statuses.map((s) => s.id === 's-doing' ? { ...s, label: 'In progress' } : s),
        items: [
          { ...note.gallery.items[0], statusId: 's-todo' },
          note.gallery.items[1],
          note.gallery.items[2],
        ],
      },
      tags: [], pinned: false,
    });
    assert.equal(put.status, 200);
    assert.equal(put.data.note.gallery.statuses[1].label, 'In progress');
    assert.equal(put.data.note.gallery.items[0].statusId, 's-todo');
    assert.ok(put.data.note.content.includes('Status: To do'));
    assert.ok(!put.data.note.content.includes('Status: Doing'));
  } finally {
    await server.stop();
  }
});

test('statuses: a gallery write without statuses keeps the definitions (legacy client)', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gkeep');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'keep', kind: 'gallery',
      gallery: {
        statuses: [{ id: 's-1', label: 'Reading', color: 'sky' }],
        items: [card('body', { title: 'K', statusId: 's-1' })],
      },
      tags: [], pinned: false,
    });
    // exactly what an older client sends: items only, no statuses field
    const put = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'keep', kind: 'gallery', rev: note.rev,
      gallery: { items: [{ ...note.gallery.items[0], statusId: 's-1' }] },
      tags: [], pinned: false,
    });
    assert.equal(put.status, 200);
    assert.deepEqual(put.data.note.gallery.statuses, [{ id: 's-1', label: 'Reading', color: 'sky' }]);
    assert.equal(put.data.note.gallery.items[0].statusId, 's-1');
    assert.ok(put.data.note.content.includes('Status: Reading'));
    // an EXPLICIT empty list clears definitions and unassigns cards
    const clear = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'keep', kind: 'gallery', rev: put.data.note.rev,
      gallery: { statuses: [], items: put.data.note.gallery.items },
      tags: [], pinned: false,
    });
    assert.equal(clear.status, 200);
    assert.deepEqual(clear.data.note.gallery.statuses, []);
    assert.equal(clear.data.note.gallery.items[0].statusId, null);
    assert.ok(!clear.data.note.content.includes('Status:'));
  } finally {
    await server.stop();
  }
});

test('statuses: history snapshots and restore bring definitions back', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gshist');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'hs', kind: 'gallery',
      gallery: {
        statuses: [{ id: 's-1', label: 'New', color: 'lime' }],
        items: [card('one', { title: 'A', statusId: 's-1' })],
      },
      tags: [], pinned: false,
    });
    const second = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'hs', kind: 'gallery', rev: note.rev,
      gallery: { statuses: [], items: [card('one', { title: 'A' }), card('two', { title: 'B' })] },
      tags: [], pinned: false,
    });
    assert.equal(second.status, 200);
    // revision `note.rev` snapshots the state BEFORE the clear
    const h = await req(server.base, cookie, 'GET', `/api/notes/${note.id}/history/${note.rev}`);
    assert.deepEqual(h.data.revision.gallery.statuses, [{ id: 's-1', label: 'New', color: 'lime' }]);
    const restore = await req(server.base, cookie, 'POST',
      `/api/notes/${note.id}/history/${note.rev}/restore`, { rev: second.data.note.rev });
    assert.equal(restore.status, 200);
    assert.deepEqual(restore.data.note.gallery.statuses, [{ id: 's-1', label: 'New', color: 'lime' }]);
    assert.equal(restore.data.note.gallery.items[0].statusId, 's-1');
    assert.equal(restore.data.note.content, '## A\n\none\n\nStatus: New');
  } finally {
    await server.stop();
  }
});

test('lib/gallery unit: normalizeStatuses caps, dedupes, regenerates junk ids', () => {
  let calls = 0;
  const rand = (n) => calls++ % Math.max(n, 1);
  const r = gl.normalizeStatuses([
    { id: 'keep-me', label: ' One ', color: 'rose' },
    { label: 'one' },                       // duplicate label (case-insensitive)
    { label: 'Two' },                       // colour assigned from rand
    { id: 'bad id!', label: 'Three' },      // junk id regenerated
    null, 42, { label: '' }, { label: '   ' },
  ], { rand });
  assert.equal(r.length, 3);
  assert.deepEqual(r.map((s) => s.label), ['One', 'Two', 'Three']);
  assert.equal(r[0].id, 'keep-me');
  assert.equal(r[0].color, 'rose');
  assert.ok(gl.PALETTE.includes(r[1].color));
  assert.notEqual(r[2].id, 'bad id!');
  assert.match(r[2].id, /^[\w:-]+$/);
  // cap at MAX_STATUSES
  const many = gl.normalizeStatuses(Array.from({ length: 20 }, (_, i) => ({ label: `S${i}` })));
  assert.equal(many.length, gl.MAX_STATUSES);
  // deep-clean of label whitespace
  assert.deepEqual(gl.normalizeStatuses([{ label: 'a\n\n  b' }])[0].label, 'a b');
});

test('statuses: definition order survives saves and reordering', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gsorder');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'order', kind: 'gallery',
      gallery: {
        statuses: [
          { id: 's-a', label: 'A', color: 'teal' },
          { id: 's-b', label: 'B', color: 'rose' },
          { id: 's-c', label: 'C', color: 'amber' },
        ],
        items: [card('body', { title: 'K', statusId: 's-c' })],
      },
      tags: [], pinned: false,
    });
    assert.deepEqual(note.gallery.statuses.map((s) => s.id), ['s-a', 's-b', 's-c']);
    // reverse the order; card assignments are unaffected
    const put = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'order', kind: 'gallery', rev: note.rev,
      gallery: {
        statuses: [...note.gallery.statuses].reverse(),
        items: note.gallery.items,
      },
      tags: [], pinned: false,
    });
    assert.equal(put.status, 200);
    assert.deepEqual(put.data.note.gallery.statuses.map((s) => s.id), ['s-c', 's-b', 's-a']);
    assert.equal(put.data.note.gallery.items[0].statusId, 's-c');
    const after = await req(server.base, cookie, 'GET', `/api/notes/${note.id}`);
    assert.deepEqual(after.data.note.gallery.statuses.map((s) => s.label), ['C', 'B', 'A']);
  } finally {
    await server.stop();
  }
});

/* ------------------------------------------------------------ priorities */

test('priorities: defined on the note, assigned to cards, mirrored', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gprio');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'board', kind: 'gallery',
      gallery: {
        statuses: [{ id: 's-1', label: 'Doing', color: 'sky' }],
        priorities: [
          { id: 'p-high', label: 'High', color: 'rose' },
          { label: '  low  ' },                     // trimmed, id generated, colour least-used
          { label: 'HIGH' },                        // duplicate label dropped
          'junk', { label: '' },                    // skipped silently
        ],
        items: [
          card('One.', { title: 'A', statusId: 's-1', priorityId: 'p-high' }),
          card('Two.', { title: 'B', priorityId: 'p-unknown' }), // dangling -> null
        ],
      },
      tags: [], pinned: false,
    });
    assert.equal(note.gallery.priorities.length, 2);
    assert.deepEqual(note.gallery.priorities[0], { id: 'p-high', label: 'High', color: 'rose' });
    assert.equal(note.gallery.priorities[1].label, 'low');
    assert.match(note.gallery.priorities[1].id, /^[\w:-]+$/);
    assert.deepEqual(note.gallery.items.map((c) => c.priorityId), ['p-high', null]);
    // the mirror: Priority line precedes Status on the same card
    assert.ok(note.content.includes('## A\n\nOne.\n\nPriority: High\n\nStatus: Doing'), note.content);
    assert.ok(!note.content.includes('## B\n\nTwo.\n\nPriority'));

    // a write WITHOUT priorities keeps the definitions; with [] clears
    const keep = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'board', kind: 'gallery', rev: note.rev,
      gallery: { items: [{ ...note.gallery.items[0], priorityId: 'p-high' }] },
      tags: [], pinned: false,
    });
    assert.equal(keep.status, 200);
    assert.equal(keep.data.note.gallery.priorities.length, 2);
    assert.equal(keep.data.note.gallery.items[0].priorityId, 'p-high');
    const clear = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'board', kind: 'gallery', rev: keep.data.note.rev,
      gallery: { priorities: [], items: keep.data.note.gallery.items },
      tags: [], pinned: false,
    });
    assert.equal(clear.status, 200);
    assert.deepEqual(clear.data.note.gallery.priorities, []);
    assert.equal(clear.data.note.gallery.items[0].priorityId, null);
    assert.ok(!clear.data.note.content.includes('Priority:'));
  } finally {
    await server.stop();
  }
});

test('priorities: history snapshots and restore bring definitions back', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gphist');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'hp', kind: 'gallery',
      gallery: {
        priorities: [{ id: 'p-1', label: 'High', color: 'rose' }],
        items: [card('one', { title: 'A', priorityId: 'p-1' })],
      },
      tags: [], pinned: false,
    });
    const second = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'hp', kind: 'gallery', rev: note.rev,
      gallery: { priorities: [], items: [card('one', { title: 'A' })] },
      tags: [], pinned: false,
    });
    assert.equal(second.status, 200);
    const h = await req(server.base, cookie, 'GET', `/api/notes/${note.id}/history/${note.rev}`);
    assert.deepEqual(h.data.revision.gallery.priorities, [{ id: 'p-1', label: 'High', color: 'rose' }]);
    const restore = await req(server.base, cookie, 'POST',
      `/api/notes/${note.id}/history/${note.rev}/restore`, { rev: second.data.note.rev });
    assert.equal(restore.status, 200);
    assert.deepEqual(restore.data.note.gallery.priorities, [{ id: 'p-1', label: 'High', color: 'rose' }]);
    assert.equal(restore.data.note.gallery.items[0].priorityId, 'p-1');
    assert.equal(restore.data.note.content, '## A\n\none\n\nPriority: High');
  } finally {
    await server.stop();
  }
});

test('lib/gallery unit: normalizePriorities matches normalizeStatuses rules', () => {
  const r = gl.normalizePriorities([
    { id: 'p-keep', label: ' High ', color: 'rose' },
    { label: 'high' },
    { label: 'Low' },
    null, { label: '  ' },
  ], { rand: () => 0 });
  assert.equal(r.length, 2);
  assert.deepEqual(r.map((p) => p.label), ['High', 'Low']);
  assert.equal(r[0].id, 'p-keep');
  assert.equal(r[0].color, 'rose');
  // independent of statuses
  const both = gl.normalizeGallery({
    statuses: [{ id: 's-1', label: 'S' }],
    priorities: [{ id: 'p-1', label: 'P' }],
    items: [],
  });
  assert.deepEqual(both.statuses.map((s) => s.id), ['s-1']);
  assert.deepEqual(both.priorities.map((p) => p.id), ['p-1']);
});

/* ---------------------------------------------------------- departments */

test('departments: defined on the note, assigned to cards, mirrored', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gdept');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'board', kind: 'gallery',
      gallery: {
        statuses: [{ id: 's-1', label: 'Doing', color: 'sky' }],
        priorities: [{ id: 'p-1', label: 'High', color: 'rose' }],
        departments: [
          { id: 'd-design', label: 'Design', color: 'violet' },
          { label: '  ops  ' },                 // trimmed, id generated
          { label: 'OPS' },                     // duplicate dropped
          42, { label: '' },                    // skipped silently
        ],
        items: [
          card('One.', { title: 'A', statusId: 's-1', priorityId: 'p-1', departmentId: 'd-design' }),
          card('Two.', { title: 'B', departmentId: 'd-junk' }), // dangling -> null
        ],
      },
      tags: [], pinned: false,
    });
    assert.equal(note.gallery.departments.length, 2);
    assert.deepEqual(note.gallery.departments[0], { id: 'd-design', label: 'Design', color: 'violet' });
    assert.equal(note.gallery.departments[1].label, 'ops');
    assert.deepEqual(note.gallery.items.map((c) => c.departmentId), ['d-design', null]);
    // mirror: Priority, Status, Department in order on the same card
    assert.ok(note.content.includes(
      '## A\n\nOne.\n\nPriority: High\n\nStatus: Doing\n\nDepartment: Design'), note.content);
    assert.ok(!note.content.includes('## B\n\nTwo.\n\nDepartment'));

    // a write WITHOUT departments keeps them; [] clears
    const keep = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'board', kind: 'gallery', rev: note.rev,
      gallery: { items: [{ ...note.gallery.items[0], departmentId: 'd-design' }] },
      tags: [], pinned: false,
    });
    assert.equal(keep.status, 200);
    assert.equal(keep.data.note.gallery.departments.length, 2);
    assert.equal(keep.data.note.gallery.items[0].departmentId, 'd-design');
    const clear = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'board', kind: 'gallery', rev: keep.data.note.rev,
      gallery: { departments: [], items: keep.data.note.gallery.items },
      tags: [], pinned: false,
    });
    assert.equal(clear.status, 200);
    assert.deepEqual(clear.data.note.gallery.departments, []);
    assert.equal(clear.data.note.gallery.items[0].departmentId, null);
    assert.ok(!clear.data.note.content.includes('Department:'));
  } finally {
    await server.stop();
  }
});

test('departments: history snapshots and restore bring definitions back', async () => {
  const server = await startServer();
  try {
    const cookie = await register(server.base, 'gdhist');
    const { data: { note } } = await req(server.base, cookie, 'POST', '/api/notes', {
      title: 'hd', kind: 'gallery',
      gallery: {
        departments: [{ id: 'd-1', label: 'Design', color: 'teal' }],
        items: [card('one', { title: 'A', departmentId: 'd-1' })],
      },
      tags: [], pinned: false,
    });
    const second = await req(server.base, cookie, 'PUT', `/api/notes/${note.id}`, {
      title: 'hd', kind: 'gallery', rev: note.rev,
      gallery: { departments: [], items: [card('one', { title: 'A' })] },
      tags: [], pinned: false,
    });
    assert.equal(second.status, 200);
    const h = await req(server.base, cookie, 'GET', `/api/notes/${note.id}/history/${note.rev}`);
    assert.deepEqual(h.data.revision.gallery.departments, [{ id: 'd-1', label: 'Design', color: 'teal' }]);
    const restore = await req(server.base, cookie, 'POST',
      `/api/notes/${note.id}/history/${note.rev}/restore`, { rev: second.data.note.rev });
    assert.equal(restore.status, 200);
    assert.deepEqual(restore.data.note.gallery.departments, [{ id: 'd-1', label: 'Design', color: 'teal' }]);
    assert.equal(restore.data.note.gallery.items[0].departmentId, 'd-1');
    assert.equal(restore.data.note.content, '## A\n\none\n\nDepartment: Design');
  } finally {
    await server.stop();
  }
});

test('lib/gallery unit: normalizeDepartments matches normalizeStatuses rules', () => {
  const r = gl.normalizeDepartments([
    { id: 'd-keep', label: ' Design ', color: 'violet' },
    { label: 'design' },
    { label: 'Ops' },
    null, { label: '  ' },
  ], { rand: () => 0 });
  assert.equal(r.length, 2);
  assert.deepEqual(r.map((d) => d.label), ['Design', 'Ops']);
  assert.equal(r[0].id, 'd-keep');
  assert.equal(r[0].color, 'violet');
  // all three definition lists coexist independently
  const all = gl.normalizeGallery({
    statuses: [{ id: 's-1', label: 'S' }],
    priorities: [{ id: 'p-1', label: 'P' }],
    departments: [{ id: 'd-1', label: 'D' }],
    items: [],
  });
  assert.deepEqual(all.statuses.map((s) => s.id), ['s-1']);
  assert.deepEqual(all.priorities.map((p) => p.id), ['p-1']);
  assert.deepEqual(all.departments.map((d) => d.id), ['d-1']);
});
