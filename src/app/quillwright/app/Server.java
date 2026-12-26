package quillwright.app;
import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.awt.Desktop;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;
import quillwright.core.*;
import quillwright.engine.McEngine;
/** The desktop app: a page on 127.0.0.1 only, backed by Minecraft's own layout code. Claude's connection uses the same calls. */
public final class Server {
    static final int PORT = Integer.getInteger("quillwright.port", 27114); static final String VERSION = "0.9.0";
    private static final class Session { Book book; long disk; boolean dirty; String saved; boolean backedUp; long changed; }
    private final Map<String, Session> open = new HashMap<>(); private final BookFile files; private final McEngine mc; private final Map<String, Path> packs = new TreeMap<>(); private final Map<String, McEngine> fonts = new HashMap<>();
    private final Path suggestFile; private JsonArray suggestions = new JsonArray(); private final Path itemFile; private JsonObject items = new JsonObject(); private volatile long lastPing = System.currentTimeMillis(), lastClaude; private String showing = "";
    private static final Gson G = new GsonBuilder().disableHtmlEscaping().create();

    public static void main(String[] a) throws Exception {
        if (List.of(a).contains("--selftest")) { System.setProperty("java.awt.headless", "true"); System.exit(SelfTest.run() ? 0 : 1); }
        boolean window = !List.of(a).contains("--no-window"); System.setProperty("java.awt.headless", window ? "false" : "true");
        if (running()) { if (window) openWindow(); System.exit(0); }
        new Server().serve(); System.out.println("Quillwright ready on http://127.0.0.1:" + PORT); if (window) openWindow();
    }
    private static boolean running() { try { HttpURLConnection c = (HttpURLConnection) URI.create("http://127.0.0.1:" + PORT + "/api/hello").toURL().openConnection(Proxy.NO_PROXY); c.setConnectTimeout(400); c.setReadTimeout(1500); return new String(c.getInputStream().readAllBytes(), StandardCharsets.UTF_8).contains("quillwright"); } catch (IOException e) { return false; } }
    private static void openWindow() {
        String u = "http://127.0.0.1:" + PORT + "/";
        for (String r : new String[]{System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles")}) if (r != null) { Path e = Path.of(r, "Microsoft", "Edge", "Application", "msedge.exe"); if (Files.exists(e)) try { new ProcessBuilder(e.toString(), "--app=" + u, "--window-size=1440,920").start(); return; } catch (IOException ignored) {} }
        try { Desktop.getDesktop().browse(URI.create(u)); } catch (Exception e) { System.out.println("Open " + u); }
    }
    private Server() throws Exception {
        Path client = Path.of(System.getProperty("quillwright.client")), assets = Path.of(System.getProperty("quillwright.assets")), index = Path.of(System.getProperty("quillwright.index"));
        files = new BookFile(Path.of(System.getProperty("quillwright.library", Path.of(System.getProperty("quillwright.app")).getParent().resolve("library").toString()))); mc = new McEngine(client, assets, index, null); fonts.put("Minecraft", mc); findPacks();
        Layout.open(Path.of(System.getProperty("quillwright.app")).resolve("layouts")); files.rememberAll(mc);
        suggestFile = files.dir.resolve("backups").resolve("_suggestions.json"); if (Files.exists(suggestFile)) try { suggestions = JsonParser.parseString(Files.readString(suggestFile)).getAsJsonArray(); } catch (RuntimeException ignored) {}
        itemFile = files.dir.resolve("backups").resolve("_items.json"); if (Files.exists(itemFile)) try { items = JsonParser.parseString(Files.readString(itemFile)).getAsJsonObject(); } catch (RuntimeException ignored) {}
    }
    /** Resource packs in your Modrinth profiles that change the font. */
    private void findPacks() {
        String pr = System.getProperty("quillwright.profiles"); if (pr == null || !Files.isDirectory(Path.of(pr))) return;
        try (Stream<Path> s = Files.list(Path.of(pr))) { for (Path p : s.toList()) { Path r = p.resolve("resourcepacks"); if (Files.isDirectory(r)) try (Stream<Path> z = Files.list(r)) { for (Path f : z.toList()) if (f.toString().endsWith(".zip") && hasFont(f)) packs.put(f.getFileName().toString().replaceAll("\\.zip$", "").replaceAll("\u00a7.", ""), f); } } } catch (IOException ignored) {}
    }
    private static boolean hasFont(Path f) { try (var z = new java.util.zip.ZipFile(f.toFile())) { return z.stream().anyMatch(e -> !e.isDirectory() && (e.getName().startsWith("assets/minecraft/textures/font/") || e.getName().startsWith("assets/minecraft/font/"))); } catch (IOException e) { return false; } }
    static final String SMALL = "Old small font";
    private McEngine font(String n) { if (SMALL.equals(n)) return fonts.computeIfAbsent(n, k -> { try { return new McEngine(Path.of(System.getProperty("quillwright.client")), Path.of(System.getProperty("quillwright.assets")), Path.of(System.getProperty("quillwright.index")), null, true); } catch (Exception e) { return mc; } }); if (n == null || n.isEmpty() || !packs.containsKey(n)) return mc; return fonts.computeIfAbsent(n, k -> { try { return new McEngine(Path.of(System.getProperty("quillwright.client")), Path.of(System.getProperty("quillwright.assets")), Path.of(System.getProperty("quillwright.index")), packs.get(k)); } catch (Exception e) { return mc; } }); }

    private void serve() throws IOException {
        HttpServer h = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 0); h.setExecutor(Executors.newFixedThreadPool(4)); h.createContext("/", this::handle); h.start();
        ScheduledExecutorService t = Executors.newSingleThreadScheduledExecutor(); t.scheduleWithFixedDelay(() -> { try { flush(); long now = System.currentTimeMillis(); if (now - lastPing > 300_000 && now - lastClaude > 900_000) System.exit(0); } catch (Exception e) { e.printStackTrace(); } }, 400, 400, TimeUnit.MILLISECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> { try { flush(); } catch (IOException ignored) {} }));
    }
    private void handle(HttpExchange x) throws IOException {
        try (x) {
            String host = String.valueOf(x.getRequestHeaders().getFirst("Host")), path = x.getRequestURI().getPath();
            if (!host.equals("127.0.0.1:" + PORT) && !host.equals("localhost:" + PORT)) { send(x, 403, "text/plain", "Wrong host".getBytes()); return; }
            if (x.getRequestMethod().equals("GET")) {
                if (path.equals("/") || path.equals("/index.html")) { try (InputStream in = Server.class.getResourceAsStream("/web/index.html")) { send(x, 200, "text/html; charset=utf-8", in.readAllBytes()); } return; }
                if (path.equals("/book.png")) { send(x, 200, "image/png", mc.bookPng()); return; }
                if (path.equals("/next.png") || path.equals("/back.png")) { send(x, 200, "image/png", mc.arrowPng(path.equals("/next.png"))); return; }
                if (path.equals("/api/hello")) { send(x, 200, "application/json", ("{\"app\":\"quillwright\",\"version\":\"" + VERSION + "\"}").getBytes()); return; }
                send(x, 404, "text/plain", "Not found".getBytes()); return;
            }
            // A page on another site cannot send this header without permission, so it cannot reach your books.
            if (!"1".equals(x.getRequestHeaders().getFirst("X-Quillwright")) || !path.startsWith("/api/")) { send(x, 403, "text/plain", "Refused".getBytes()); return; }
            JsonObject in = JsonParser.parseString(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject(), out;
            try { synchronized (this) { out = call(path.substring(5), in); } } catch (IllegalArgumentException | NoSuchFileException | IndexOutOfBoundsException e) { out = new JsonObject(); out.addProperty("error", e instanceof NoSuchFileException ? "That book isn't in the library any more" : e instanceof IndexOutOfBoundsException ? "That page doesn't exist" : e.getMessage()); }
            send(x, 200, "application/json; charset=utf-8", G.toJson(out).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) { e.printStackTrace(); try { send(x, 500, "text/plain", String.valueOf(e.getMessage()).getBytes()); } catch (IOException ignored) {} }
    }
    private static void send(HttpExchange x, int code, String type, byte[] b) throws IOException { x.getResponseHeaders().set("Content-Type", type); x.getResponseHeaders().set("Cache-Control", "no-store"); x.sendResponseHeaders(code, b.length); x.getResponseBody().write(b); }

    // ---- sessions
    private Session session(String id) throws IOException {
        Session s = open.get(id); long disk = files.modified(id);
        if (s == null) { s = new Session(); s.book = files.load(id, mc); s.disk = disk; open.put(id, s); }
        else if (!s.dirty && disk != s.disk && disk != 0) { Book b = files.load(id, mc); s.book.replacePagesUndoable(b.pages()); s.book.name = b.name; s.book.title = b.title; s.book.author = b.author; s.book.tags.clear(); s.book.tags.putAll(b.tags); s.disk = disk; s.changed = System.currentTimeMillis(); }
        return s;
    }
    private void touch(String id, Session s) throws IOException { if (!s.backedUp) { files.backup(id); s.backedUp = true; } s.dirty = true; s.changed = System.currentTimeMillis(); }
    private synchronized void flush() throws IOException { for (var e : open.entrySet()) if (e.getValue().dirty) { files.save(e.getKey(), e.getValue().book); e.getValue().disk = files.modified(e.getKey()); e.getValue().dirty = false; } }

    private static String str(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }
    private static int num(JsonObject o, String k) { if (!o.has(k)) throw new IllegalArgumentException("Missing " + k); return o.get(k).getAsInt(); }
    private static boolean yes(JsonObject o, String k) { return o.has(k) && o.get(k).getAsBoolean(); }

    private JsonObject call(String op, JsonObject in) throws Exception {
        JsonObject out = new JsonObject(); boolean claude = "claude".equals(str(in, "from")); if (claude) lastClaude = System.currentTimeMillis(); else lastPing = System.currentTimeMillis();
        switch (op) {
            case "library" -> { JsonArray a = new JsonArray(); for (String id : files.ids()) { JsonObject b = new JsonObject(); b.addProperty("id", id); try { Session s = open.get(id); Book k = s != null ? s.book : files.load(id, mc); b.addProperty("title", k.name); b.addProperty("author", k.author); b.addProperty("pages", k.size()); b.addProperty("modified", files.modified(id)); b.add("tags", tags(k)); if (!str(in, "find").isEmpty() && !Lettering.plain(id + k.name + k.title + k.author + tags(k) + k.pages().stream().map(Page::text).collect(Collectors.joining(" "))).toLowerCase().contains(str(in, "find").toLowerCase())) continue; } catch (RuntimeException e) { b.addProperty("title", id); b.addProperty("broken", true); } a.add(b); } out.add("books", a); out.addProperty("folder", files.dir.toString()); JsonArray f = new JsonArray(); f.add("Minecraft"); f.add(SMALL); packs.keySet().forEach(f::add); out.add("fonts", f); out.addProperty("showing", showing); return out; }
            case "ping" -> { String id = str(in, "id"); showing = id; if (!id.isEmpty() && files.exists(id)) { Session s = session(id); out.addProperty("changed", s.changed); } out.addProperty("suggestions", suggestions.size()); out.addProperty("books", files.ids().hashCode()); out.addProperty("claude", System.currentTimeMillis() - lastClaude < 600_000); return out; }
            case "new" -> { Book b = new Book(mc); b.name = str(in, "title").isBlank() ? "Untitled" : str(in, "title").strip(); b.author = str(in, "author"); if (!str(in, "text").isEmpty()) b.setPages(Book.fromText(mc, str(in, "text"))); else if (in.has("pages")) b.setPages(StreamSupport.stream(in.getAsJsonArray("pages").spliterator(), false).map(e -> Page.of(e.getAsString())).toList()); String id = files.freeId(b.name); files.save(id, b); return state(id, 0, null, in); }
            case "import" -> { Book b = BookFile.fromJson(JsonParser.parseString(str(in, "json")).getAsJsonObject(), mc); if (b.name.isBlank()) b.name = str(in, "name").isBlank() ? "Imported" : str(in, "name"); b.tags.remove("_id"); String id = files.freeId(b.name); files.save(id, b); return state(id, 0, null, in); }
            case "glyphs" -> { McEngine e = font(str(in, "font")); JsonObject g = new JsonObject(); for (JsonElement c : in.getAsJsonArray("cps")) { var i = e.glyph(c.getAsInt()); JsonObject o = new JsonObject(); o.addProperty("w", i.w()); o.addProperty("h", i.h()); o.addProperty("dy", i.dy()); o.addProperty("s", i.scale()); o.addProperty("b", i.bold()); byte[] p = new byte[i.argb().length * 4]; for (int k = 0; k < i.argb().length; k++) { int v = i.argb()[k]; p[k * 4] = (byte) (v >> 16); p[k * 4 + 1] = (byte) (v >> 8); p[k * 4 + 2] = (byte) v; p[k * 4 + 3] = (byte) (v >>> 24); } o.addProperty("d", Base64.getEncoder().encodeToString(p)); g.add(c.getAsString(), o); } out.add("glyphs", g); return out; }
            case "styles" -> { // every alphabet, drawn by the game, with how much of it fits a page
                String text = str(in, "text").isBlank() ? "The quick brown fox" : Book.shorten(str(in, "text").replaceAll("\u00a7.", "").replace('\n', ' '), 24), all = "the council of the city met at dawn to hear the petition of the miller who had lost his flour and would not be comforted by any of them "; float base = mc.width(all); JsonArray a = new JsonArray();
                for (Lettering.Style t : Lettering.all()) { JsonObject o = new JsonObject(); o.addProperty("id", t.id()); o.addProperty("name", t.name()); o.addProperty("holds", Math.round(100 * base / mc.width(Lettering.convert(all, t.id())))); o.add("g", glyphs(mc.draw(Lettering.convert(text, t.id())).get(0))); a.add(o); } out.add("styles", a);
                JsonArray n = new JsonArray(); for (String s : Craft.SYMBOLS.stream().map(x -> Layout.draw(mc, x).strip()).toList()) { if (s.isBlank()) continue; JsonObject o = new JsonObject(); o.addProperty("text", s); o.add("g", glyphs(mc.draw(s).get(0))); n.add(o); } out.add("ornaments", n);
                JsonArray w = new JsonArray(); for (Layout k : Layout.all()) { JsonObject o = new JsonObject(); o.addProperty("id", k.id); o.addProperty("name", k.name); o.addProperty("about", k.about); o.addProperty("group", k.group); o.addProperty("author", k.author); o.addProperty("mine", k.mine); o.addProperty("fixed", k.secret || !k.engine.isEmpty()); o.addProperty("raw", !k.engine.isEmpty()); w.add(o); } out.add("writers", w); return out; }
            case "convert" -> { out.addProperty("text", Lettering.convert(str(in, "text"), str(in, "style"))); return out; }
            case "craft" -> { Layout w = Layout.get(str(in, "writer")); if (str(in, "title").isBlank()) throw new IllegalArgumentException("Give the book a title"); Book b = Craft.build(mc, w, str(in, "title"), str(in, "author"), str(in, "date"), str(in, "text")); String into = str(in, "into"); if (!into.isEmpty() && !claude) { Session s = session(into); touch(into, s); s.book.replacePagesUndoable(b.pages()); s.book.tags.putAll(b.tags); s.book.author = b.author; return state(into, 0, null, in); } String id = files.freeId(b.name); files.save(id, b); JsonObject o = state(id, 0, null, in); o.addProperty("message", b.size() + (b.size() == 1 ? " page in " : " pages in ") + "the " + w.name + " layout"); return o; }
            case "quit" -> { if (claude) throw new IllegalArgumentException("Not available"); flush(); new Thread(() -> { try { Thread.sleep(150); } catch (InterruptedException ignored) {} System.exit(0); }).start(); return out; }
            case "item" -> { return item(in); }
            case "layoutParts" -> { return Layout.parts(); }
            case "layoutGet" -> { Layout l = str(in, "book").isEmpty() ? Layout.get(str(in, "id")) : Layout.of(session(str(in, "book")).book); out.add("layout", l.json); return out; }
            case "layoutSave" -> { if (claude) throw new IllegalArgumentException("Not available"); out.add("layout", Layout.save(in.getAsJsonObject("layout")).json); return out; }
            case "layoutDelete" -> { if (claude) throw new IllegalArgumentException("Not available"); Layout.remove(str(in, "id")); return out; }
            case "layoutPreview" -> { return preview(in.has("layout") ? Layout.of(in.getAsJsonObject("layout"), true) : Layout.get(str(in, "id")), in); }
            case "art" -> { return art(in); }
            case "layout" -> { // measure text without a book
                Book b = new Book(mc); b.setPages(Book.fromText(mc, str(in, "text"))); JsonArray a = new JsonArray(); for (Page p : b.pages()) { JsonObject o = new JsonObject(); o.addProperty("text", p.text()); o.addProperty("lines", mc.lineCount(p.text())); a.add(o); } out.add("pages", a); return out; }
        }
        String id = str(in, "id"); if (id.isEmpty()) throw new IllegalArgumentException("No book chosen"); Session s = session(id); Book b = s.book; Book.Cursor c = null; int page = in.has("page") ? num(in, "page") : 0; if (page < 0) throw new IndexOutOfBoundsException();
        switch (op) {
            case "open" -> { return state(id, Math.min(page, b.size() - 1), null, in); }
            case "text" -> { JsonArray a = new JsonArray(); int from = in.has("from_page") ? num(in, "from_page") : 0, to = Math.min(b.size(), in.has("to_page") ? num(in, "to_page") : b.size()); for (int i = from; i < to; i++) { Page p = b.page(i); JsonObject o = new JsonObject(); o.addProperty("page", i + 1); o.addProperty("text", p.text()); o.addProperty("lines", Math.max(1, mc.lineCount(p.text()))); if (!mc.fits(p.text())) o.addProperty("does_not_fit", true); if (p.locked()) o.addProperty("locked", true); if (p.cont()) o.addProperty("continues_from_previous_page", true); a.add(o); } out.addProperty("id", id); out.addProperty("title", b.name); out.addProperty("in_game_title", b.signTitle()); out.addProperty("author", b.author); out.add("tags", tags(b)); out.add("pages", a); return out; }
            case "png" -> { ByteArrayOutputStream o = new ByteArrayOutputStream(); javax.imageio.ImageIO.write(picture(b, page, in.has("count") ? Math.min(4, num(in, "count")) : 1, in.has("scale") ? Math.min(6, num(in, "scale")) : 3), "png", o); out.addProperty("png", Base64.getEncoder().encodeToString(o.toByteArray())); return out; }
            case "check" -> { out.add("problems", problems(b)); return out; }
            case "history" -> { JsonArray a = new JsonArray(); for (Path p : files.backups(id)) a.add(p.getFileName().toString().replace(".json", "")); out.add("backups", a); return out; }
            case "suggest" -> { return suggest(id, b, in); }
            case "edit" -> { boolean across = in.has("toPage") && num(in, "toPage") != page; c = across ? b.editAcross(page, num(in, "start"), num(in, "toPage"), num(in, "end"), str(in, "text")) : b.edit(page, num(in, "start"), num(in, "end"), str(in, "text")); if (c == null) { JsonObject r = state(id, page, new Book.Cursor(page, num(in, "start")), in); r.addProperty("refused", across ? "That selection includes a locked page" : b.page(page).locked() ? "This page is locked and full" : "No room on this page. Flow is off."); return r; } }
            case "backspace" -> { c = b.backspace(page, num(in, "offset")); if (c == null) return state(id, page, new Book.Cursor(page, num(in, "offset")), in); }
            case "delete" -> { c = b.deleteForward(page, num(in, "offset")); if (c == null) return state(id, page, new Book.Cursor(page, num(in, "offset")), in); }
            case "format" -> { int[] r = b.format(page, num(in, "start"), num(in, "end"), str(in, "code").charAt(0)); if (r == null) return state(id, page, null, in); touch(id, s); JsonObject o = state(id, r[0], new Book.Cursor(r[0], r[2]), in); o.addProperty("anchor", r[1]); return o; }
            case "composeOpen" -> { if (!b.tags.containsKey("_source") || !b.tags.containsKey("_writer") || !has(b)) { out.addProperty("none", true); return out; } Layout lay = Layout.of(b); Craft.Draft d = Craft.read(mc, b); out.addProperty("raw", !lay.engine.isEmpty()); out.addProperty("layoutName", lay.name); out.addProperty("writer", d.writer()); out.addProperty("title", d.title()); out.addProperty("author", d.author()); out.addProperty("date", d.date()); out.addProperty("text", d.text()); out.addProperty("note", d.note()); out.addProperty("stale", d.stale());
                out.add("sections", sections(d.stale() ? List.of() : Craft.make(mc, lay, d.title(), d.author(), d.date(), d.text()).sections())); out.addProperty("changed", s.changed); return out; }
            case "composeSave" -> { if (claude) throw new IllegalArgumentException("Not available"); Layout w = named(str(in, "writer"), b); String title = str(in, "title").isBlank() ? b.name : str(in, "title").strip(), author = str(in, "author").strip(), date = str(in, "date").strip(); Craft.Built k = Craft.make(mc, w, title, author, date, str(in, "text")); List<Page> ps = new ArrayList<>(k.book().pages());
                // A cover changed by hand stays until its title, writer or date is changed here.
                if (w.id.equals(b.tags.get("_writer")) && (w.secret || w.json.toString().equals(b.tags.get("_layout"))) && title.equals(b.tags.getOrDefault("_title", b.name)) && k.book().author.equals(b.author) && date.equals(b.tags.getOrDefault("In-game date", "")) && b.size() > 1) ps.set(0, b.page(0).detached());
                int show = Math.min(page, ps.size() - 1), sec = in.has("section") ? num(in, "section") : -1; touch(id, s); if (!ps.equals(b.pages())) b.replacePagesUndoable(ps); b.author = k.book().author; b.tags.remove("_layout"); b.tags.putAll(k.book().tags); b.tags.put("_title", title); if (date.isEmpty()) b.tags.remove("In-game date");
                if (sec >= 0 && sec < k.sections().size()) show = Craft.pageOf(mc, b, w, k.sections().get(sec), num(in, "letter")); JsonObject r = state(id, Math.max(0, show), null, in); r.add("sections", sections(k.sections())); return r; }
            case "composeAt" -> { JsonArray q = in.getAsJsonArray("span"); int from = q.get(0).getAsInt(), to = q.get(1).getAsInt(); if (from < 0 || from >= b.size()) throw new IndexOutOfBoundsException(); out.addProperty("page", Craft.pageOf(mc, b, Layout.of(b), new int[]{from, Math.min(to, b.size() - 1)}, num(in, "letter"))); return out; }
            case "composeCopy" -> { flush(); Layout w = Layout.get(str(in, "writer")); String text = Craft.convert(mc, w, b), author = b.author.replaceAll("\u00a7.", ""); Book n = Craft.make(mc, w, b.name, author, b.tags.getOrDefault("In-game date", ""), text).book(); b.tags.forEach((key, v) -> { if (!key.startsWith("_")) n.tags.put(key, v); }); n.tags.put("_title", b.name); n.name = b.name + ", built"; String k = files.freeId(n.name); files.save(k, n); return state(k, 0, null, in); }
            case "para" -> { String what = str(in, "do"); if (!Book.PARAGRAPH.contains(what)) throw new IllegalArgumentException("Unknown paragraph change " + what); c = b.paragraph(page, num(in, "offset"), what);
                if (c == null) { JsonObject r = state(id, page, new Book.Cursor(page, num(in, "offset")), in); r.addProperty("refused", b.page(page).locked() ? "This page is locked. Unlock it to change its paragraphs." : switch (what) { case "up", "join" -> "There's nothing above this paragraph to use"; case "down" -> "There's nothing below this paragraph to move past"; case "split" -> "Put the cursor inside a paragraph first"; default -> "Nothing to change here"; }); return r; } }
            case "flow" -> { List<Book.Link> plan = b.flowPlan(); int sure = (int) plan.stream().filter(Book.Link::sure).count(); if (!yes(in, "apply")) { out.addProperty("sure", sure); out.addProperty("maybe", plan.size() - sure); out.addProperty("linked", (int) b.pages().stream().filter(Page::cont).count()); return out; }
                int n = b.linkFlow(yes(in, "all")); JsonObject r = done(id, s, Math.min(page, b.size() - 1), in, n > 0); r.addProperty("message", n == 0 ? "No pages needed joining" : "Joined " + n + (n == 1 ? " page" : " pages") + " to the one before. Nothing has moved. Ctrl+Z undoes it."); return r; }
            case "slice" -> { out.addProperty("text", b.slice(page, num(in, "start"), num(in, "toPage"), num(in, "end"))); return out; }
            case "artInsert" -> { List<String> t = StreamSupport.stream(in.getAsJsonArray("texts").spliterator(), false).map(JsonElement::getAsString).toList(); if (t.isEmpty() || t.size() > 2) throw new IllegalArgumentException("A picture takes one or two pages"); for (String x : t) if (!mc.fits(x)) throw new IllegalArgumentException("That picture doesn't fit on a page"); c = b.insertLocked(Math.min(page, b.size()), t); }
            case "insert" -> c = b.insertPages(page, Math.max(1, Math.min(100, num(in, "count")))); case "remove" -> c = b.deletePages(page, num(in, "count")); case "move" -> c = b.movePage(page, num(in, "to"));
            case "lock" -> { b.setLocked(page, yes(in, "locked")); c = new Book.Cursor(page, 0); } case "split" -> c = b.splitAt(page, num(in, "offset"));
            case "link" -> c = b.page(page).cont() ? b.unlink(page) : b.joinToPrevious(page); case "push" -> c = b.pushAll(new Book.Cursor(page, in.has("offset") ? num(in, "offset") : 0));
            case "undo" -> c = b.undo(); case "redo" -> c = b.redo(); case "tidy" -> { int n = b.tidy(); JsonObject r = done(id, s, Math.min(page, b.size() - 1), in, n > 0); r.addProperty("message", n == 0 ? "Nothing to tidy" : "Tidied " + n + (n == 1 ? " page" : " pages")); return r; }
            case "replaceAll" -> { int n = b.replaceAll(str(in, "find"), str(in, "with"), yes(in, "matchCase"), yes(in, "wholeWord")); JsonObject r = done(id, s, Math.min(page, b.size() - 1), in, n > 0); r.addProperty("message", n == 0 ? "No matches" : "Replaced " + n); return r; }
            case "find" -> { String f = str(in, "find").toLowerCase(); JsonArray a = new JsonArray(); if (!f.isEmpty()) for (int i = 0; i < b.size(); i++) { String t = b.page(i).text(); int[] at = new int[t.length() + 1]; StringBuilder pl = new StringBuilder(); for (int q = 0; q < t.length(); ) { int cp = t.codePointAt(q); at[pl.length()] = q; pl.appendCodePoint(Character.toLowerCase(Lettering.plain(cp))); q += Character.charCount(cp); } at[Math.min(pl.length(), t.length())] = t.length(); String l = pl.toString(); for (int k = l.indexOf(f); k >= 0; k = l.indexOf(f, k + 1)) { JsonObject o = new JsonObject(); o.addProperty("page", i); o.addProperty("start", at[k]); o.addProperty("end", at[k + f.length()]); o.addProperty("near", (Lettering.plain(t.substring(at[Math.max(0, k - 18)], at[Math.min(l.length(), k + f.length() + 26)]))).replace('\n', ' ').replaceAll("\u00a7.", "")); a.add(o); } } out.add("hits", a); return out; }
            case "settings" -> { if (in.has("mode")) b.mode = Mode.valueOf(str(in, "mode")); if (in.has("overflow")) b.overflow = Overflow.valueOf(str(in, "overflow")); if (in.has("author")) b.author = str(in, "author"); if (in.has("tags")) { b.tags.keySet().removeIf(k -> !k.startsWith("_")); in.getAsJsonObject("tags").entrySet().forEach(e -> { if (!e.getValue().getAsString().isBlank()) b.tags.put(e.getKey(), e.getValue().getAsString()); }); } if (in.has("signTitle")) { String t = str(in, "signTitle").strip(); if (t.length() > Book.MAX_TITLE) throw new IllegalArgumentException("The game allows 15 characters in a signed book's title"); b.title = t; } return done(id, s, page, in, true); }
            case "rename" -> { String n = str(in, "name").strip(); if (n.isEmpty()) throw new IllegalArgumentException("A book needs a name"); touch(id, s); b.name = n; flush(); String to = files.rename(id, n); if (!to.equals(id)) { open.remove(id); open.put(to, s); s.disk = files.modified(to); for (JsonElement e : suggestions) if (str(e.getAsJsonObject(), "book").equals(id)) e.getAsJsonObject().addProperty("book", to); store(); if (items.has(id)) { items.add(to, items.remove(id)); storeItems(); } if (b.tags.containsKey("_id")) b.tags.put("_id", to); } return state(to, page, null, in); }
            case "repair" -> { flush(); Repair r = Repair.of(b, mc); if (!r.changed()) { JsonObject o = state(id, page, null, in); o.addProperty("message", r.summary()); return o; } String better = b.name; if (b.name.replaceAll("[^\\p{L}]", "").length() < 2) better = BookFile.guessName(b.pages().stream().map(Page::text).toList()); r.book.name = better + " (repaired)"; if (b.author.isBlank()) r.book.author = BookFile.guessAuthor(b.pages().stream().map(Page::text).toList()); String k = files.freeId(r.book.name); if (r.damagedChars > 0) r.book.tags.put("Damaged text", String.join(" | ", r.damaged.subList(0, Math.min(40, r.damaged.size())))); files.save(k, r.book); JsonObject o = state(k, 0, null, in); o.addProperty("message", r.summary() + " Your original is unchanged."); return o; }
            case "letter" -> { String style = str(in, "style"), scope = str(in, "scope"); Lettering.get(style); int n;
                if (scope.equals("selection")) { int a = num(in, "start"), z = num(in, "end"); String t = b.page(page).text(); String v = Lettering.convert(t.substring(a, z), style); c = b.edit(page, a, z, v); if (c == null) { JsonObject r = state(id, page, null, in); r.addProperty("refused", "No room on this page for that lettering"); return r; } touch(id, s); JsonObject r = state(id, c.page(), c, in); if (c.page() == page) r.addProperty("anchor", a); return r; }
                n = scope.equals("page") ? b.letter(page, page + 1, style, yes(in, "keep")) : b.letter(0, b.size(), style, yes(in, "keep")); JsonObject r = done(id, s, Math.min(page, b.size() - 1), in, n > 0); r.addProperty("message", n == 0 ? "Already in that lettering" : "Changed " + n + (n == 1 ? " page" : " pages") + " to " + Lettering.get(style).name().toLowerCase()); return r; }
            case "source" -> { out.addProperty("source", b.tags.getOrDefault("_source", "")); out.addProperty("writer", b.tags.getOrDefault("_writer", "")); out.addProperty("title", b.name); out.addProperty("author", b.author); out.addProperty("date", b.tags.getOrDefault("In-game date", "")); return out; }
            case "duplicate" -> { flush(); Book d = files.load(id, mc); d.name = b.name + " copy"; d.tags.remove("_id"); String k = files.freeId(d.name); files.save(k, d); return state(k, 0, null, in); }
            case "read" -> { JsonArray a = new JsonArray(); McEngine f = font(str(in, "font")); for (int i = page; i < Math.min(b.size(), page + Math.max(1, Math.min(2, num(in, "count")))); i++) { var ls = f.drawReader(b.page(i).text()); JsonObject o = new JsonObject(); o.addProperty("n", i); o.addProperty("hidden", Math.max(0, ls.size() - 14)); JsonArray l = new JsonArray(); for (var d : ls.subList(0, Math.min(14, ls.size()))) { JsonObject k = new JsonObject(); k.add("g", glyphs(d)); l.add(k); } o.add("lines", l); a.add(o); } out.add("view", a); return out; }
            case "document" -> { JsonArray a = new JsonArray(); for (int i = 0; i < b.size(); i++) { Page p = b.page(i); JsonObject o = new JsonObject(); boolean carried = p.cont() && !p.carry().isEmpty() && p.text().startsWith(p.carry()); o.addProperty("text", carried ? p.text().substring(p.carry().length()) : p.text()); o.addProperty("cont", p.cont()); o.addProperty("joint", p.joint()); a.add(o); } out.add("pages", a); return out; }
            case "itemOf" -> { JsonObject o = items.has(id) ? items.getAsJsonObject(id).deepCopy() : new JsonObject(); o.addProperty("saved", items.has(id)); if (!items.has(id)) o.addProperty("name", b.name.replaceAll(",? *\\(?(restored|repaired)\\)?$", "")); return o; }
            case "itemSave" -> { if (claude) throw new IllegalArgumentException("Not available"); JsonObject o = new JsonObject(); for (String k : List.of("name", "style", "desc", "gaps")) o.addProperty(k, str(in, k)); o.addProperty("top", yes(in, "top")); o.addProperty("even", yes(in, "even")); items.add(id, o); storeItems(); return out; }
            case "reveal" -> { flush(); Path f = files.dir.resolve(id + ".json"); if (claude) throw new IllegalArgumentException("Not available"); if (System.getProperty("os.name").toLowerCase().contains("win")) new ProcessBuilder("explorer.exe", "/select,", f.toString()).start(); else Desktop.getDesktop().open(files.dir.toFile()); return out; }
            case "exportText" -> { out.addProperty("text", b.toText()); return out; }
            case "volumes" -> { flush(); int n = (b.size() + 99) / 100; JsonArray a = new JsonArray(); if (n > 1) for (int i = 0; i < n; i++) { Book v = new Book(mc); v.name = b.name + " vol " + (i + 1); String num = " " + (i + 1); v.title = Book.shorten(b.signTitle(), Book.MAX_TITLE - num.length()) + num; v.author = b.author; v.tags.putAll(b.tags); v.tags.remove("_id"); v.setPages(b.pages().subList(i * 100, Math.min(b.size(), i * 100 + 100))); String k = files.freeId(v.name); files.save(k, v); a.add(k); } out.add("made", a); return out; }
            case "restore" -> { flush(); Path p = files.dir.resolve("backups").resolve(id).resolve(str(in, "backup") + ".json"); if (!str(in, "backup").matches("[0-9 -]+") || !Files.exists(p)) throw new IllegalArgumentException("That version isn't there any more"); b.replacePagesUndoable(BookFile.fromJson(JsonParser.parseString(Files.readString(p)).getAsJsonObject(), mc).pages()); s.backedUp = false; return done(id, s, 0, in, true); }
            case "snapshot" -> { flush(); files.backup(id); out.addProperty("message", "Version saved"); return out; }
            case "deleteBook" -> { flush(); files.remove(id); open.remove(id); out.addProperty("message", "Moved to backups/deleted"); return out; }
            case "answer" -> { return answer(id, s, in); }
            default -> throw new IllegalArgumentException("Unknown request " + op);
        }
        if (c == null) return state(id, Math.min(page, b.size() - 1), null, in); touch(id, s); int grew = directory(b, op.equals("undo") || op.equals("redo") ? -1 : c.page()); if (grew != 0 && c.page() > 0) c = new Book.Cursor(Math.max(0, Math.min(b.size() - 1, c.page() + grew)), c.offset()); return state(id, c.page(), c, in);
    }
    /** Keeps the directory of a styled book right as its pages move. Returns how many pages the directory grew by. */
    private int directory(Book b, int editing) { String w = b.tags.get("_writer"); if (w == null) return 0; try { Integer n = Craft.refresh(mc, Layout.of(b), b, editing); return n == null ? 0 : n; } catch (IllegalArgumentException e) { return 0; } }
    private static boolean has(Book b) { try { Layout.of(b); return true; } catch (IllegalArgumentException e) { return false; } }
    /** A layout by name, or the copy this book carries when it isn't installed here. */
    private static Layout named(String id, Book b) { try { return Layout.get(id); } catch (IllegalArgumentException e) { if (id.equals(b.tags.get("_writer"))) return Layout.of(b); throw e; } }
    /** A short made-up book in a layout: its cover, contents and first chapter. */
    private JsonObject preview(Layout l, JsonObject in) {
        String text = "# The Road North\n\nWe left before sunrise with two mules and one good map. By noon we had one mule, and the map was wrong.\n\nNobody spoke of turning back.\n\n> Keep the river on your left, the old man told us.\n\n# What the River Said\n\nIt said very little.\n\n# Winter Quarters\n\nSnow by the third week.\n\n# Home Again\n\nThe door was open.";
        Book b = Craft.make(mc, l, "A Winter Journey", l.author.isEmpty() ? "Your Name" : l.author, "12 Frost", text).book(); JsonObject o = new JsonObject(); JsonArray v = new JsonArray(); for (int i = 0; i < Math.min(3, b.size()); i++) v.add(view(b, i, font(str(in, "font")))); o.add("view", v); o.addProperty("pages", b.size()); return o;
    }
    private static JsonArray sections(List<int[]> l) { JsonArray a = new JsonArray(); for (int[] r : l) { JsonArray q = new JsonArray(); q.add(r[0]); q.add(r[1]); a.add(q); } return a; }
    private JsonObject done(String id, Session s, int page, JsonObject in, boolean changed) throws IOException { if (changed) { touch(id, s); directory(s.book, page); page = Math.min(page, s.book.size() - 1); } return state(id, page, null, in); }
    private static JsonObject tags(Book b) { JsonObject t = new JsonObject(); b.tags.forEach((k, v) -> { if (!k.startsWith("_")) t.addProperty(k, v); }); return t; }

    // ---- pictures made of letters
    private String photoKey = ""; private BufferedImage photo;
    /** A photograph as game text. The photograph is only sent once; after that its key is enough. */
    private JsonObject art(JsonObject in) throws IOException {
        String key = str(in, "key"); if (in.has("image")) { BufferedImage p = javax.imageio.ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(str(in, "image")))); if (p == null) throw new IllegalArgumentException("That picture can't be read"); photo = p; photoKey = key; }
        if (photo == null || !photoKey.equals(key)) { JsonObject o = new JsonObject(); o.addProperty("send", true); return o; }
        Art.Options o = new Art.Options(str(in, "style"), num(in, "rows"), num(in, "wide"), num(in, "light"), num(in, "contrast"), num(in, "detail"), yes(in, "invert"), yes(in, "colour"), yes(in, "fill"), num(in, "across"), num(in, "down"), str(in, "caption"));
        List<String> t = Art.pages(mc, cp -> { var g = mc.glyph(cp); return new Art.Sign(g.w(), g.h(), g.dy(), g.scale(), g.argb()); }, photo, o);
        if (t.stream().allMatch(x -> x.replaceAll("\u00a7.", "").isBlank())) throw new IllegalArgumentException("Nothing shows up with these settings. Try Swap light and dark, or turn the brightness down.");
        for (String x : t) if (!mc.fits(x)) throw new IllegalArgumentException("That didn't fit on a page. Try fewer lines or a shorter caption.");
        Book b = new Book(mc); b.setPages(t.stream().map(Page::of).toList()); JsonObject out = new JsonObject(); JsonArray v = new JsonArray(), a = new JsonArray(); for (int i = 0; i < t.size(); i++) { v.add(view(b, i, font(str(in, "font")))); a.add(t.get(i)); } out.add("view", v); out.add("texts", a); return out;
    }

