package quillwright.core;
import java.util.*;
/** The Unicode alphabets the game can draw, and conversion between them. Punctuation, dividers and formatting codes are left alone. */
public final class Lettering {
    public record Style(String id, String name, int[] upper, int[] lower, int[] digits) {}
    private static final Map<String, Style> ALL = new LinkedHashMap<>(); private static final Map<Integer, int[]> BACK = new HashMap<>(); // styled -> {plain, style index}
    private static final List<Style> LIST = new ArrayList<>();
    private static final Map<Integer, Integer> HOLES = new HashMap<>(); // letters Unicode keeps outside the maths block
    static {
        int[][] h = {{0x1d455, 0x210e}, {0x1d49d, 0x212c}, {0x1d4a0, 0x2130}, {0x1d4a1, 0x2131}, {0x1d4a3, 0x210b}, {0x1d4a4, 0x2110}, {0x1d4a7, 0x2112}, {0x1d4a8, 0x2133}, {0x1d4ad, 0x211b}, {0x1d4ba, 0x212f}, {0x1d4bc, 0x210a}, {0x1d4c4, 0x2134}, {0x1d506, 0x212d}, {0x1d50b, 0x210c}, {0x1d50c, 0x2111}, {0x1d515, 0x211c}, {0x1d51d, 0x2128}, {0x1d53a, 0x2102}, {0x1d53f, 0x210d}, {0x1d545, 0x2115}, {0x1d547, 0x2119}, {0x1d548, 0x211a}, {0x1d549, 0x211d}, {0x1d551, 0x2124}};
        for (int[] x : h) HOLES.put(x[0], x[1]);
        add("plain", "Normal", "ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz", "0123456789");
        run("sans", "Sans", 0x1d5a0, 0x1d5ba, 0x1d7e2); run("sans-bold", "Sans bold", 0x1d5d4, 0x1d5ee, 0x1d7ec); run("sans-italic", "Sans italic", 0x1d608, 0x1d622, 0x1d7e2); run("sans-bold-italic", "Sans bold italic", 0x1d63c, 0x1d656, 0x1d7ec);
        run("italic", "Serif italic", 0x1d434, 0x1d44e, 0); run("bold", "Serif bold", 0x1d400, 0x1d41a, 0x1d7ce); run("bold-italic", "Serif bold italic", 0x1d468, 0x1d482, 0x1d7ce);
        run("script", "Script", 0x1d49c, 0x1d4b6, 0); run("script-bold", "Script bold", 0x1d4d0, 0x1d4ea, 0x1d7ce); run("fraktur", "Gothic", 0x1d504, 0x1d51e, 0); run("fraktur-bold", "Gothic bold", 0x1d56c, 0x1d586, 0x1d7ce);
        run("double", "Double-struck", 0x1d538, 0x1d552, 0x1d7d8); run("mono", "Typewriter", 0x1d670, 0x1d68a, 0x1d7f6);
        add("small-caps", "Small capitals", "\u1d00\u0299\u1d04\u1d05\u1d07\ua730\u0262\u029c\u026a\u1d0a\u1d0b\u029f\u1d0d\u0274\u1d0f\u1d18\ua7af\u0280\ua731\u1d1b\u1d1c\u1d20\u1d21x\u028f\u1d22", "\u1d00\u0299\u1d04\u1d05\u1d07\ua730\u0262\u029c\u026a\u1d0a\u1d0b\u029f\u1d0d\u0274\u1d0f\u1d18\ua7af\u0280\ua731\u1d1b\u1d1c\u1d20\u1d21x\u028f\u1d22", "0123456789");
        add("superscript", "Tiny raised", "\u1d2c\u1d2e\ua7f2\u1d30\u1d31\ua7f3\u1d33\u1d34\u1d35\u1d36\u1d37\u1d38\u1d39\u1d3a\u1d3c\u1d3e\ua7f4\u1d3f\u02e2\u1d40\u1d41\u2c7d\u1d42\u02e3\u02b8\u1dbb", "\u1d43\u1d47\u1d9c\u1d48\u1d49\u1da0\u1d4d\u02b0\u2071\u02b2\u1d4f\u02e1\u1d50\u207f\u1d52\u1d56\ud801\udfa5\u02b3\u02e2\u1d57\u1d58\u1d5b\u02b7\u02e3\u02b8\u1dbb", "\u2070\u00b9\u00b2\u00b3\u2074\u2075\u2076\u2077\u2078\u2079");
        run("fullwidth", "Wide", 0xff21, 0xff41, 0xff10); circle(); add("bracketed", "Bracketed", seq(0x1f110), seq(0x249c), "0123456789");
        add("squared", "Squared", seq(0x1f130), seq(0x1f130), "0123456789"); add("circled-dark", "Circled, dark", seq(0x1f150), seq(0x1f150), "0123456789"); add("squared-dark", "Squared, dark", seq(0x1f170), seq(0x1f170), "0123456789");
        int[][] extra = {{0x1da6, 'i'}, {0x1d60, 'q'}, {0x01eb, 'q'}, {0x0493, 'f'}, {0xa7b0, 'k'}}; for (int[] e : extra) BACK.putIfAbsent(e[0], new int[]{e[1], index(e[0] == 0x01eb || e[0] == 0x0493 ? "small-caps" : "superscript")});
    }
    private static String seq(int start) { StringBuilder b = new StringBuilder(); for (int i = 0; i < 26; i++) b.appendCodePoint(HOLES.getOrDefault(start + i, start + i)); return b.toString(); }
    private static String nums(int start) { if (start == 0) return "0123456789"; StringBuilder b = new StringBuilder(); for (int i = 0; i < 10; i++) b.appendCodePoint(start + i); return b.toString(); }
    private static void run(String id, String name, int u, int l, int d) { add(id, name, seq(u), seq(l), nums(d)); }
    private static void circle() { add("circled", "Circled", seq(0x24b6), seq(0x24d0), "\u24ea\u2460\u2461\u2462\u2463\u2464\u2465\u2466\u2467\u2468"); }
    private static void add(String id, String name, String u, String l, String d) {
        Style s = new Style(id, name, u.codePoints().toArray(), l.codePoints().toArray(), d.codePoints().toArray()); int k = LIST.size(); LIST.add(s); ALL.put(id, s);
        for (int i = 0; i < 26; i++) { BACK.putIfAbsent(s.lower[i], new int[]{'a' + i, k}); BACK.putIfAbsent(s.upper[i], new int[]{'A' + i, k}); } for (int i = 0; i < 10; i++) if (s.digits[i] > 127) BACK.putIfAbsent(s.digits[i], new int[]{'0' + i, k});
    }
    private static int index(String id) { return LIST.indexOf(ALL.get(id)); }
    public static List<Style> all() { return Collections.unmodifiableList(LIST); }
    public static Style get(String id) { Style s = ALL.get(id); if (s == null) throw new IllegalArgumentException("Unknown lettering " + id); return s; }

