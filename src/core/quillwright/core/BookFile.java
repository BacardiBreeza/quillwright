package quillwright.core;
import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;
/**
 * The library: one readable .json per book. "title", "author" and "pages" match what Scribble and Book Copy
 * read and write; everything extra sits under "quillwright", which they ignore.
 */
public final class BookFile {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public final Path dir;
    public BookFile(Path dir) throws IOException { this.dir = dir; Files.createDirectories(dir); Files.createDirectories(dir.resolve("backups")); }

    public static String slug(String s) {
        String x = java.text.Normalizer.normalize(Lettering.plain(s), java.text.Normalizer.Form.NFKD).replaceAll("[^\\p{Alnum} _-]", "").trim().replaceAll(" +", " ");
        if (x.length() > 60) x = x.substring(0, 60).trim();
        if (x.matches("(?i)con|prn|aux|nul|com[0-9]|lpt[0-9]")) x += " book"; // names Windows keeps for itself
        return x.isEmpty() ? "Untitled" : x;
    }
    /** A book's name from its own first page: the first real words, skipping rules and ornaments, in ordinary letters. */
    public static String guessName(List<String> pages) {
        for (String p : pages) { List<String> w = new ArrayList<>(); for (String l : Lettering.plain(p.replaceAll("\u00a7.", "")).split("\n")) { String x = l.replaceAll("\\s+", " ").strip(); if (x.replaceAll("[^A-Za-z]", "").length() < 2) { if (!w.isEmpty() && !l.isBlank()) break; continue; } if (x.toLowerCase().matches("(written|published|printed|author|by)\\b.*") && !w.isEmpty()) break; w.add(x); if (String.join(" ", w).length() > 60 || w.size() == 3) break; } if (!w.isEmpty()) return Book.shorten(caps(String.join(" ", w).replaceAll("[,.:;]+$", "")), 60); }
        return "Untitled";
    }
    /** Small capitals come back as lower case, so give a title its capitals. */
    static String caps(String s) {
        s = s.strip().replaceAll("\\s+", " "); if (s.isEmpty() || !s.equals(s.toLowerCase())) return s; StringBuilder b = new StringBuilder(); for (String x : s.split(" ")) b.append(b.length() > 0 ? " " : "").append(x.matches("[ivx]{1,5}:?") && !x.equals("i") ? x.toUpperCase() : b.length() > 0 && b.charAt(b.length() - 2) != ':' && x.matches("of|the|and|a|an|in|on|to|de|by|for") ? x : Character.toUpperCase(x.charAt(0)) + x.substring(1)); return b.toString();
    }
    /** Who the cover says wrote it, or blank. */
    public static String guessAuthor(List<String> pages) {
        if (pages.isEmpty()) return ""; Matcher m = Pattern.compile("(?i)written by:?\\s*([^\n]+(?:\n[^\n]*[A-Za-z][^\n]*)?)").matcher(Lettering.plain(pages.get(0).replaceAll("\u00a7.", ""))); return !m.find() ? "" : caps(m.group(1).split("\n")[0].replaceAll("[^\\p{L} .'-]", " ").replaceAll("\\s+", " ").strip());
    }
    private Path file(String id) { if (!id.equals(slug(id)) && !id.matches("[\\p{Alnum} _-]{1,80}")) throw new IllegalArgumentException("Bad book name"); return dir.resolve(id + ".json"); }
    public String freeId(String title) { String b = slug(title), id = b; for (int n = 2; Files.exists(dir.resolve(id + ".json")); n++) id = b + " " + n; return id; }
    public boolean exists(String id) { return Files.exists(file(id)); }
    public long modified(String id) { try { return Files.getLastModifiedTime(file(id)).toMillis(); } catch (IOException e) { return 0; } }