    // ---- what the window shows
    private JsonObject state(String id, int page, Book.Cursor c, JsonObject in) throws IOException {
        Session s = session(id); Book b = s.book; JsonObject o = new JsonObject(); o.addProperty("id", id); o.addProperty("title", b.name); o.addProperty("signTitle", b.title); o.addProperty("signsAs", b.signTitle()); o.addProperty("author", b.author); o.addProperty("mode", b.mode.name()); o.addProperty("overflow", b.overflow.name()); o.add("tags", tags(b)); o.addProperty("styled", b.tags.containsKey("_source")); o.addProperty("canUndo", b.canUndo()); o.addProperty("canRedo", b.canRedo()); o.addProperty("changed", s.changed);
        JsonArray ps = new JsonArray(); for (Page p : b.pages()) { JsonArray q = new JsonArray(); int n = mc.lineCount(p.text()); q.add(p.text().isEmpty() ? 0 : n); q.add(p.text().length()); q.add((p.locked() ? 1 : 0) | (p.cont() ? 2 : 0) | (n > 14 || p.text().length() > 1024 ? 4 : 0)); ps.add(q); } o.add("pages", ps);
        o.addProperty("page", page); if (c != null) o.addProperty("offset", c.offset()); McEngine f = font(str(in, "font")); JsonArray v = new JsonArray(); int left = page - page % 2; for (int i = left; i < Math.min(b.size(), left + 2); i++) v.add(view(b, i, f)); o.add("view", v); o.add("problems", problems(b));
        JsonArray sg = new JsonArray(); for (JsonElement e : suggestions) if (str(e.getAsJsonObject(), "book").equals(id)) sg.add(e); o.add("suggestions", sg); return o;
    }
    private JsonObject view(Book b, int i, McEngine f) {
        String t = b.page(i).text(); JsonObject o = new JsonObject(); o.addProperty("n", i); o.addProperty("text", t); JsonArray ls = new JsonArray();
        for (McEngine.DrawLine l : f.draw(t)) { JsonObject k = new JsonObject(); k.addProperty("s", l.start()); k.addProperty("e", l.end()); JsonArray xs = new JsonArray(); for (float x : l.xs()) xs.add(x); k.add("x", xs); k.add("g", glyphs(l)); ls.add(k); }
        o.add("lines", ls); return o;
    }
    private static JsonArray glyphs(McEngine.DrawLine l) { JsonArray gs = new JsonArray(); for (McEngine.Glyph g : l.glyphs()) { gs.add(g.cp()); gs.add(g.x()); gs.add(g.advance()); gs.add(g.color()); gs.add((g.bold() ? 1 : 0) | (g.italic() ? 2 : 0) | (g.underline() ? 4 : 0) | (g.strike() ? 8 : 0) | (g.shadow() ? 16 : 0)); } return gs; }
    private JsonArray problems(Book b) {
        JsonArray a = new JsonArray(); if (b.size() > 100) problem(a, 100, b.size() + " pages. The game holds 100, so split this into volumes."); Set<Integer> odd = new TreeSet<>(), reset = new TreeSet<>();
        for (int i = 0; i < b.size(); i++) { String t = b.page(i).text(); if (t.length() > 1024) problem(a, i, "Page " + (i + 1) + " has " + t.length() + " characters. The game sends at most 1,024."); else if (mc.lineCount(t) > 14) problem(a, i, "Page " + (i + 1) + " runs over by " + (mc.lineCount(t) - 14) + (mc.lineCount(t) == 15 ? " line." : " lines.") + " Readers won't see the end."); if (t.contains("\u00a7r") || t.contains("\u00a7R")) reset.add(i); int at = i; t.codePoints().filter(x -> x > 126 && x != 167 && !mc.hasGlyph(x)).limit(1).forEach(x -> odd.add(at)); }
        for (int i : reset) problem(a, i, "Page " + (i + 1) + " has a reset code, which turns text white in the game. Tidy characters fixes it.");
        for (int i : odd) problem(a, i, "Page " + (i + 1) + " has a character Minecraft can't draw. It shows as a box."); Book.Size z = b.paperSize(); if (z.bytes() > z.allowed()) problem(a, 0, "Too big for a server using Paper's normal book limit (" + z.bytes() + " of about " + z.allowed() + " bytes)."); return a;
    }
    private static void problem(JsonArray a, int page, String m) { JsonObject o = new JsonObject(); o.addProperty("page", page); o.addProperty("text", m); a.add(o); }
    private BufferedImage picture(Book b, int page, int count, int scale) throws IOException {
        int n = Math.min(count, b.size() - page); if (n < 1) throw new IndexOutOfBoundsException(); BufferedImage tex = javax.imageio.ImageIO.read(new ByteArrayInputStream(mc.bookPng())), out = new BufferedImage(146 * n * scale, 180 * scale, BufferedImage.TYPE_INT_RGB); var g = out.createGraphics(); double tw = tex.getWidth() / 256.0; g.setColor(new java.awt.Color(0x26302D)); g.fillRect(0, 0, out.getWidth(), out.getHeight());
        for (int k = 0; k < n; k++) {
            int ox = 146 * k * scale; g.drawImage(tex, ox, 0, ox + 146 * scale, 180 * scale, (int) (20 * tw), (int) tw, (int) (166 * tw), (int) (181 * tw), null); Page p = b.page(page + k);
            text(g, "Page " + (page + k + 1) + " of " + b.size(), ox, 128 - mc.width("Page " + (page + k + 1) + " of " + b.size()), 15, scale, -1); int i = 0; for (McEngine.DrawLine l : mc.draw(p.text())) { if (i < 16) line(g, l, ox, 16, 29 + i * 9, scale, i >= 14 ? 0xB3261E : -1); i++; }
        } g.dispose(); return out;
    }
    private void text(java.awt.Graphics2D g, String s, int ox, float x, int y, int sc, int force) { line(g, mc.draw(s).get(0), ox, x, y, sc, force); }
    private void line(java.awt.Graphics2D g, McEngine.DrawLine l, int ox, float x, int y, int sc, int force) {
        for (McEngine.Glyph c : l.glyphs()) { var i = mc.glyph(c.cp()); int rgb = force >= 0 ? force : c.color(); for (int py = 0; py < i.h(); py++) for (int px = 0; px < i.w(); px++) { int v = i.argb()[py * i.w() + px]; if (v >>> 24 < 26) continue; g.setColor(new java.awt.Color(rgb)); double sl = c.italic() ? 1 - .25 * (py * i.scale() + i.dy()) : 0; for (float bo = 0; bo <= (c.bold() ? i.bold() : 0); bo += Math.max(.5f, i.bold())) { double gx = x + c.x() + px * i.scale() + sl + bo, gy = y + i.dy() + py * i.scale(); int x0 = ox + (int) Math.round(gx * sc), y0 = (int) Math.round(gy * sc); g.fillRect(x0, y0, ox + (int) Math.round((gx + i.scale()) * sc) - x0, (int) Math.round((gy + i.scale()) * sc) - y0); } } g.setColor(new java.awt.Color(rgb)); int a = ox + Math.round((x + c.x() - 1) * sc), w = Math.round((c.advance() + 1) * sc); if (c.underline()) g.fillRect(a, (y + 8) * sc, w, sc); if (c.strike()) g.fillRect(a, Math.round((y + 3.5f) * sc), w, sc); }
    }