    /** The ordinary letter behind a styled one, or the character itself. */
    public static int plain(int c) { if (c < 128) return c; int[] b = BACK.get(c); if (b != null) return b[0]; return c >= 0xff01 && c <= 0xff5e ? c - 0xfee0 : c; }
    public static String plain(String s) { StringBuilder b = new StringBuilder(); s.codePoints().forEach(c -> b.appendCodePoint(plain(c))); return b.toString(); }
    /** Which alphabet a letter is from, or null if it is not a letter. */
    public static String of(int c) { int[] b = BACK.get(c); return b == null || !Character.isLetter(b[0]) ? null : LIST.get(b[1]).id; }
    /** An alphabet with one shape for capitals and small letters alike. */
    public static boolean caseless(String style) { Style t = get(style); return t.upper[0] == t.lower[0]; }
    /** The alphabet most of the text is in. */
    public static String main(String s) {
        Map<String, Integer> n = new HashMap<>(); each(s, (c, code) -> { String k = code ? null : of(c); if (k != null) n.merge(k, 1, Integer::sum); return c; }); return n.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("plain");
    }
    private interface Each { int map(int c, boolean code); }
    private static String each(String s, Each f) { StringBuilder b = new StringBuilder(); boolean code = false; for (int c : s.codePoints().toArray()) { if (code) { b.appendCodePoint(c); code = false; f.map(c, true); continue; } if (c == '\u00a7') code = true; b.appendCodePoint(f.map(c, code)); } return b.toString(); }
    private static int to(Style t, int p) { return p >= 'a' && p <= 'z' ? t.lower[p - 'a'] : p >= 'A' && p <= 'Z' ? t.upper[p - 'A'] : p >= '0' && p <= '9' ? t.digits[p - '0'] : p; }
    /** Put every letter and number into one alphabet. */
    public static String convert(String s, String style) { Style t = get(style); return each(s, (c, code) -> code ? c : to(t, plain(c))); }
    /** Words that are partly in `style` and partly normal letters are finished off in `style`. */
    public static String mend(String s, String style) {
        StringBuilder b = new StringBuilder(); for (String w : s.split("(?<=[\\s-])|(?=[\\s-])")) { boolean a = false, p = false; for (int c : w.codePoints().toArray()) { String k = of(c); if (style.equals(k)) a = true; else if ("plain".equals(k)) p = true; } b.append(a && p && w.indexOf('\u00a7') < 0 ? convert(w, style) : w); } return b.toString();
    }
    /** Change only letters now in `from` (and wide or plain punctuation and numbers that go with them), so headings in other alphabets stay. */
    public static String swap(String s, String from, String style) {
        Style t = get(style); int f = index(from); boolean wide = from.equals("fullwidth");
        return each(s, (c, code) -> { if (code) return c; int[] b = BACK.get(c); if (b != null && b[1] == f) return to(t, b[0]); if (wide && c >= 0xff01 && c <= 0xff5e) return to(t, c - 0xfee0); return c >= '0' && c <= '9' && from.equals("plain") ? to(t, c) : c; });
    }
}