    public static JsonObject toJson(Book b) {
        JsonObject o = new JsonObject(); o.addProperty("title", b.signTitle()); o.addProperty("author", b.author);
        JsonArray pages = new JsonArray(), meta = new JsonArray();
        for (Page p : b.pages()) {
            pages.add(p.text()); JsonObject x = new JsonObject();
            if (p.locked()) x.addProperty("locked", true);
            if (p.cont()) { x.addProperty("cont", true); x.addProperty("joint", p.joint()); if (!p.carry().isEmpty()) x.addProperty("carry", p.carry()); }
            meta.add(x);
        }
        o.add("pages", pages); JsonObject q = new JsonObject(); q.addProperty("version", 2); q.addProperty("name", b.name); q.addProperty("title", b.title); q.addProperty("mode", b.mode.name()); q.addProperty("overflow", b.overflow.name());
        JsonObject t = new JsonObject(); b.tags.forEach(t::addProperty); q.add("tags", t); q.add("pages", meta); o.add("quillwright", q); return o;
    }
    public static Book fromJson(JsonObject o, Measurer m) {
        Book b = new Book(m); b.author = str(o, "author"); List<Page> ps = new ArrayList<>();
        JsonObject q = o.has("quillwright") ? o.getAsJsonObject("quillwright") : new JsonObject();
        JsonArray meta = q.has("pages") ? q.getAsJsonArray("pages") : new JsonArray(), pages = o.has("pages") ? o.getAsJsonArray("pages") : new JsonArray();
        for (int i = 0; i < pages.size(); i++) {
            JsonObject x = i < meta.size() && meta.size() == pages.size() ? meta.get(i).getAsJsonObject() : new JsonObject();
            ps.add(new Page(pages.get(i).getAsString(), x.has("locked"), x.has("cont"), str(x, "joint"), str(x, "carry")));
        }
        if (q.has("name")) { b.name = str(q, "name"); b.title = str(q, "title"); } else { b.name = str(o, "title"); b.title = b.name.length() <= Book.MAX_TITLE ? b.name : ""; }
        if (q.has("mode")) b.mode = Mode.valueOf(str(q, "mode")); if (q.has("overflow")) b.overflow = Overflow.valueOf(str(q, "overflow"));
        if (q.has("tags")) q.getAsJsonObject("tags").entrySet().forEach(e -> b.tags.put(e.getKey(), e.getValue().getAsString()));
        b.setPages(ps); return b;
    }
    private static String str(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }

    public Book load(String id, Measurer m) throws IOException { String s = Files.readString(file(id)); Book b = fromJson(JsonParser.parseString(s).getAsJsonObject(), m); restoreDetails(id, b, s); return b; }

    // ---- details kept beside the book
    // Versions of the in-game mod up to 0.4.0 save a book without its date, notes, author and original writing. A second copy
    // of those is kept in the book's backups folder, which follows the book when it is renamed, and is put back when they go missing.
    private Path details(String id) { return dir.resolve("backups").resolve(id).resolve("_details.dat"); }
    private void remember(String id, Book b, String saved) {
        try { JsonObject o = new JsonObject(), t = new JsonObject(); b.tags.forEach(t::addProperty); o.addProperty("saved", sum(saved)); o.addProperty("author", b.author); o.add("tags", t); Path f = details(id); Files.createDirectories(f.getParent()); Path n = f.resolveSibling("_details.tmp"); Files.writeString(n, GSON.toJson(o)); Files.move(n, f, StandardCopyOption.REPLACE_EXISTING); } catch (IOException ignored) {}
    }
    private static String sum(String s) { return s.length() + "-" + Integer.toHexString(s.hashCode()); }
    private void restoreDetails(String id, Book b, String now) {
        Path f = details(id); if (!Files.exists(f) || !id.equals(b.tags.get("_id"))) return; // only the mod writes _id
        try { JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject(); if (str(o, "saved").equals(sum(now))) return; b.tags.clear(); o.getAsJsonObject("tags").entrySet().forEach(e -> b.tags.put(e.getKey(), e.getValue().getAsString())); b.tags.put("_id", id); b.author = str(o, "author"); } catch (IOException | RuntimeException ignored) {}
    }
    /** Note the details of every book that has none noted yet. */
    public void rememberAll(Measurer m) { try { for (String id : ids()) if (!Files.exists(details(id))) try { String s = Files.readString(file(id)); remember(id, fromJson(JsonParser.parseString(s).getAsJsonObject(), m), s); } catch (IOException | RuntimeException ignored) {} } catch (IOException ignored) {} }

