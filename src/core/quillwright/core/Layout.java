package quillwright.core;
import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
/**
 * How a book looks: cover, directory, headings, dividers and lettering. A layout is plain data. The ones everyone gets are in
 * layouts.json inside the program; ones a person makes are files in the app's layouts folder.
 */
public final class Layout {
    public final JsonObject json; public final String id, name, group, about, author, engine;
    final String body, heading, cover, entry, number, quote, date, directoryHand, initial;
    final String headingCode, ruleCode, coverCode, side, numbering, where, leader, directory, question, mark;
    final String ruleSpec, top, middle, bottom, byline; final boolean everyPage, comma, ranges, whole, carry, indent; public final boolean secret, mine;
    final List<String> coverLines, closing; private final Map<String, String> drawn = new java.util.concurrent.ConcurrentHashMap<>();

    private Layout(JsonObject j, boolean mine) {
        json = j; this.mine = mine; id = s("id", ""); name = s("name", "Untitled layout"); group = s("group", mine ? "Mine" : ""); about = s("about", ""); author = s("author", ""); engine = s("engine", ""); secret = b("secret");
        body = hand("body", "plain"); heading = hand("heading", "bold"); cover = hand("cover", heading); entry = hand("entry", body); number = hand("number", "plain"); date = hand("date", cover); directoryHand = hand("directory_lettering", cover); initial = s("initial", "").isEmpty() ? "" : hand("initial", "");
        headingCode = code("heading_colour"); ruleCode = code("rule_colour"); coverCode = code("cover_colour"); side = one("heading_side", "centre", "left", "right"); numbering = one("numbering", "none", "1", "I", "chapter 1", "chapter I");
        String custom = s("rule", ""), line = s("line", ""), centre = s("centre", ""), ends = s("ends", ""); int cut = ends.offsetByCodePoints(0, ends.codePointCount(0, ends.length()) / 2);
        ruleSpec = !custom.isEmpty() ? custom : line.isEmpty() ? centre : ends.substring(0, cut) + (centre.isEmpty() ? "{" + line + "}" : "{" + line + "} " + centre + " {" + line + "}") + ends.substring(cut);
        String place = one("rule_where", "below", "above", "both", "none"); where = ruleSpec.isBlank() ? "none" : place; everyPage = b("rule_every_page") && !where.equals("none");
        top = s("frame_top", ""); middle = s("frame_middle", ""); bottom = s("frame_bottom", ""); byline = s("byline", "Written by"); directory = s("directory", "").isBlank() ? "Contents" : s("directory", "").strip(); leader = s("leader", ""); comma = b("comma"); ranges = b("ranges");
        whole = b("whole"); carry = b("carry"); indent = one("paragraphs", "gap", "indent").equals("indent"); mark = s("end_mark", "").strip(); question = s("question", "?"); coverLines = list("cover_lines"); closing = list("closing");
        String q = s("quote", ""); if (q.isEmpty()) q = switch (body) { case "italic" -> "plain"; case "sans" -> "sans-italic"; default -> "italic"; };
        // Without a divider under them, headings are told from the text by their lettering, so quotes may not share it.
        if (!below() && q.equals(heading)) for (String x : List.of("italic", "sans-italic", "bold-italic", "plain")) if (!x.equals(heading) && !x.equals(body)) { q = x; break; } quote = Lettering.get(q).id();
    }
    private String s(String k, String d) { return json.has(k) && json.get(k).isJsonPrimitive() ? json.get(k).getAsString() : d; }
    private boolean b(String k) { return json.has(k) && json.get(k).isJsonPrimitive() && json.get(k).getAsBoolean(); }
    private String hand(String k, String d) { String v = s(k, ""); return Lettering.get(v.isEmpty() ? d : v).id(); }
    private String code(String k) { String v = s(k, ""); return v.matches("[1-9a-e]") ? "\u00a7" + v : ""; }
    private String one(String k, String... of) { String v = s(k, of[0]); for (String x : of) if (x.equals(v)) return x; throw new IllegalArgumentException("A layout can't have " + k + " set to " + v); }
    private List<String> list(String k) { if (!json.has(k)) return List.of(); JsonElement e = json.get(k); if (e.isJsonArray()) { List<String> l = new ArrayList<>(); e.getAsJsonArray().forEach(x -> l.add(x.getAsString())); return l; } String t = e.getAsString().strip(); return t.isEmpty() ? List.of() : Arrays.stream(t.split("\n")).map(x -> x.startsWith("^") || x.isBlank() ? x : "^" + x.strip()).toList(); }

