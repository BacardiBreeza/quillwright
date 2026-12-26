package quillwright.core;
import java.util.*;
/**
 * A book's name and description as an item on LoTC: the /edit name and /edit desc commands, and the lines the server makes of them.
 * The server starts a new line when the next word would take a line past 50 characters, and each /edit desc carries on from the last line.
 */
public final class ItemText {
    public static final int NAME = 50, LINE = 50, CHAT = 256;
    /** Hidden formatting at the start of an existing line, which the server counts when it adds to that line. */
    static final int JOIN = 4;
    /** Counts towards a line's length but takes up no room, so it can force a new line or fill an empty one. */
    static final String ZERO = "\u200c";
    /** A 5-pixel space that chat does not squash together. (Not U+2800, which shows dots in the game.) */
    static final String BLANK = "\uffa0";
    static final String NAMED = "/edit name ", DESC = "/edit desc ";
    private static final int WIDE = 245; // pixels: a comfortable line in the game's font, about 48 characters
    private ItemText() {}

    /** @param letters characters as you count them; @param units characters as Java counts them, where most fancy letters are two */
    public record Name(String text, int letters, int units) {
        public boolean fits() { return letters <= NAME; }
        public boolean sure() { return units <= NAME; }
        public String command() { return NAMED + text; }
    }
    /** @param style an alphabet, or "keep" to leave the lettering as typed */
    public static Name name(String typed, String style) {
        String s = clean(typed, NAMED).replaceAll("\\s+", " ").strip(); if (!style.equals("keep")) s = Lettering.convert(s, style); return new Name(s, s.codePointCount(0, s.length()), s.length());
    }

    /** @param top a gap above the description; @param even balance the line lengths; @param rule a dotted line for each gap, instead of an invisible one */
    public record Look(boolean top, boolean even, boolean rule) {}
    /** @param lines what the server will show; @param tooLong a word that cannot fit on a line, or null */
    public record Desc(List<String> commands, List<String> lines, String tooLong) {}

    public static Desc desc(Measurer m, String typed, Look look) {
        List<String> lines = new ArrayList<>(); String tooLong = null; boolean even = look.even && !look.rule;
        List<String> in = new ArrayList<>(clean(typed, DESC).lines().map(String::stripTrailing).toList()); while (!in.isEmpty() && in.get(0).isBlank()) in.remove(0); while (!in.isEmpty() && in.get(in.size() - 1).isBlank()) in.remove(in.size() - 1);
        if (in.isEmpty()) return new Desc(List.of(), List.of(), null);
        if (look.top && !look.rule) lines.add("");
        for (String l : in) {
            if (l.isBlank()) { lines.add(""); continue; }
            boolean mid = l.startsWith("^"); String s = keepSpaces(m, mid ? l.substring(1).strip() : l); if (s.isEmpty()) { lines.add(""); continue; } String[] w = s.split(" ");
            for (String x : w) if (x.length() > LINE && tooLong == null) tooLong = x.replace(BLANK, " ").strip();
            for (String x : even ? balance(m, w) : greedy(w)) lines.add(mid ? centre(m, x) : x);
        }
        // Each line is made long enough that the server cannot fit the next word on it.
        List<String> out = new ArrayList<>(); StringBuilder c = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i), t = l.isEmpty() ? gap(look) : l;
            if (!l.isEmpty() && i + 1 < lines.size() && !lines.get(i + 1).isEmpty()) t += ZERO.repeat(Math.max(0, LINE - l.length() - lines.get(i + 1).split(" ")[0].length()));
            if (c.length() > 0 && DESC.length() + c.length() + 1 + t.length() > CHAT) { out.add(DESC + c); c.setLength(0); } if (c.length() > 0) c.append(' '); c.append(t);
        }
        out.add(DESC + c); return new Desc(out, shown(out), tooLong);
    }
    /** The lines the server makes of these commands, run in order on an item with no description. Invisible characters are taken out. */
    public static List<String> shown(List<String> commands) {
        List<String> ls = new ArrayList<>();
        for (String c : commands) {
            String cur = ls.isEmpty() ? null : ls.remove(ls.size() - 1); int extra = cur == null ? 0 : JOIN;
            for (String w : c.substring(DESC.length()).split(" ")) if (cur == null) cur = w; else if (cur.length() + extra + 1 + w.length() <= LINE) cur += " " + w; else { ls.add(cur); cur = w; extra = 0; }
            if (cur != null) ls.add(cur);
        }
        return ls.stream().map(l -> l.replace(ZERO, "")).toList();
    }

    private static String gap(Look k) { return k.rule ? "\u2508".repeat(24) + "\u2748" + "\u2508".repeat(24) : ZERO.repeat(LINE); }
    /** Takes out invisible characters and curly quotes, and a command that was copied along with the text. */
    private static String clean(String s, String command) {
        s = s.replace("\r", "").replace(ZERO, "").replace('\u00a0', ' ').replace('\t', ' ').replace(BLANK, " ").replaceAll("\u00a7.?", "").replaceAll("[\u200b\u200d\u2060\ufeff]", "").replaceAll("[\u2018\u2019]", "'").replaceAll("[\u201c\u201d]", "\"");
        return s.replaceAll("(?m)^ *" + command.strip() + "(?: |$)", "");
    }
    /** Chat turns several spaces into one, so extra ones become blanks of the same width that stay with the next word. */
    private static String keepSpaces(Measurer m, String s) {
        var r = java.util.regex.Pattern.compile("^ +| {2,}").matcher(s); StringBuilder b = new StringBuilder(); while (r.find()) r.appendReplacement(b, blanks(m, r.group().length() * m.width(" "))); return r.appendTail(b).toString();
    }
    private static String blanks(Measurer m, float px) { return BLANK.repeat(Math.max(0, Math.round(px / m.width(BLANK)))); }
    private static String centre(Measurer m, String s) { String b = blanks(m, (WIDE - m.width(s)) / 2); return b.substring(0, Math.max(0, Math.min(b.length(), LINE - s.length()))) + s; }
    private static List<String> greedy(String[] w) { List<String> o = new ArrayList<>(); String c = null; for (String x : w) if (c == null) c = x; else if (c.length() + 1 + x.length() <= LINE) c += " " + x; else { o.add(c); c = x; } if (c != null) o.add(c); return o; }
    /** The fewest lines, as close as possible to one width, without a stub at the end. */
    private static List<String> balance(Measurer m, String[] w) {
        int n = w.length; double[] best = new double[n + 1]; int[] from = new int[n + 1]; Arrays.fill(best, 1e18); best[0] = 0;
        for (int s = 0; s < n; s++) {
            StringBuilder l = new StringBuilder();
            for (int e = s + 1; e <= n; e++) {
                if (e > s + 1) l.append(' '); l.append(w[e - 1]); if (l.length() > LINE && e > s + 1) break;
                double d = WIDE - m.width(l.toString()), k = d < 0 ? 9 * d * d : e < n ? d * d : Math.pow(Math.max(0, d - WIDE * .55), 2); if (best[s] + 1000 + k < best[e]) { best[e] = best[s] + 1000 + k; from[e] = s; }
            }
        }
        LinkedList<String> o = new LinkedList<>(); for (int e = n; e > 0; e = from[e]) o.addFirst(String.join(" ", Arrays.copyOfRange(w, from[e], e))); return o;
    }
}
