package quillwright.core;
import java.util.*;
import java.util.regex.*;
/** Centring, dividers and whole books in a layout, all measured with the game's letter widths. */
public final class Craft {
    /** Dividers and symbols offered beside the page. */
    /** The same, already drawn, for the menu in the game. */
    public static final List<String> ORNAMENTS = List.of("\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500", "\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550", "\u2501\u2501\u2501\u2501\u2501\u2501\u2501\u2501\u2501\u2501\u2501\u2501", "\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508\u2508", "\u00b7 \u00b7 \u00b7 \u00b7 \u00b7 \u00b7 \u00b7 \u00b7 \u00b7 \u00b7 \u00b7 \u00b7", "~~~~~~~~~~~~~~~~", "\u2500\u2500\u2500\u2500\u2500 \u2726 \u2500\u2500\u2500\u2500\u2500", "\u2550\u2550\u2550\u2550\u2550 \u2756 \u2550\u2550\u2550\u2550\u2550", "\u22c6\u22c5\u2606\u22c5\u22c6", "\u2766 \u2767", "\u2619", "\u2756", "\u2748", "\u273e", "\u221e", "\u2605", "\u2606", "\u2726", "\u2727", "\u2740", "\u2020", "\u2021", "\u00b6", "\u2042", "\u2767", "\u263d", "\u2600", "\u2694", "\u2620", "\u269c", "\u2654", "\u2655", "\u2665", "\u2666", "\u2660", "\u2663");
    public static final List<String> SYMBOLS = List.of("{\u2500}", "{\u2550}", "{\u2501}", "{\u2504}", "{\u00b7 }", "{~}", "{\u2500} \u2726 {\u2500}", "{\u2550} \u2756 {\u2550}", "\u22c6\u22c5\u2606\u22c5\u22c6", "\u2766 \u2767", "\u2619", "\u2756", "\u2748", "\u273e", "\u221e", "\u2605", "\u2606", "\u2726", "\u2727", "\u2740", "\u2020", "\u2021", "\u00b6", "\u2042", "\u2767", "\u263d", "\u2600", "\u2694", "\u2620", "\u269c", "\u2654", "\u2655", "\u2665", "\u2666", "\u2660", "\u2663");

    /** Spaces that put a line in the middle of the page, to within two pixels. */
    public static String centre(Measurer m, String s) { s = s.strip(); float w = m.width(s); return w >= Measurer.WIDTH ? s : " ".repeat(Math.round((Measurer.WIDTH - w) / 2 / m.width(" "))) + s; }
    /** left text, then spaces, then right text against the page edge. */
    public static String spread(Measurer m, String left, String right) { left = left.stripTrailing(); float gap = Measurer.WIDTH - m.width(left) - m.width(right); return gap < m.width(" ") ? left + "\n" + right(m, right) : left + " ".repeat((int) (gap / m.width(" "))) + right; }
    public static String right(Measurer m, String s) { return " ".repeat(Math.max(0, (int) ((Measurer.WIDTH - m.width(s)) / m.width(" ")))) + s; }
    /** Break a title into balanced centred lines. */
    public static String title(Measurer m, String s) {
        String[] w = s.strip().split("\\s+"); int n = 1; float all = m.width(String.join(" ", w)); while (all / n > Measurer.WIDTH - 8) n++;
        for (; n <= w.length; n++) { List<String> out = new ArrayList<>(); StringBuilder l = new StringBuilder(); float aim = all / n; for (String x : w) { String t = l.isEmpty() ? x : l + " " + x; if (!l.isEmpty() && (m.width(t) > Measurer.WIDTH - 2 || out.size() < n - 1 && m.width(t) - aim > aim - m.width(l.toString()))) { out.add(l.toString()); l = new StringBuilder(x); } else l = new StringBuilder(t); } out.add(l.toString()); if (out.stream().allMatch(x -> m.width(x) <= Measurer.WIDTH)) return String.join("\n", out.stream().map(x -> centre(m, x)).toList()); }
        return s;
    }