    public static Layout of(JsonObject j, boolean mine) { return new Layout(j, mine); }
    boolean below() { return where.equals("below") || where.equals("both"); }
    boolean above() { return where.equals("above") || where.equals("both"); }
    /** What every heading line begins with: its colour, or bold when nothing else would set it apart from the text. */
    String headCode() { return !headingCode.isEmpty() ? headingCode : !below() && (heading.equals(body) || heading.equals("plain")) ? "\u00a7l" : ""; }
    String rule(Measurer m) { return ruleSpec.isBlank() ? "" : colour(ruleCode, ornament(m, ruleSpec)); }
    static String colour(String code, String s) { return code.isEmpty() || s.isEmpty() ? s : code + s + "\u00a70"; }
    /**
     * A line of ornament. {x} is repeated until the line is full, so "+{-} * {-}+" always reaches both edges.
     * Without braces it is centred. A leading "=" means exactly as written.
     */
    String ornament(Measurer m, String spec) { return drawn.computeIfAbsent(System.identityHashCode(m) + spec, k -> draw(m, spec)); }
    private static final Pattern FILL = Pattern.compile("\\{([^{}]+)\\}");
    public static String draw(Measurer m, String spec) {
        if (spec.isBlank()) return ""; if (spec.startsWith("=")) return spec.substring(1); Matcher f = FILL.matcher(spec); int n = 0; float each = 0; while (f.find()) { n++; each += m.width(f.group(1)); } if (n == 0) { String s = spec.strip(); while (m.width(s) > Measurer.WIDTH && !s.isEmpty()) s = s.substring(0, s.offsetByCodePoints(s.length(), -1)).strip(); return Craft.centre(m, s); }
        float rest = m.width(f.replaceAll("")); int k = each <= 0 ? 0 : Math.max(0, (int) ((Measurer.WIDTH - 1 - rest) / each)); k = Math.min(k, 60); int times = k; String s = f.replaceAll(r -> Matcher.quoteReplacement(r.group(1).repeat(times)));
        while (m.width(s) > Measurer.WIDTH && !s.isEmpty()) s = s.substring(0, s.offsetByCodePoints(s.length(), -1)); s = s.stripTrailing(); int pad = (int) ((Measurer.WIDTH - m.width(s)) / 2 / m.width(" ")); return " ".repeat(Math.max(0, pad)) + s;
    }
    List<String> cover() { if (!coverLines.isEmpty()) return coverLines; return List.of("{top}", "", "^{title}", "", "{middle}", "", "^" + byline, "^{author}", "", "^{date}", "", "{bottom}"); }
    static String roman(int n) { StringBuilder b = new StringBuilder(); int[] v = {100, 90, 50, 40, 10, 9, 5, 4, 1}; String[] r = {"C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"}; for (int i = 0; i < v.length; i++) while (n >= v[i]) { b.append(r[i]); n -= v[i]; } return b.toString(); }

    // ---- the layouts there are
    private static final Map<String, Layout> ALL = new LinkedHashMap<>(); private static JsonObject parts = new JsonObject(); private static Path folder;
    static { try (InputStream in = Layout.class.getResourceAsStream("/quillwright/layouts.json")) { if (in != null) { parts = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject(); for (JsonElement e : parts.remove("layouts").getAsJsonArray()) { Layout l = of(e.getAsJsonObject(), false); ALL.put(l.id, l); } } } catch (IOException e) { throw new UncheckedIOException(e); } }
    /** Dividers, frames and ornaments to choose from when making a layout. */
    public static JsonObject parts() { return parts; }
    /** Reads the person's own layouts. A file that can't be read is left alone and skipped. */
    public static synchronized void open(Path dir) {
        folder = dir; ALL.values().removeIf(l -> l.mine); if (!Files.isDirectory(dir)) return; try (var s = Files.list(dir)) { for (Path p : s.filter(x -> x.toString().endsWith(".json")).sorted().toList()) try { JsonObject j = JsonParser.parseString(Files.readString(p)).getAsJsonObject(); j.addProperty("id", p.getFileName().toString().replaceAll("\\.json$", "")); Layout l = of(j, true); ALL.put(l.id, l); } catch (IOException | RuntimeException ignored) {} } catch (IOException ignored) {}
    }
    public static synchronized List<Layout> all() { List<Layout> l = new ArrayList<>(); for (Layout x : ALL.values()) if (x.mine) l.add(x); for (Layout x : ALL.values()) if (!x.mine) l.add(x); return l; }
    public static synchronized Layout get(String id) { Layout l = ALL.get(id); if (l == null) throw new IllegalArgumentException("That layout isn't on this computer"); return l; }
    /** The layout a book was built with. Books carry a copy, so they open the same on any computer. */
    public static Layout of(Book b) { String own = b.tags.get("_layout"); if (own != null) try { return of(JsonParser.parseString(own).getAsJsonObject(), false); } catch (RuntimeException ignored) {} return get(b.tags.getOrDefault("_writer", "")); }
    /** Keeps a layout as the person's own. An empty id makes a new one. */
    public static synchronized Layout save(JsonObject j) throws IOException {
        if (folder == null) throw new IllegalStateException("No layouts folder"); JsonObject o = j.deepCopy(); String id = o.has("id") ? o.get("id").getAsString() : "", name = o.has("name") ? o.get("name").getAsString().strip() : ""; if (name.isEmpty()) name = "My layout"; if (name.length() > 60) name = name.substring(0, 60); o.addProperty("name", name);
        if (id.isEmpty() || !ALL.containsKey(id) || !ALL.get(id).mine) { String base = BookFile.slug(name).toLowerCase().replace(' ', '-'); id = base; for (int n = 2; ALL.containsKey(id) || Files.exists(folder.resolve(id + ".json")); n++) id = base + "-" + n; o.remove("secret"); }
        o.addProperty("id", id); o.remove("group"); Layout l = of(o, true); Files.createDirectories(folder); Path f = folder.resolve(id + ".json"), t = folder.resolve(id + ".tmp"); Files.writeString(t, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(o)); Files.move(t, f, StandardCopyOption.REPLACE_EXISTING); ALL.put(id, l); return l;
    }
    /** Takes one of the person's own layouts away. Books already made with it keep their copy. */
    public static synchronized void remove(String id) throws IOException { Layout l = get(id); if (!l.mine || l.secret) throw new IllegalArgumentException("That layout can't be deleted here"); Path d = folder.resolve("deleted"); Files.createDirectories(d); Files.move(folder.resolve(id + ".json"), d.resolve(id + ".json"), StandardCopyOption.REPLACE_EXISTING); ALL.remove(id); }
}