    // ---- the book as an item: its name and description, ready to paste into chat
    private void storeItems() throws IOException { Files.createDirectories(itemFile.getParent()); Path t = itemFile.resolveSibling("_items.tmp"); Files.writeString(t, G.toJson(items)); Files.move(t, itemFile, StandardCopyOption.REPLACE_EXISTING); }
    private JsonObject item(JsonObject in) {
        JsonObject out = new JsonObject(); McEngine f = font(str(in, "font")); String typed = str(in, "name"), style = str(in, "style").isEmpty() ? "small-caps" : str(in, "style"); if (!style.equals("keep")) Lettering.get(style);
        JsonArray a = new JsonArray(); for (Lettering.Style t : Lettering.all()) a.add(itemName(ItemText.name(typed.isBlank() ? "Name" : typed, t.id()), t.id(), t.name(), f)); a.add(itemName(ItemText.name(typed.isBlank() ? "Name" : typed, "keep"), "keep", "As typed", f)); out.add("styles", a);
        ItemText.Name n = ItemText.name(typed, style); out.addProperty("letters", n.letters()); out.addProperty("units", n.units()); out.addProperty("limit", ItemText.NAME); if (n.letters() > 0) out.addProperty("nameCommand", n.command());
        boolean strange = n.text().codePoints().anyMatch(c -> c > 126 && !mc.hasGlyph(c)); if (strange) out.addProperty("strange", true);
        ItemText.Desc d = ItemText.desc(mc, str(in, "desc"), new ItemText.Look(yes(in, "top"), yes(in, "even"), str(in, "gaps").equals("rule"))); JsonArray c = new JsonArray(); d.commands().forEach(c::add); out.add("descCommands", c); if (d.tooLong() != null) out.addProperty("tooLong", d.tooLong());
        JsonArray l = new JsonArray(); l.add(run(n.text(), 0x55FF55, true, f)); JsonArray by = run("by ", 0xAAAAAA, false, f), who = run(str(in, "author").isBlank() ? "you" : str(in, "author"), 0x55FFFF, false, f); float w = f.width("by "); for (int i = 0; i < who.size(); i += 5) { by.add(who.get(i)); by.add(who.get(i + 1).getAsFloat() + w); for (int k = 2; k < 5; k++) by.add(who.get(i + k)); }
        l.add(by); l.add(run("Original", 0xAAAAAA, false, f)); for (String s : d.lines()) l.add(run(s, 0xAAAAAA, true, f)); out.add("tooltip", l); return out;
    }
    private static JsonObject itemName(ItemText.Name n, String id, String label, McEngine f) { JsonObject o = new JsonObject(); o.addProperty("id", id); o.addProperty("name", label); o.addProperty("letters", n.letters()); o.addProperty("units", n.units()); o.add("g", run(n.text(), 0xE9ECE4, false, f)); return o; }
    /** One line of text that never wraps, as the game draws it in a tooltip. */
    private static JsonArray run(String s, int color, boolean italic, McEngine f) { JsonArray a = new JsonArray(); float x = 0; for (int cp : s.codePoints().toArray()) { float w = f.width(Character.toString(cp)); a.add(cp); a.add(x); a.add(w); a.add(color); a.add((italic ? 2 : 0) | 16); x += w; } return a; }