    public void save(String id, Book b) throws IOException {
        Files.createDirectories(dir.resolve("backups"));
        Path f = file(id), t = dir.resolve(id + ".json.tmp"); String want = GSON.toJson(toJson(b)); IOException last = null;
        // Virus scanners and cloud sync can hold a file for a moment, so write, read back, compare, and try again if needed.
        for (int k = 0; k < 6; k++) {
            if (k > 0) try { Thread.sleep(40L << k); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            try {
                Files.writeString(t, want); try { Files.move(t, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); } catch (AtomicMoveNotSupportedException e) { Files.move(t, f, StandardCopyOption.REPLACE_EXISTING); }
                if (Files.readString(f).equals(want)) { remember(id, b, want); return; } last = new IOException("The file on disk did not match what was saved");
            } catch (IOException e) { last = e; }
        }
        throw last;
    }
    /** Is this exact text already in the library? */
    public String same(List<String> pages) {
        try { for (String id : ids()) try { JsonArray a = JsonParser.parseString(Files.readString(file(id))).getAsJsonObject().getAsJsonArray("pages"); if (a != null && a.size() == pages.size()) { boolean eq = true; for (int i = 0; i < pages.size() && eq; i++) eq = a.get(i).getAsString().equals(pages.get(i)); if (eq) return id; } } catch (RuntimeException ignored) {} } catch (IOException ignored) {}
        return null;
    }
    /** Copy the file as it is on disk now. Keeps the newest 60 per book. */
    public void backup(String id) throws IOException {
        Path f = file(id); if (!Files.exists(f)) return; Path d = dir.resolve("backups").resolve(id); Files.createDirectories(d);
        String now = Files.readString(f); List<Path> old = backups(id);
        if (!old.isEmpty() && Files.readString(old.get(0)).equals(now)) return;
        Files.writeString(d.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss")) + ".json"), now);
        for (int i = 59; i < old.size(); i++) Files.deleteIfExists(old.get(i));
    }
    public List<Path> backups(String id) throws IOException {
        Path d = dir.resolve("backups").resolve(id); if (!Files.isDirectory(d)) return List.of();
        try (Stream<Path> s = Files.list(d)) { return s.filter(p -> p.toString().endsWith(".json")).sorted(Comparator.reverseOrder()).collect(Collectors.toList()); }
    }
    /** A copy of whatever is about to be written to an in-game book. Keeps the newest 60. */
    public void backupInGame(Book b) throws IOException {
        Path d = dir.resolve("backups").resolve("_in-game"); Files.createDirectories(d); List<Path> old = backups("_in-game");
        Files.writeString(d.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss-SSS")) + ".json"), GSON.toJson(toJson(b)));
        for (int i = 59; i < old.size(); i++) Files.deleteIfExists(old.get(i));
    }
    /** An in-game book only stores its text. If this text was written by us before, bring back its locks and links. */
    public Book recall(List<String> pages, Measurer m) {
        try {
            List<Path> look = new ArrayList<>(backups("_in-game")); for (String id : ids()) look.add(file(id));
            for (Path f : look) try { Book b = fromJson(JsonParser.parseString(Files.readString(f)).getAsJsonObject(), m); if (b.pages().stream().map(Page::text).toList().equals(pages)) return b; } catch (RuntimeException ignored) {}
        } catch (IOException ignored) {}
        return null;
    }
    /** Give a book a new name: its file and its backups follow. Returns the new id. */
    public String rename(String id, String name) throws IOException {
        String want = slug(name); if (want.equals(id)) return id; String to = want.equalsIgnoreCase(id) ? want : freeId(name);
        Files.move(file(id), file(to)); Path b = dir.resolve("backups").resolve(id); if (Files.isDirectory(b)) try { Files.move(b, dir.resolve("backups").resolve(to)); } catch (IOException ignored) {}
        return to;
    }
    /** Move to backups/deleted rather than erase. */
    public void remove(String id) throws IOException {
        Path d = dir.resolve("backups").resolve("deleted"); Files.createDirectories(d);
        Files.move(file(id), d.resolve(id + " " + System.currentTimeMillis() + ".json")); Files.deleteIfExists(details(id));
    }
    public List<String> ids() throws IOException {
        Files.createDirectories(dir.resolve("backups"));
        try (Stream<Path> s = Files.list(dir)) { return s.filter(p -> p.toString().endsWith(".json")).map(p -> p.getFileName().toString().replaceAll("\\.json$", "")).sorted(String.CASE_INSENSITIVE_ORDER).collect(Collectors.toList()); }
    }
}