    private record Part(String heading, String text) {}
    /** Marks a page that is used exactly as it is, such as a picture. Never reaches the finished book. */
    static final String FIXED = "\u0001";
    /** Around a page that is used exactly as it is, in the writing a book is made from. */
    public static final String PAGE = "<<<page", END_PAGE = ">>>";
    /** The chapters of a piece of writing. Lines inside a ready-made page are never taken for headings. */
    private static List<Part> parts(String text) {
        List<Part> parts = new ArrayList<>(); String head = null; StringBuilder cur = new StringBuilder(); boolean fixed = false;
        for (String l : Book.clean(text).split("\n", -1)) {
            if (l.equals(PAGE)) fixed = true; else if (l.equals(END_PAGE)) fixed = false;
            if (!fixed && l.matches("#+\\s+\\S.*")) { if (head != null || !cur.toString().isBlank()) parts.add(new Part(head, cur.toString().strip())); head = l.replaceFirst("#+\\s+", "").strip(); cur = new StringBuilder(); } else cur.append(l).append('\n');
        }
        if (head != null || !cur.toString().isBlank()) parts.add(new Part(head, cur.toString().strip())); return parts;
    }
    /** A finished book, with the first and last page of each chapter, counted from 0. */
    public record Built(Book book, List<int[]> sections) {}
    public static Built make(Measurer m, Layout w, String title, String author, String date, String text) {
        List<int[]> at = new ArrayList<>(); return new Built(!w.engine.isEmpty() ? own(m, w, title, author, date, text, at) : build(m, w, title, author, date, text, at), at);
    }
    /** A layout that brings its own page maker. Only present where that code is installed. */
    private static Book own(Measurer m, Layout w, String title, String author, String date, String text, List<int[]> at) {
        try { Book b = (Book) Class.forName("quillwright.extra." + w.engine).getMethod("build", Measurer.class, String.class, String.class, String.class, String.class, List.class).invoke(null, m, title, author.isBlank() ? w.author : author, date, text, at); b.tags.put("_writer", w.id); return b; }
        catch (ClassNotFoundException e) { throw new IllegalArgumentException("This layout needs a part that isn't installed here"); } catch (java.lang.reflect.InvocationTargetException e) { if (e.getCause() instanceof RuntimeException r) throw r; throw new IllegalStateException(e.getCause()); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
    /** Plain writing in, finished book out. Lines starting with # are chapters; --- forces a new page. */
    public static Book build(Measurer m, Layout w, String title, String author, String date, String text) {
        return make(m, w, title, author, date, text).book; }
    private static Book build(Measurer m, Layout w, String title, String author, String date, String text, List<int[]> at) {
        Book b = new Book(m); b.name = title.strip(); b.title = Book.shorten(title, Book.MAX_TITLE); b.author = author.isBlank() ? w.author : author.strip(); String by = b.author;
        List<Part> parts = parts(text);
        List<String> out = new ArrayList<>(); StringBuilder c = new StringBuilder();
        boolean named = !by.isBlank(); for (String l : w.cover()) {
            if (l.contains("{date}") && date.isBlank() || !named && (l.contains("{author}") || l.equals("^" + w.byline))) continue; boolean mid = l.startsWith("^"); String s = mid ? l.substring(1) : l;
            if (s.equals("{title}")) s = tint(w.coverCode, title(m, Lettering.convert(b.name, w.cover))); else if (s.equals("{author}")) s = title(m, Lettering.convert(by, w.cover)); else if (s.equals("{date}")) s = centre(m, date(date, w)); else if (s.equals("{top}")) s = Layout.colour(w.ruleCode, w.ornament(m, w.top)); else if (s.equals("{middle}")) s = Layout.colour(w.ruleCode, w.ornament(m, w.middle)); else if (s.equals("{bottom}")) s = Layout.colour(w.ruleCode, w.ornament(m, w.bottom)); else if (mid) s = centre(m, Lettering.convert(s, w.cover)); c.append(s).append('\n');
        }
        String cover = c.toString().replaceAll("\n{4,}", "\n\n\n").stripTrailing(); while (cover.startsWith("\n") && !w.top.isEmpty()) cover = cover.substring(1); while (!m.fits(cover) && cover.contains("\n\n")) cover = cover.replaceFirst("\n\n", "\n"); while (!m.fits(cover) && cover.contains("\n")) cover = cover.substring(0, cover.lastIndexOf('\n')); out.add(cover);
        List<List<String>> laid = new ArrayList<>(); int no = 0; for (Part p : parts) laid.add(chapter(m, w, p, p.heading == null ? 0 : ++no));
        List<String> heads = parts.stream().map(Part::heading).collect(java.util.stream.Collectors.toList()); int[] sizes = laid.stream().mapToInt(List::size).toArray(); out.addAll(directory(m, w, heads, sizes));
        for (List<String> l : laid) { at.add(new int[]{out.size(), out.size() + l.size() - 1}); out.addAll(l); }
        if (!w.closing.isEmpty() && !parts.isEmpty()) { String last = out.get(out.size() - 1), end = closing(m, w); if (!last.startsWith(FIXED) && m.fits(last + "\n" + end)) out.set(out.size() - 1, last + "\n" + end); else out.add(lastPage(m, w)); }
        b.setPages(out.stream().map(x -> x.startsWith(FIXED) ? Page.of(x.substring(1)).withLocked(true) : Page.of(x)).toList()); b.tags.put("_writer", w.id); if (!w.secret) b.tags.put("_layout", w.json.toString()); b.tags.put("_source", text); if (!date.isBlank()) b.tags.put("In-game date", date.strip()); return b;
    }
    private static String tint(String code, String lines) { return code.isEmpty() ? lines : code + lines + "\u00a70"; }
    /** The closing words on a page of their own. */
    private static String lastPage(Measurer m, Layout w) { String r = w.rule(m); return (r.isEmpty() ? "" : r + "\n") + closing(m, w); }
    private static String closing(Measurer m, Layout w) { return String.join("\n", w.closing.stream().map(l -> l.startsWith("^") ? centred(m, Lettering.convert(l.substring(1), w.body)) : l).toList()); }
    private static String centred(Measurer m, String s) { return m.width(s.strip()) > Measurer.WIDTH ? title(m, s) : centre(m, s); }
    /** The directory that sits after the cover. Its own length moves the numbers it lists, so it is made until it settles. */
    private static List<String> directory(Measurer m, Layout w, List<String> heads, int[] sizes) {
        if (heads.stream().filter(Objects::nonNull).count() < 2) return List.of(); for (int n = 1; ; n++) { List<String> dir = directory(m, w, heads, sizes, 1 + n, 1); if (dir.size() < n) dir = directory(m, w, heads, sizes, 1 + n, n); if (dir.size() <= n) return dir; }
    }
    private static String date(String d, Layout w) { StringBuilder b = new StringBuilder(); Matcher x = Pattern.compile("\\d+|\\D+").matcher(d.strip()); while (x.find()) b.append(Character.isDigit(x.group().charAt(0)) ? Lettering.convert(x.group(), w.number) : Lettering.convert(x.group(), w.date)); return b.toString(); }
    /** Chapters already laid out, so that typing in one only lays that one out again. */
    private static final Map<String, List<String>> LAID = new LinkedHashMap<>(64, .75f, true) { @Override protected boolean removeEldestEntry(Map.Entry<String, List<String>> e) { return size() > 400; } };
    private static List<String> chapter(Measurer m, Layout w, Part p, int no) {
        String key = System.identityHashCode(m) + "\n" + w.json + "\n" + (w.numbering.equals("none") ? 0 : no) + "\n" + p.heading + "\n" + p.text; synchronized (LAID) { List<String> l = LAID.get(key); if (l != null) return l; }
        List<String> out = new ArrayList<>(); boolean[] start = {true}; StringBuilder run = new StringBuilder(), page = null;
        for (String l : p.text.split("\n", -1)) {
            if (page == null && l.equals(PAGE)) { if (start[0] || !run.toString().isBlank()) flow(m, w, p.heading, no, run.toString(), start, out); run.setLength(0); page = new StringBuilder(); }
            else if (page != null && l.equals(END_PAGE)) { String x = page.isEmpty() ? "" : page.substring(0, page.length() - 1); if (m.fits(x)) out.add(FIXED + x); page = null; }
            else (page != null ? page : run).append(l).append('\n');
        }
        if (start[0] || !run.toString().isBlank()) flow(m, w, p.heading, no, run.toString(), start, out); String end = endMark(m, w); int z = out.size() - 1; if (!end.isEmpty() && !p.text.isBlank() && z >= 0 && !out.get(z).startsWith(FIXED)) if (m.fits(out.get(z) + "\n\n" + end)) out.set(z, out.get(z) + "\n\n" + end); // the empty line keeps it from being read as a divider under a heading
        out = List.copyOf(out); synchronized (LAID) { LAID.put(key, out); } return out;
    }
    private static String endMark(Measurer m, Layout w) { return w.mark.isEmpty() ? "" : Layout.colour(w.ruleCode, w.ornament(m, w.mark)); }
    private static String lettered(Layout w, String text) { StringBuilder b = new StringBuilder(); for (String l : text.split("\n", -1)) b.append(b.length() > 0 ? "\n" : "").append(l.startsWith(">") ? Lettering.convert(l.substring(1).strip(), w.quote) : Lettering.convert(l, w.body)); return b.toString().replace("?", w.question); }
    /** What stands at the top of a chapter: divider, number and heading, in the layout's order. */
    private static String opening(Measurer m, Layout w, String heading, int no) {
        String rule = w.rule(m); if (heading == null) return rule.isEmpty() ? "" : rule + "\n\n"; StringBuilder b = new StringBuilder(); if (w.above()) b.append(rule).append('\n'); String t = heading;
        if (w.numbering.startsWith("chapter")) b.append(w.headCode()).append(side(m, w, Lettering.convert("Chapter " + (w.numbering.endsWith("I") ? Layout.roman(no) : no), w.heading))).append('\n'); else if (!w.numbering.equals("none")) t = (w.numbering.equals("I") ? Layout.roman(no) : no) + ". " + t;
        String code = w.headCode(); for (String l : side(m, w, Lettering.convert(t, w.heading)).split("\n")) b.append(code).append(l).append('\n'); if (!code.isEmpty()) b.insert(b.length() - 1, "\u00a70"); if (w.below()) b.append(rule).append('\n'); return b.append('\n').toString();
    }
    private static String side(Measurer m, Layout w, String s) { return switch (w.side) { case "left" -> s; case "right" -> String.join("\n", Arrays.stream(title(m, s).split("\n")).map(l -> right(m, l.strip())).toList()); default -> title(m, s); }; }
    private static void flow(Measurer m, Layout w, String heading, int no, String text, boolean[] first, List<String> out) {
        String body = lettered(w, text.strip()), later = w.everyPage ? w.rule(m) + "\n\n" : ""; if (first[0] && !w.initial.isEmpty() && !body.isEmpty() && Lettering.of(body.codePointAt(0)) != null) { int k = Character.charCount(body.codePointAt(0)); body = Lettering.convert(body.substring(0, k), w.initial) + body.substring(k); } boolean start = first[0]; first[0] = false;
        String opening = opening(m, w, heading, no);
        for (String piece : body.split("(?m)^-{3,}[ ]*$\\n?")) { String rest = piece.strip(), lead = ""; if (w.indent) rest = rest.replaceAll("\n[ \\t]*\n+", "\n" + INDENT); if (rest.isEmpty() && !start) continue;
            while (true) {
                String h = start ? opening : later; start = false; String s = h + lead + rest; if (m.fits(s)) { out.add(s.stripTrailing()); break; }
                int min = h.length() + lead.length(), cut = Book.cutPoint(m, s, min); String pg = s.substring(0, cut).stripTrailing();
                if (w.carry && !ends(pg)) while (!m.fits(pg + "--")) { int k = pg.lastIndexOf(' '); if (k <= min) break; pg = pg.substring(0, k).stripTrailing(); }
                if (w.whole && !ends(pg)) { int k = lastEnd(pg, min); if (k > min && m.lineCount(pg.substring(0, k)) >= 7) pg = pg.substring(0, k); }
                String next = s.substring(pg.length()); boolean run = w.carry && !ends(pg) && !next.startsWith("\n"); out.add(run ? pg + "--" : pg); lead = run ? "-- " : ""; rest = w.indent && next.startsWith("\n") ? next.replaceFirst("^\n+", "").stripTrailing() : next.strip(); if (rest.isBlank()) break;
            } }
    }
    private static final String INDENT = "   ";
    private static boolean ends(String s) { return s.isEmpty() || ".!?:\ufe56\"'\u201d".indexOf(s.charAt(s.length() - 1)) >= 0; }
    private static int lastEnd(String s, int min) { for (int i = s.length(); i > min; i--) if (".!?\ufe56".indexOf(s.charAt(i - 1)) >= 0 || i > 1 && "\"\u201d".indexOf(s.charAt(i - 1)) >= 0 && ".!?\ufe56".indexOf(s.charAt(i - 2)) >= 0) if (i == s.length() || Character.isWhitespace(s.charAt(i))) return i; return -1; }
    private static String directoryTitle(Measurer m, Layout w) { return tint(w.headingCode, title(m, Lettering.convert(w.directory, w.directoryHand))); }
    /** The same with dots or dashes leading across to the number. */
    static String spread(Measurer m, String left, String right, String leader) {
        if (leader.isEmpty()) return spread(m, left, right); String l = left.stripTrailing() + " "; float gap = Measurer.WIDTH - m.width(l) - m.width(" " + right); int n = (int) (gap / m.width(leader)); return n < 2 ? spread(m, left, right) : l + leader.repeat(n) + " " + right;
    }
    private static List<String> directory(Measurer m, Layout w, List<String> heads, int[] sizes, int before, int pages) {
        String rule = w.rule(m), head = directoryTitle(m, w) + "\n" + (rule.isEmpty() ? "" : rule + "\n"); List<String> out = new ArrayList<>(); int at = before + 1; List<String> rows = new ArrayList<>();
        for (int i = 0; i < heads.size(); i++) { int n = sizes[i]; if (heads.get(i) != null) { String num = Lettering.convert(String.valueOf(at), w.number) + (w.ranges && n > 1 ? (w.number.equals("superscript") ? "\u2013" : "-") + Lettering.convert(String.valueOf(at + n - 1), w.number) : ""); rows.add(spread(m, Lettering.convert(heads.get(i), w.entry) + (w.comma ? "," : ""), num, w.leader)); } at += n; }
        String gap = rows.size() * 2 <= 11 ? "\n\n" : "\n"; StringBuilder p = new StringBuilder(head); boolean any = false; int left = rows.size();
        for (String r : rows) { String t = p + (any ? gap : "\n") + r; boolean spill = left-- <= pages - out.size() - 1; if ((!m.fits(t) || spill) && any) { out.add(p.toString()); p = new StringBuilder(head).append('\n').append(r); } else p = new StringBuilder(t); any = true; } out.add(p.toString()); return out;
    }

    // ---- reading a finished book back
    /** The same divider, however long its ends or the spaces in it are. */
    private static boolean same(String line, String rule) { String a = line.replaceAll("\u00a7.", "").strip(), b = rule.replaceAll("\u00a7.", "").strip(); if (b.isEmpty()) return false; if (a.equals(b)) return true; a = a.replaceAll("[\\s\u2508\u2500]", ""); return !a.isEmpty() && a.equals(b.replaceAll("[\\s\u2508\u2500]", "")); }
    /** The heading a page opens with, in ordinary letters, or null: words with this writer's divider under them. */
    private static String[] heading(String t, String rule) {
        String[] l = t.split("\n", -1); StringBuilder h = new StringBuilder(); for (int k = 0; k < Math.min(l.length, 5); k++) { if (same(l[k], rule)) { if (k == 0) return null; int e = k + 1; while (e < l.length && l[e].isBlank()) e++; return new String[]{h.toString(), String.join("\n", Arrays.copyOfRange(l, e, l.length))}; } if (l[k].isBlank()) return null; h.append(h.length() > 0 ? " " : "").append(Lettering.plain(l[k].replaceAll("\u00a7.", "")).strip()); } return null;
    }
    /** The heading of a page built with this layout, and the text under it; or null if no chapter starts here. */
    private static String[] heading(String t, Layout w, String rule) {
        if (w.where.equals("below") && w.numbering.equals("none")) return heading(t, rule); String[] l = t.split("\n", -1); int k = 0; if (w.above()) { if (!same(l[0], rule)) return null; k = 1; } List<String> h = new ArrayList<>(); int j = k; boolean closed = false;
        for (; j < Math.min(l.length, k + 14); j++) { if (w.below() && same(l[j], rule)) { closed = true; j++; break; } if (l[j].isBlank()) break; if (!w.below() && !(w.headCode().isEmpty() ? w.heading.equals(Lettering.main(l[j])) || !w.numbering.equals("none") && j == k && l[j].codePoints().noneMatch(c -> Lettering.of(c) != null) : l[j].startsWith(w.headCode()))) return null; h.add(Lettering.plain(l[j].replaceAll("\u00a7.", "")).strip()); }
        if (h.isEmpty() || w.below() && !closed || !w.below() && j < l.length && !l[j].isBlank()) return null; String name = String.join(" ", h); if (w.numbering.startsWith("chapter")) name = name.replaceFirst("(?i)^chapter ([0-9]+|[ivxlc]+) (?=.)", ""); if (w.numbering.equals("1") || w.numbering.equals("I")) name = name.replaceFirst("(?i)^([0-9]+|[ivxlc]+)\\. ", "");
        while (j < l.length && l[j].isBlank()) j++; return new String[]{name, String.join("\n", Arrays.copyOfRange(l, j, l.length))};
    }
    private static boolean isDirectory(Measurer m, Layout w, String t) { return t.startsWith(directoryTitle(m, w) + "\n"); }
    /** Which pages hold the directory: {first, one past the last}. Empty when there is none. */
    private static int[] directoryAt(Measurer m, Layout w, List<Page> ps) { int a = 0; while (a < ps.size() && a < 4 && !isDirectory(m, w, ps.get(a).text())) a++; if (a >= ps.size() || a == 4) return new int[]{0, 0}; int z = a; while (z < ps.size() && isDirectory(m, w, ps.get(z).text())) z++; return new int[]{a, z}; }

    /** Bring the directory up to date with where the chapters are now. Returns how many pages it grew by, or null if nothing changed. */
    public static Integer refresh(Measurer m, Layout w, Book b, int editing) {
        if (!w.engine.isEmpty()) return null; List<Page> ps = b.pages(); int[] d = directoryAt(m, w, ps); if (d[1] == 0 || editing >= d[0] && editing < d[1]) return null;
        List<String> known = parts(b.tags.getOrDefault("_source", "")).stream().map(Part::heading).filter(Objects::nonNull).toList();
        List<String> heads = new ArrayList<>(); List<Integer> from = new ArrayList<>(); String end = w.closing.isEmpty() ? null : lastPage(m, w); int stop = ps.size(); if (end != null && ps.get(stop - 1).text().equals(end)) stop--;
        for (int i = d[1]; i < stop; i++) { String[] h = ps.get(i).locked() ? null : heading(ps.get(i).text(), w, w.rule(m)); if (h != null || i == d[1]) { heads.add(h == null ? null : spelled(h[0], known, w)); from.add(i); } } if (from.isEmpty()) return null;
        int[] sizes = new int[heads.size()]; for (int i = 0; i < sizes.length; i++) sizes[i] = (i + 1 < sizes.length ? from.get(i + 1) : stop) - from.get(i);
        List<String> now = directory(m, w, heads, sizes); if (now.isEmpty() || now.equals(ps.subList(d[0], d[1]).stream().map(Page::text).toList())) return null; b.swapPages(d[0], d[1], now); return now.size() - (d[1] - d[0]);
    }

    /** A heading as the writer spelled it. Lettering with one shape for both sizes can't say which letters were capitals. */
    private static String spelled(String h, List<String> known, Layout w) { for (String k : known) if (k.replaceAll("\\s+", " ").equalsIgnoreCase(h)) return k; return Lettering.caseless(w.heading) ? BookFile.caps(h) : h; }

    /** What a book is made from. note says what was done to get it; stale means the pages were changed and can't be read back. */
    public record Draft(String writer, String title, String author, String date, String text, String note, boolean stale) {}
    /** The writing behind a book, with anything changed on its pages since brought in. */
    public static Draft read(Measurer m, Book b) {
        Layout w = Layout.of(b); String src = b.tags.getOrDefault("_source", ""), title = b.tags.getOrDefault("_title", b.name), date = b.tags.getOrDefault("In-game date", ""); Built was = make(m, w, title, b.author, date, src);
        List<String> now = b.pages().stream().map(Page::text).toList(), then = was.book.pages().stream().map(Page::text).toList(); if (now.size() == then.size() && now.subList(1, now.size()).equals(then.subList(1, then.size()))) return new Draft(w.id, title, b.author, date, src, "", false);
        if (!w.engine.isEmpty()) return new Draft(w.id, title, b.author, date, src, "", true);
        List<Part> old = parts(src); List<List<String>> oldPages = new ArrayList<>(); for (int[] r : was.sections) oldPages.add(then.subList(r[0], r[1] + 1)); String text = write(m, w, b.pages(), old, oldPages, src, true); return new Draft(w.id, title, b.author, date, text, text.strip().equals(src.strip()) ? "" : "Changes you made on the pages have been brought into these boxes.", false);
    }
    /** Any book with headings, as writing that can be built again in a writer's style. */
    public static String convert(Measurer m, Layout w, Book b) { return write(m, w, b.pages(), List.of(), List.of(), b.tags.getOrDefault("_source", ""), false); }

    private static String write(Measurer m, Layout w, List<Page> ps, List<Part> old, List<List<String>> oldPages, String src, boolean known) {
        String rule = w.rule(m); if (!known) ps = ps.stream().map(p -> p.locked() ? p : p.withText(p.text().replaceFirst("^([^\n\u2508]*\\p{L}[^\n\u2508]*?) +(\u2508[^\n]*\u2508)[ ]*(?=\n)", "$1\n$2"))).toList(); // a heading that shares a line with its divider
        if (!known) { // a book from elsewhere may use a divider of its own
            Map<String, Integer> n = new HashMap<>(); for (Page p : ps) { String[] l = p.text().split("\n", -1); for (int k = 0; k < Math.min(l.length, 5); k++) if (Book.isRule(l[k])) { n.merge(l[k].strip(), 1, Integer::sum); break; } } int most = n.getOrDefault(w.rule(m).strip(), 0); for (var e : n.entrySet()) if (e.getValue() > most) { most = e.getValue(); rule = e.getKey(); } }
        String end = w.closing.isEmpty() ? null : closing(m, w); int[] d = directoryAt(m, w, ps); int first = d[1] > 0 ? d[1] : ps.size() > 1 && (known || heading(ps.get(0).text(), rule) == null) ? 1 : 0; int[][] letters = src.isEmpty() ? null : Book.letters(src.replaceAll("(?m)^-{3,}[ ]*$", "\f"));
        List<List<Page>> chapters = new ArrayList<>(); List<String[]> heads = new ArrayList<>();
        boolean listing = false; for (int i = first; i < ps.size(); i++) { Page p = ps.get(i); if (end != null && p.text().equals(lastPage(m, w)) || !known && d[1] == 0 && Book.isList(p.text())) continue; String[] h = p.locked() ? null : known ? heading(p.text(), w, rule) : heading(p.text(), rule);
            if (!known) { // a book from elsewhere: leave its own directory behind, and take a heading repeated on every page as one chapter
                if (h != null) listing = h[0].strip().toLowerCase().matches("(.*\\b)?directory,?|(table of )?contents|index"); else if (listing) listing = Book.isList(p.text()); if (listing) continue; if (h != null && !heads.isEmpty() && heads.get(heads.size() - 1) != null && heads.get(heads.size() - 1)[0].equalsIgnoreCase(h[0])) h = null;
            }
            if (h != null || chapters.isEmpty()) { chapters.add(new ArrayList<>()); heads.add(h); } chapters.get(chapters.size() - 1).add(p); }
        StringBuilder out = new StringBuilder(); boolean[] used = new boolean[old.size()];
        for (int c = 0; c < chapters.size(); c++) {
            List<Page> ch = chapters.get(c); List<String> texts = ch.stream().map(Page::text).toList(); String name = heads.get(c) == null ? null : heads.get(c)[0]; int same = -1, like = -1;
            for (int k = 0; k < old.size(); k++) if (!used[k]) { if (same < 0 && oldPages.get(k).equals(texts)) same = k; if (like < 0 && name != null && old.get(k).heading != null && Lettering.plain(old.get(k).heading).replaceAll("\\s+", " ").equalsIgnoreCase(name)) like = k; }
            int from = same >= 0 ? same : like; if (from >= 0) { used[from] = true; name = old.get(from).heading; } // small capitals can't say which letters were capitals, so the old spelling is kept
            String body; if (same >= 0) body = old.get(same).text; else { body = body(m, w, ch, end, letters, rule, known); if (from < 0 && name != null) name = BookFile.caps(name); }
            if (!known) body = innerHeadings(body, rule);
            if (name != null) out.append("# ").append(name).append("\n\n"); if (!body.isBlank()) out.append(body.strip()).append("\n\n");
        }
        if (known) return out.toString().strip();
        StringBuilder one = new StringBuilder(); String last = null; for (String l : out.toString().split("\n", -1)) { if (l.startsWith("# ")) { if (l.equalsIgnoreCase(last)) continue; last = l; } one.append(l).append('\n'); } return one.toString().replaceAll("\n{3,}", "\n\n").strip();
    }
    /** Headings that stand part of the way down a page, in books whose chapters run on. */
    private static String innerHeadings(String body, String rule) {
        List<String> l = new ArrayList<>(List.of(body.split("\n", -1)));
        for (int i = 1; i < l.size(); i++) if (same(l.get(i), Lettering.plain(rule))) { int a = i; while (a > 0 && i - a < 4 && !l.get(a - 1).isBlank() && !l.get(a - 1).equals(END_PAGE) && !l.get(a - 1).startsWith("# ")) a--; if (a == i || i - a > 3) continue; String h = String.join(" ", l.subList(a, i)).replaceFirst("^> ", ""); if (h.length() > 70 || h.chars().noneMatch(Character::isLetter)) continue; for (int k = i; k >= a; k--) l.remove(k); l.addAll(a, List.of("", "# " + BookFile.caps(h), "")); i = a + 2; }
        return String.join("\n", l);
    }
    /** The running text of one chapter's pages, in ordinary letters. */
    private static String body(Measurer m, Layout w, List<Page> ch, String end, int[][] letters, String rule, boolean known) {
        String mark = known ? endMark(m, w) : ""; StringBuilder b = new StringBuilder(); String prev = null; boolean joined = false;
        for (Page p : ch) {
            if (p.locked()) { b.append(b.length() > 0 ? "\n\n" : "").append(PAGE).append('\n').append(p.text()).append('\n').append(END_PAGE); prev = null; continue; }
            String t = strip(p.text(), known ? w : null, rule); if (end != null && t.endsWith("\n" + end)) t = t.substring(0, t.length() - end.length() - 1); if (!mark.isEmpty() && t.stripTrailing().endsWith("\n" + mark)) { t = t.stripTrailing(); t = t.substring(0, t.length() - mark.length()); } boolean para = known && w.indent && t.startsWith(INDENT); t = t.strip(); if (t.isEmpty()) continue; boolean dash = prev != null && prev.endsWith("--") && t.startsWith("--");
            if (dash) { while (b.length() > 0 && b.charAt(b.length() - 1) == '-') b.setLength(b.length() - 1); t = t.substring(2).strip(); }
            String gap = prev == null ? b.length() > 0 ? "\n\n" : "" : dash ? " " : p.cont() ? p.joint().isEmpty() ? " " : p.joint() : para ? "\n\n" : Book.joint(letters, prev, t); b.append(gap).append(t); prev = t;
        }
        StringBuilder o = new StringBuilder(); String q = w.quote; boolean fixed = false;
        if (known && w.indent) { String x = b.toString().replaceAll("\n" + INDENT + "(?=\\S)", "\n\n"); b = new StringBuilder(x); } if (known && !w.initial.isEmpty() && b.length() > 0) { int c = b.codePointAt(0), k = Lettering.plain(c); if (w.initial.equals(Lettering.of(c))) b.replace(0, Character.charCount(c), Character.toString(Lettering.caseless(w.initial) ? Character.toUpperCase(k) : k)); }
        for (String l : b.toString().replaceAll("[ ]+\n", "\n").replaceAll("\n{3,}", "\n\n").split("\n", -1)) {
            if (o.length() > 0) o.append('\n'); if (l.equals(PAGE)) fixed = true; if (fixed) { o.append(l); if (l.equals(END_PAGE)) fixed = false; continue; }
            String x = Lettering.plain(l).replace(w.question, "?"); boolean quote = !l.isBlank() && l.codePoints().filter(Character::isLetter).count() > 3 && Lettering.main(l).equals(q); o.append(quote ? "> " + x.strip() : x.matches("(#|>|-{3}).*") ? " " + x : x);
        }
        return o.toString();
    }
    /** A page without the heading or divider at its top. */
    static String strip(String t, Layout w, String rule) { String[] h = w == null ? heading(t, rule) : heading(t, w, rule); if (h != null) return h[1]; int e = t.indexOf('\n'); return e >= 0 && same(t.substring(0, e), rule) ? t.substring(e).replaceFirst("^[ \n]*\n", "") : t; }
    /** The page of a chapter on which its nth letter stands. */
    public static int pageOf(Measurer m, Book b, Layout w, int[] section, int letter) { int n = 0; for (int i = section[0]; i <= section[1] && i < b.size(); i++) { Page p = b.page(i); if (p.locked()) continue; n += (int) strip(p.text(), w, w.rule(m)).replaceAll("\u00a7.", "").codePoints().filter(Character::isLetterOrDigit).count(); if (n > letter) return i; } return section[1]; }
}