    // ---- Claude's suggestions: nothing changes in a book until you accept
    private JsonObject suggest(String id, Book b, JsonObject in) throws IOException {
        JsonObject s = new JsonObject(); String kind = str(in, "kind"); int p = in.has("page") ? num(in, "page") : 0; s.addProperty("id", UUID.randomUUID().toString().substring(0, 8)); s.addProperty("book", id); s.addProperty("kind", kind); s.addProperty("page", p); s.addProperty("note", str(in, "note"));
        switch (kind) {
            case "replace" -> { String t = b.page(p).text(), f = str(in, "find"); if (f.isEmpty() || t.indexOf(f) < 0) throw new IllegalArgumentException("That text isn't on page " + (p + 1)); if (t.indexOf(f) != t.lastIndexOf(f)) throw new IllegalArgumentException("That text appears more than once on page " + (p + 1) + "; include more of the sentence"); if (b.page(p).locked()) throw new IllegalArgumentException("Page " + (p + 1) + " is locked"); s.addProperty("before", f); s.addProperty("after", str(in, "text")); }
            case "rewrite" -> { int n = in.has("count") ? num(in, "count") : 1; if (n < 1) throw new IllegalArgumentException("count must be at least 1"); StringBuilder q = new StringBuilder(); for (int i = p; i < p + n; i++) { if (b.page(i).locked()) throw new IllegalArgumentException("Page " + (i + 1) + " is locked"); q.append(i > p ? "\n---\n" : "").append(b.page(i).text()); } s.addProperty("count", n); s.addProperty("before", q.toString()); s.addProperty("after", str(in, "text")); }
            case "insert" -> { if (p > b.size()) throw new IndexOutOfBoundsException(); s.addProperty("before", ""); s.addProperty("after", str(in, "text")); }
            default -> throw new IllegalArgumentException("kind must be replace, rewrite or insert");
        }
        if (!kind.equals("replace")) s.addProperty("pages", Book.fromText(mc, str(in, "text")).size()); suggestions.add(s); store(); JsonObject o = new JsonObject(); o.addProperty("suggestion", str(s, "id")); if (s.has("pages")) o.addProperty("pages_when_laid_out", s.get("pages").getAsInt()); o.addProperty("status", "Waiting for the writer to accept or reject it in Quillwright"); return o;
    }
    private void store() throws IOException { Files.writeString(suggestFile, G.toJson(suggestions)); }
    private JsonObject answer(String id, Session se, JsonObject in) throws IOException {
        JsonObject s = null; for (JsonElement e : suggestions) if (str(e.getAsJsonObject(), "id").equals(str(in, "suggestion"))) s = e.getAsJsonObject(); if (s == null || !str(s, "book").equals(id)) throw new IllegalArgumentException("That suggestion has gone"); if ("claude".equals(str(in, "from"))) throw new IllegalArgumentException("Only the writer can accept or reject suggestions");
        Book b = se.book; int p = num(s, "page"); boolean changed = false;
        if (yes(in, "accept")) {
            String before = str(s, "before"), after = str(s, "after"); String moved = "The text has changed since this was suggested, so it can't be applied. Reject it and ask again.";
            if (str(s, "kind").equals("replace")) { int at = -1, pg = p < b.size() ? p : 0; for (int k = 0; k < b.size() && at < 0; k++) { int q = (pg + k) % b.size(); at = b.page(q).text().indexOf(before); if (at >= 0) p = q; } if (at < 0) throw new IllegalArgumentException(moved); Book.Cursor c = b.edit(p, at, at + before.length(), after); if (c == null) throw new IllegalArgumentException("It doesn't fit on that page. Turn Flow on or make room first."); p = c.page(); }
            else { List<Page> q = new ArrayList<>(b.pages()), neu = Book.fromText(mc, after); if (str(s, "kind").equals("rewrite")) { int n = num(s, "count"); if (p + n > q.size() || !IntStream.range(p, p + n).mapToObj(i -> q.get(i).text()).collect(Collectors.joining("\n---\n")).equals(before)) throw new IllegalArgumentException(moved); for (int i = 0; i < n; i++) q.remove(p); } p = Math.min(p, q.size()); if (p < q.size()) q.set(p, q.get(p).detached()); q.addAll(p, neu); b.replacePagesUndoable(q); }
            changed = true;
        }
        suggestions.remove(s); store(); return done(id, se, Math.min(p, b.size() - 1), in, changed);
    }
}
