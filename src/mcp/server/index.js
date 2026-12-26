// Claude's connection to Quillwright. Talks only to the app on this computer (127.0.0.1).
const http = require('http'), fs = require('fs'), path = require('path'), { spawn } = require('child_process'), os = require('os');
const PORT = +(process.env.QUILLWRIGHT_PORT || 27114), HOME = process.env.QUILLWRIGHT_FOLDER || path.join(os.homedir(), 'Documents', 'Quillwright');
const S = (properties, required = []) => ({ type: 'object', properties, required, additionalProperties: false });
const book = { type: 'string', description: 'Book id from list_books' }, page = { type: 'integer', minimum: 1, description: 'Page number, starting at 1' }, note = { type: 'string', description: 'One short sentence for the writer saying why' };
const LAYOUT = ' Plain text only: the page is 14 lines of about 19 to 24 characters. A line containing only --- forces a new page.';
const TOOLS = [
  { name: 'list_books', description: 'List the books in the writer\'s Quillwright library, and which one is open. Optionally only those containing some text.', inputSchema: S({ search: { type: 'string' } }), annotations: { readOnlyHint: true } },
  { name: 'read_book', description: 'Read a book\'s pages exactly as they are stored, with line counts measured by Minecraft\'s own code. Formatting codes appear as § followed by a character.', inputSchema: S({ book, from_page: page, to_page: page }, ['book']), annotations: { readOnlyHint: true } },
  { name: 'see_pages', description: 'See up to 4 pages as a picture, drawn with Minecraft\'s font and line breaks. Lines past the 14th are red.', inputSchema: S({ book, page, count: { type: 'integer', minimum: 1, maximum: 4 } }, ['book', 'page']), annotations: { readOnlyHint: true } },
  { name: 'check_book', description: 'List problems: pages that run over, too many pages, characters the game cannot draw.', inputSchema: S({ book }, ['book']), annotations: { readOnlyHint: true } },
  { name: 'fit_text', description: 'Lay text out into book pages without saving anything, to see how many pages it takes and where the breaks fall.' + LAYOUT, inputSchema: S({ text: { type: 'string' } }, ['text']), annotations: { readOnlyHint: true } },
  { name: 'create_book', description: 'Create a new book in the library. Never changes an existing one.' + LAYOUT, inputSchema: S({ title: { type: 'string' }, author: { type: 'string' }, text: { type: 'string' } }, ['title', 'text']) },
  { name: 'suggest_edit', description: 'Suggest replacing one passage on a page. The writer accepts or rejects it in Quillwright; the book does not change until then.', inputSchema: S({ book, page, find: { type: 'string', description: 'Exact text on that page; must appear once' }, replace_with: { type: 'string' }, note }, ['book', 'page', 'find', 'replace_with']) },
  { name: 'suggest_rewrite', description: 'Suggest replacing whole pages with new text, laid out to fit. Waits for the writer to accept.' + LAYOUT, inputSchema: S({ book, from_page: page, to_page: page, text: { type: 'string' }, note }, ['book', 'from_page', 'to_page', 'text']) },
  { name: 'suggest_new_pages', description: 'Suggest adding new pages before a given page; later pages move along unchanged. Use the page count plus 1 to add at the end. Waits for the writer to accept.' + LAYOUT, inputSchema: S({ book, before_page: page, text: { type: 'string' }, note }, ['book', 'before_page', 'text']) },
  { name: 'list_styles', description: 'List every Unicode alphabet Minecraft can draw (with how much text fits a page) and the layouts available for create_styled_book.', inputSchema: S({}), annotations: { readOnlyHint: true } },
  { name: 'convert_lettering', description: 'Turn text into another alphabet from list_styles, or back with "plain". Returns the text; nothing is saved.', inputSchema: S({ text: { type: 'string' }, style: { type: 'string' } }, ['text', 'style']), annotations: { readOnlyHint: true } },
  { name: 'create_styled_book', description: 'Create a new book in one of the layouts from list_styles: cover, contents page with correct page numbers, chapter headings, lettering and dividers. Write plain text; lines starting with # are chapters, > marks a quote, --- forces a new page.', inputSchema: S({ layout: { type: 'string', description: 'The id of a layout, from list_styles' }, title: { type: 'string' }, author: { type: 'string' }, date: { type: 'string', description: 'In-game date, if there is one' }, text: { type: 'string' } }, ['layout', 'title', 'text']) },
];
const post = (op, body) => new Promise((ok, no) => {
  const d = Buffer.from(JSON.stringify({ from: 'claude', ...body }));
  const r = http.request({ host: '127.0.0.1', port: PORT, path: '/api/' + op, method: 'POST', headers: { 'X-Quillwright': '1', 'Content-Type': 'application/json', 'Content-Length': d.length } }, x => { const c = []; x.on('data', b => c.push(b)); x.on('end', () => { try { const j = JSON.parse(Buffer.concat(c).toString('utf8')); j.error ? no(new Error(j.error)) : ok(j); } catch { no(new Error('Quillwright gave an unexpected answer')); } }); });
  r.on('error', no); r.end(d);
});
function java() {
  if (process.env.QUILLWRIGHT_JAVA) return process.env.QUILLWRIGHT_JAVA; const root = path.join(process.env.APPDATA || '', 'ModrinthApp', 'meta', 'java_versions');
  try { for (const d of fs.readdirSync(root).filter(d => /jre21|jdk21|21\./.test(d))) { const j = path.join(root, d, 'bin', 'javaw.exe'); if (fs.existsSync(j)) return j; } } catch {} return 'java';
}
async function call(op, body) {
  try { return await post(op, body); } catch (e) {
    if (e.code !== 'ECONNREFUSED') throw e; const jar = path.join(HOME, 'app', 'quillwright.jar'); if (!fs.existsSync(jar)) throw new Error('Quillwright isn\'t installed at ' + HOME);
    spawn(java(), [...(process.env.QUILLWRIGHT_JAVA_ARGS || '').split(' ').filter(Boolean), '-jar', jar, '--no-window', '--quiet'], { cwd: HOME, detached: true, stdio: 'ignore', windowsHide: true }).on('error', () => {}).unref();
    for (let i = 0; i < 60; i++) { await new Promise(r => setTimeout(r, 500)); try { return await post(op, body); } catch (x) { if (x.code !== 'ECONNREFUSED') throw x; } } throw new Error('Quillwright didn\'t start. Open it from its folder, then try again.');
  }
}
const text = o => ({ content: [{ type: 'text', text: typeof o === 'string' ? o : JSON.stringify(o, null, 1) }] });
async function use(n, a) {
  switch (n) {
    case 'list_books': { const r = await call('library', { find: a.search || '' }); return text({ open_in_quillwright: r.showing || null, books: r.books.map(b => ({ id: b.id, title: b.title, author: b.author || undefined, pages: b.pages, tags: b.tags })) }); }
    case 'read_book': return text(await call('text', { id: a.book, from_page: (a.from_page || 1) - 1, ...(a.to_page ? { to_page: a.to_page } : {}) }));
    case 'see_pages': return { content: [{ type: 'image', mimeType: 'image/png', data: (await call('png', { id: a.book, page: a.page - 1, count: a.count || 1, scale: 3 })).png }] };
    case 'check_book': { const r = await call('check', { id: a.book }); return text(r.problems.length ? r.problems.map(p => p.text).join('\n') : 'No problems. Every page fits.'); }
    case 'fit_text': { const r = await call('layout', { text: a.text }); return text({ page_count: r.pages.length, pages: r.pages.map((p, i) => ({ page: i + 1, ...p })) }); }
    case 'create_book': { const r = await call('new', { title: a.title, author: a.author || '', text: a.text }); return text(`Created "${r.id}" with ${r.pages.length} page${r.pages.length === 1 ? '' : 's'}.`); }
    case 'suggest_edit': return text(await call('suggest', { id: a.book, kind: 'replace', page: a.page - 1, find: a.find, text: a.replace_with, note: a.note || '' }));
    case 'suggest_rewrite': return text(await call('suggest', { id: a.book, kind: 'rewrite', page: a.from_page - 1, count: a.to_page - a.from_page + 1, text: a.text, note: a.note || '' }));
    case 'suggest_new_pages': return text(await call('suggest', { id: a.book, kind: 'insert', page: a.before_page - 1, text: a.text, note: a.note || '' }));
    case 'list_styles': { const r = await call('styles', {}); return text({ alphabets: r.styles.map(s => ({ id: s.id, name: s.name, page_holds_percent: s.holds })), layouts: r.writers.map(w => ({ id: w.id, name: w.name, about: w.about })) }); }
    case 'convert_lettering': return text((await call('convert', { text: a.text, style: a.style })).text);
    case 'create_styled_book': { const r = await call('craft', { writer: a.layout, title: a.title, author: a.author || '', date: a.date || '', text: a.text }); return text(`Created "${r.id}" with ${r.pages.length} pages.`); }
    default: throw new Error('Unknown tool ' + n);
  }
}
const send = m => process.stdout.write(JSON.stringify({ jsonrpc: '2.0', ...m }) + '\n');
async function handle(m) {
  if (m.id === undefined) return;
  if (m.method === 'initialize') return send({ id: m.id, result: { protocolVersion: m.params?.protocolVersion || '2025-06-18', capabilities: { tools: {} }, serverInfo: { name: 'quillwright', version: '0.4.2' }, instructions: 'Minecraft books in the writer\'s Quillwright library. Changes to existing books are suggestions the writer accepts or rejects. Use fit_text before suggesting long passages.' } });
  if (m.method === 'ping') return send({ id: m.id, result: {} });
  if (m.method === 'tools/list') return send({ id: m.id, result: { tools: TOOLS } });
  if (m.method === 'tools/call') { try { send({ id: m.id, result: await use(m.params.name, m.params.arguments || {}) }); } catch (e) { send({ id: m.id, result: { isError: true, ...text(e.message) } }); } return; }
  send({ id: m.id, error: { code: -32601, message: 'Method not found' } });
}
let buf = ''; process.stdin.setEncoding('utf8'); process.stdin.on('data', d => { buf += d; let i; while ((i = buf.indexOf('\n')) >= 0) { const l = buf.slice(0, i).trim(); buf = buf.slice(i + 1); if (l) try { handle(JSON.parse(l)); } catch { send({ id: null, error: { code: -32700, message: 'Parse error' } }); } } }); process.stdin.on('end', () => setTimeout(() => process.exit(0), 200));
