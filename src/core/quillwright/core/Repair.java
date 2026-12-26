package quillwright.core;
import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
/**
 * Mends books damaged by server moves and font changes. Works on a copy; the original is never touched.
 * Only undoes damage that can be undone with certainty. Anything else is counted and listed, not guessed.
 */
public final class Repair {
    public int hiddenPages, hiddenLines, encoding, raw, apostrophes, resets, invisible; public final List<String> damaged = new ArrayList<>(); public int damagedChars;
    public Book book;
    public boolean changed() { return hiddenPages + encoding + raw + apostrophes + resets + invisible > 0; }

    public int lettering, tightened, added; public String narrowed = "";
    public static Repair of(Book src, Measurer m) {
        Repair r = new Repair(); List<Page> in = src.pages(); List<String> t = new ArrayList<>();
        for (int i = 0; i < in.size(); i++) { int n = m.lineCount(in.get(i).text()); if (n > Measurer.MAX_LINES) { r.hiddenPages++; r.hiddenLines += n - Measurer.MAX_LINES; } t.add(in.get(i).locked() ? in.get(i).text() : r.text(in.get(i).text())); r.look(t.get(i), i); }
        Book b = new Book(m); b.name = src.name; b.title = src.title; b.author = src.author; b.tags.putAll(src.tags); b.tags.remove("_id"); r.book = b;
        long over = t.stream().filter(x -> !m.fits(x)).count();
        // Wide letters no longer fit a page. A narrower alphabet puts every page back where it was, so page numbers stay right.
        String main = Lettering.main(String.join("", t)); if (over * 4 > t.size() && !main.equals("plain")) for (String s : new String[]{"sans", "fraktur-bold", "superscript"}) { List<String> q = t.stream().map(x -> Lettering.mend(Lettering.swap(x, main, s), s)).toList(); long left = q.stream().filter(x -> !m.fits(tight(m, x))).count(); if (left * 20 <= t.size()) { t = new ArrayList<>(q.stream().map(x -> align(m, x)).toList()); r.lettering = t.size(); r.narrowed = Lettering.get(s).name(); break; } }
        for (int i = 0; i < t.size(); i++) if (!m.fits(t.get(i)) && !in.get(i).locked()) { String x = tight(m, t.get(i)); if (m.fits(x)) r.tightened++; t.set(i, x); }
        List<Page> out = new ArrayList<>(); for (int i = 0; i < t.size(); i++) { Page p = in.get(i); out.add(new Page(t.get(i), p.locked(), p.cont(), p.joint(), p.cont() ? p.carry() : "")); }
        b.setPages(out); int was = b.size(); for (int i = 0; i < b.size(); i++) if (!b.page(i).locked() && !m.fits(b.page(i).text())) b.relay(i); r.added = b.size() - was; return r;
    }
    /** Win back a line or two without losing a word: doubled spaces, trailing space, then spare blank lines. */
    static String tight(Measurer m, String s) {
        if (m.fits(s)) return s; s = s.replaceAll("[ ]+(?=\n|$)", "").stripTrailing(); if (m.fits(s)) return s;
        s = s.replaceAll("(?<=\\S)[ ]{2,}(?=\\p{L})", " "); if (m.fits(s)) return s;
        String join = s.replaceAll("(?<=[\\p{L},])\n(?=\\p{Ll})", " "); if (m.fits(join)) return join; s = join;
        while (!m.fits(s) && s.contains("\n\n")) { int k = s.lastIndexOf("\n\n"); s = s.substring(0, k) + s.substring(k + 1); } return s;
    }
    /** Lines that were centred or had a number at the right edge are lined up again for the new letter widths. */
    static String align(Measurer m, String s) {
        StringBuilder b = new StringBuilder(); Pattern row = Pattern.compile("^(\\S.*?\\S?),?[ ]{2,}(\\S*\\d\\S*)[ ]*$");
        for (String l : s.split("\n", -1)) { String p = Lettering.plain(l); Matcher q = row.matcher(p); String o = l;
            if (l.startsWith("   ") && m.width(l.strip()) < Measurer.WIDTH - 4 && l.strip().indexOf("   ") < 0) o = Craft.centre(m, l);
            else if (q.matches()) { int k = l.stripTrailing().lastIndexOf(' '); String left = l.substring(0, k).stripTrailing(), rt = l.substring(k + 1).strip(); if (m.width(left) + m.width(rt) + 8 < Measurer.WIDTH) o = Craft.spread(m, left, rt); } b.append(o).append('\n'); }
        return b.substring(0, b.length() - 1);
    }

    String text(String s) {
        String o = s; s = unwrap(s); if (!s.equals(o)) raw++;
        for (int k = 0; k < 3; k++) { String n = decode(s); if (n.equals(s)) break; s = n; }
        String n = s.replaceAll("[\u200b\u200d\u2060\ufeff\u00ad\u0000-\u0009\u000b-\u001f\u007f-\u009f]", ""); invisible += s.length() - n.length(); s = n;
        n = Book.noReset(s); if (!n.equals(s)) resets++; s = n;
        Matcher q = Pattern.compile("(?<=\\p{L})[?\ufffd](?=(?:s|t|re|ve|ll|d|m)\\b)").matcher(s); int c = 0; while (q.find()) c++; if (c > 0) { apostrophes += c; s = q.replaceAll("'"); }
        return s;
    }
    /** Pages stored as raw JSON, or with line breaks written out as backslash-n. */
    private static String unwrap(String s) {
        String t = s.strip(); boolean obj = t.startsWith("{\"") && t.endsWith("}") || t.startsWith("[") && t.endsWith("]") && (t.contains("{\"") || t.contains("\",\"")), str = t.length() > 2 && t.startsWith("\"") && t.endsWith("\"") && t.contains("\\");
        if (obj || str) try { StringBuilder b = new StringBuilder(); flat(JsonParser.parseString(t), b); if (b.length() > 0) return b.toString(); } catch (RuntimeException ignored) {}
        return s.contains("\\n") ? s.replace("\\n", "\n") : s;
    }
    private static void flat(JsonElement e, StringBuilder b) {
        if (e.isJsonPrimitive()) b.append(e.getAsString()); else if (e.isJsonArray()) e.getAsJsonArray().forEach(x -> flat(x, b));
        else if (e.isJsonObject()) { JsonObject o = e.getAsJsonObject(); if (o.has("text")) flat(o.get("text"), b); if (o.has("extra")) flat(o.get("extra"), b); }
    }
    private static final String CP = "\u20ac\u0081\u201a\u0192\u201e\u2026\u2020\u2021\u02c6\u2030\u0160\u2039\u0152\u008d\u017d\u008f\u0090\u2018\u2019\u201c\u201d\u2022\u2013\u2014\u02dc\u2122\u0161\u203a\u0153\u009d\u017e\u0178";
    private static int cp1252(char c) { if (c < 0x80 || c >= 0xa0 && c < 0x100) return c; int i = CP.indexOf(c); return i >= 0 ? 0x80 + i : c < 0xa0 ? c : -1; }
    /** Text saved as UTF-8 but read as Windows-1252: curly quotes that became three odd characters, and so on. */
    private String decode(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            int x = cp1252(s.charAt(i)), n = x >= 0xc2 && x <= 0xc5 ? 1 : x >= 0xe2 && x <= 0xef ? 2 : x >= 0xf0 && x <= 0xf4 ? 3 : 0;
            if (n > 0 && i + n < s.length()) { byte[] y = new byte[n + 1]; y[0] = (byte) x; boolean good = true; for (int k = 1; k <= n; k++) { int z = cp1252(s.charAt(i + k)); good &= z >= 0x80 && z <= 0xbf; y[k] = (byte) z; }
                if (good) { String d = new String(y, StandardCharsets.UTF_8); if (d.indexOf('\ufffd') < 0) { b.append(d); encoding++; i += n; continue; } } }
            b.append(s.charAt(i));
        }
        return b.toString();
    }
    /** Characters that are really gone: their replacement carries no trace of the original. */
    private void look(String s, int page) {
        Matcher m = Pattern.compile("[\ufffd\ue000-\uf8ff]+|(?<=\\p{L})\\?+(?=\\p{L})|\\?{4,}").matcher(s);
        while (m.find()) { damagedChars += m.end() - m.start(); if (damaged.size() < 200) damaged.add("Page " + (page + 1) + ": " + s.substring(Math.max(0, m.start() - 14), Math.min(s.length(), m.end() + 14)).replace('\n', ' ').replaceAll("\u00a7.", "")); }
    }
    public String summary() {
        List<String> p = new ArrayList<>(); if (hiddenPages > 0) p.add("Brought back " + hiddenLines + (hiddenLines == 1 ? " hidden line" : " hidden lines") + " from " + hiddenPages + (hiddenPages == 1 ? " page" : " pages"));
        if (encoding > 0) p.add("fixed " + encoding + " scrambled characters"); if (raw > 0) p.add("unpacked " + raw + " raw pages"); if (lettering > 0) p.add("swapped the wide letters for " + narrowed.toLowerCase() + ", so every page stays where it was"); if (added > 0) p.add("added " + added + (added == 1 ? " page" : " pages")); if (apostrophes > 0) p.add("restored " + apostrophes + " apostrophes"); if (resets > 0) p.add("fixed white text on " + resets + " pages");
        String s = p.isEmpty() ? "No repairs needed" : String.join(", ", p); s = Character.toUpperCase(s.charAt(0)) + s.substring(1) + "."; if (damagedChars > 0) s += " " + damagedChars + (damagedChars == 1 ? " character was" : " characters were") + " already lost and can't be worked out."; return s;
    }
}
