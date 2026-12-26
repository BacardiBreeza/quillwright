package quillwright.core;
import java.util.*;
/** The book being edited. Every change goes through here, for the app, the mod and Claude alike. */
public final class Book {
    public record Cursor(int page, int offset) {}
    private record Snapshot(List<Page> pages, Cursor before) {}

    /** name: what the library calls it, any length. title: what goes on the signed book, at most 15 characters; blank means use the name. */
    public String name = "", title = "", author = "";
    public static final int MAX_TITLE = 15;
    /** The title to sign with. */
    public String signTitle() { return title.isBlank() ? shorten(name, MAX_TITLE) : title; }
    /** Cut at a word where possible. */
    public static String shorten(String s, int max) { s = s.strip(); if (s.length() <= max) return s; int k = s.lastIndexOf(' ', max); return s.substring(0, k >= max / 2 ? k : max).strip(); }
    public Mode mode = Mode.AUTO;
    public Overflow overflow = Overflow.NEW_PAGE;
    public final Map<String, String> tags = new LinkedHashMap<>();
    private List<Page> pages = new ArrayList<>(List.of(Page.BLANK));
    private final Measurer m;
    private final Deque<Snapshot> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private long lastTyped; private Cursor lastCursor;

    public Book(Measurer m) { this.m = m; }
    public List<Page> pages() { return Collections.unmodifiableList(pages); }
    public Page page(int i) { return pages.get(i); }
    public int size() { return pages.size(); }
    public void setPages(List<Page> p) {
        pages = new ArrayList<>(p.isEmpty() ? List.of(Page.BLANK) : p);
        if (pages.get(0).cont()) pages.set(0, pages.get(0).detached());
        undo.clear(); redo.clear(); lastCursor = null;
    }
    public void replacePagesUndoable(List<Page> p) {
        push(null); pages = new ArrayList<>(p.isEmpty() ? List.of(Page.BLANK) : p); pages.set(0, pages.get(0).cont() ? pages.get(0).detached() : pages.get(0));
    }

    // ---- undo
    private void push(Cursor at) {
        undo.push(new Snapshot(List.copyOf(pages), at)); redo.clear(); lastCursor = null;
        while (undo.size() > 500) undo.removeLast();
    }
    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }
    public Cursor undo() { return step(undo, redo); }
    public Cursor redo() { return step(redo, undo); }
    private Cursor step(Deque<Snapshot> from, Deque<Snapshot> to) {
        if (from.isEmpty()) return null;
        Snapshot s = from.pop(); to.push(new Snapshot(List.copyOf(pages), s.before)); pages = new ArrayList<>(s.pages); lastCursor = null;
        if (s.before == null) return new Cursor(0, 0);
        int p = Math.min(s.before.page, pages.size() - 1); return new Cursor(p, Math.min(s.before.offset, pages.get(p).text().length()));
    }

    // ---- editing
    /** Replace [start,end) on a page. Returns the new cursor, or null if the edit was refused. */
    public Cursor edit(int page, int start, int end, String with) {
        Page p = pages.get(page); with = clean(with);
        start = outsideCode(p.text(), start, false); end = Math.max(start, outsideCode(p.text(), end, true));
        String next = p.text().substring(0, start) + with + p.text().substring(end);
        boolean grows = !m.fits(next) && next.length() > p.text().length() - (end - start);
        if (grows && !with.isEmpty() && (p.locked() || mode == Mode.VANILLA)) return null;
        long now = System.currentTimeMillis();
        boolean typing = with.length() <= 1 && end - start <= 1 && !with.equals("\n");
        Cursor at = new Cursor(page, start);
        if (!(typing && now - lastTyped < 1200 && lastCursor != null && lastCursor.page == page && (lastCursor.offset == start || lastCursor.offset == end))) push(new Cursor(page, end));
        pages.set(page, p.withText(next));
        Cursor c = new Cursor(page, start + with.length());
        if (mode == Mode.AUTO && !p.locked()) c = reflow(page, c);
        lastTyped = now; lastCursor = typing ? c : null;
        return c;
    }
    /** Replace a run of text that may cross pages; used for selections over a page break. */
    public Cursor editAcross(int fromPage, int from, int toPage, int to, String with) {
        if (fromPage == toPage) return edit(fromPage, from, to, with);
        for (int i = fromPage; i <= toPage; i++) if (pages.get(i).locked()) return null;
        from = outsideCode(pages.get(fromPage).text(), from, false); to = outsideCode(pages.get(toPage).text(), to, true);
        push(new Cursor(toPage, to));
        String merged = pages.get(fromPage).text().substring(0, from) + clean(with) + pages.get(toPage).text().substring(to);
        boolean nextCont = toPage + 1 < pages.size() && pages.get(toPage + 1).cont();
        pages.set(fromPage, pages.get(fromPage).withText(merged));
        for (int i = toPage; i > fromPage; i--) pages.remove(i);
        if (!nextCont && fromPage + 1 < pages.size() && pages.get(fromPage + 1).cont()) pages.set(fromPage + 1, pages.get(fromPage + 1).detached());
        Cursor c = new Cursor(fromPage, from + clean(with).length());
        return mode == Mode.BUTTON ? c : reflow(fromPage, c);
    }
    /** Blank pages before index `at`; everything from there shifts along, contents untouched. */
    public Cursor insertPages(int at, int count) {
        push(new Cursor(Math.min(at, pages.size() - 1), 0)); breakBefore(at);
        for (int i = 0; i < count; i++) pages.add(at, Page.BLANK);
        return new Cursor(at, 0);
    }
    public Cursor deletePages(int from, int count) {
        push(new Cursor(from, 0)); breakBefore(from + count);
        for (int i = 0; i < count && from < pages.size(); i++) pages.remove(from);
        if (pages.isEmpty()) pages.add(Page.BLANK);
        return new Cursor(Math.min(from, pages.size() - 1), 0);
    }
    public Cursor movePage(int from, int to) {
        push(new Cursor(from, 0)); breakBefore(from); breakBefore(from + 1);
        Page p = pages.remove(from); breakBefore(to); pages.add(to, p); return new Cursor(to, 0);
    }
    public void setLocked(int i, boolean locked) {
        push(new Cursor(i, 0)); if (locked) breakBefore(i + 1); pages.set(i, pages.get(i).withLocked(locked));
    }
    /** Hard page break at the cursor: what follows starts its own page and never flows back. */
    public Cursor splitAt(int i, int offset) {
        Page p = pages.get(i); if (p.locked()) return null;
        offset = outsideCode(p.text(), offset, false);
        push(new Cursor(i, offset)); breakBefore(i + 1);
        String a = p.text().substring(0, offset), b = p.text().substring(offset), carry = active(a);
        if (a.endsWith("\n")) a = a.substring(0, a.length() - 1); else if (b.startsWith("\n")) b = b.substring(1);
        pages.set(i, p.withText(a)); pages.add(i + 1, Page.of(carry + b)); return new Cursor(i + 1, carry.length());
    }
    /** Link a page to the one before it so text flows between them. */
    public Cursor joinToPrevious(int i) {
        if (i == 0 || pages.get(i).locked() || pages.get(i - 1).locked()) return null;
        push(new Cursor(i, 0)); link(i); return reflow(i, new Cursor(i, 0));
    }
    public Cursor unlink(int i) { push(new Cursor(i, 0)); breakBefore(i); return new Cursor(i, 0); }

    /** The push button: move everything that does not fit on this page along. */
    public Cursor pushOverflow(int i, Cursor c) {
        if (pages.get(i).locked() || m.fits(pages.get(i).text())) return c;
        push(c); return reflow(i, c);
    }
    public Cursor pushAll(Cursor c) {
        push(c);
        for (int i = 0; i < pages.size(); i++) if (!pages.get(i).locked() && !m.fits(pages.get(i).text())) c = reflow(i, c);
        return c;
    }
    public int replaceAll(String find, String with, boolean matchCase, boolean wholeWord) {
        if (find.isEmpty()) return 0;
        String rx = java.util.regex.Pattern.quote(find); if (wholeWord) rx = "(?<![\\p{L}\\p{N}])" + rx + "(?![\\p{L}\\p{N}])";
        var pat = java.util.regex.Pattern.compile(rx, matchCase ? 0 : java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
        int n = 0; List<Page> next = new ArrayList<>(pages);
        for (int i = 0; i < next.size(); i++) {
            if (next.get(i).locked()) continue;
            var mt = pat.matcher(next.get(i).text()); int k = 0; while (mt.find()) k++;
            if (k > 0) { n += k; next.set(i, next.get(i).withText(mt.replaceAll(java.util.regex.Matcher.quoteReplacement(clean(with))))); }
        }
        if (n == 0) return 0;
        push(new Cursor(0, 0)); pages = next;
        if (mode != Mode.BUTTON) for (int i = 0; i < pages.size(); i++) if (!pages.get(i).locked() && !m.fits(pages.get(i).text())) reflow(i, new Cursor(i, 0));
        return n;
    }
    /** Straighten quotes and strip characters that come in from Docs and Discord. Returns pages changed. */
    public int tidy() {
        List<Page> next = new ArrayList<>(pages); int n = 0;
        for (int i = 0; i < next.size(); i++) { Page p = next.get(i); if (p.locked()) continue; String t = tidyText(p.text()); if (!t.equals(p.text())) { next.set(i, p.withText(t)); n++; } }
        if (n > 0) { push(new Cursor(0, 0)); pages = next; if (mode == Mode.AUTO) for (int i = 0; i < pages.size(); i++) if (!pages.get(i).locked() && !m.fits(pages.get(i).text())) reflow(i, new Cursor(i, 0)); }
        return n;
    }

    /** Backspace at offset: over a page join it takes a character from the page before. */
    public Cursor backspace(int page, int offset) {
        Page p = pages.get(page); int cl = page > 0 && p.cont() ? p.carryLen() : 0;
        if (offset > cl && prev(p.text(), offset) < offset) return edit(page, prev(p.text(), offset), offset, "");
        if (page == 0) return null;
        Page q = pages.get(page - 1); int end = q.text().length();
        if (!p.cont()) { if (p.text().isEmpty() && !p.locked()) deletePages(page, 1); return new Cursor(page - 1, end); }
        return editAcross(page - 1, p.joint().isEmpty() ? prev(q.text(), end) : end, page, cl, p.joint().length() > 1 ? "\n" : "");
    }
    public Cursor deleteForward(int page, int offset) {
        Page p = pages.get(page); if (offset < p.text().length()) return edit(page, offset, next(p.text(), offset), "");
        if (page + 1 >= pages.size() || !pages.get(page + 1).cont()) return null;
        Page q = pages.get(page + 1); int cl = q.carryLen();
        return editAcross(page, offset, page + 1, q.joint().isEmpty() ? next(q.text(), cl) : cl, q.joint().length() > 1 ? "\n" : "");
    }
    /** Offset of the character before i, stepping over hidden formatting codes. */
    public static int prev(String t, int i) {
        while (i >= 2 && t.charAt(i - 2) == '\u00a7') i -= 2; if (i <= 0) return 0;
        i -= i >= 2 && Character.isSurrogatePair(t.charAt(i - 2), t.charAt(i - 1)) ? 2 : 1; return i;
    }
    public static int next(String t, int i) {
        while (i + 1 < t.length() && t.charAt(i) == '\u00a7') i += 2; if (i >= t.length()) return t.length();
        return i + (i + 1 < t.length() && Character.isSurrogatePair(t.charAt(i), t.charAt(i + 1)) ? 2 : 1);
    }
    public static int wordLeft(String t, int i) { while (i > 0 && Character.isWhitespace(t.charAt(i - 1))) i--; while (i > 0 && !Character.isWhitespace(t.charAt(i - 1))) i--; return i; }
    public static int wordRight(String t, int i) { while (i < t.length() && !Character.isWhitespace(t.charAt(i))) i++; while (i < t.length() && Character.isWhitespace(t.charAt(i))) i++; return i; }

    /** Change the lettering of pages [from, to). With keep, only the main alphabet changes, so headings and titles stay as they are. Returns pages changed. */
    public int letter(int from, int to, String style, boolean keep) {
        StringBuilder all = new StringBuilder(); for (int i = from; i < to; i++) all.append(pages.get(i).text()); String main = Lettering.main(all.toString()); List<Page> next = new ArrayList<>(pages); int n = 0;
        for (int i = from; i < to; i++) { Page p = next.get(i); if (p.locked()) continue; String t = keep ? Lettering.swap(p.text(), main, style) : Lettering.convert(p.text(), style); if (!t.equals(p.text())) { String top = keep ? Lettering.swap(p.carry(), main, style) : Lettering.convert(p.carry(), style); next.set(i, new Page(t, p.locked(), p.cont(), p.joint(), top)); n++; } }
        if (n == 0) return 0; push(new Cursor(from, 0)); pages = next;
        if (mode != Mode.BUTTON) for (int i = 0; i < pages.size(); i++) if (!pages.get(i).locked() && (pages.get(i).cont() || !m.fits(pages.get(i).text()))) reflow(i, new Cursor(i, 0));
        return n;
    }

    // ---- flow
    private void breakBefore(int i) { if (i > 0 && i < pages.size() && pages.get(i).cont()) pages.set(i, pages.get(i).detached()); }
    private void link(int i) {
        Page p = pages.get(i); if (p.cont()) return;
        String a = pages.get(i - 1).text(), b = p.text();
        pages.set(i, new Page(b, false, true, a.isEmpty() || b.isEmpty() ? "" : jointFor(a, b), ""));
    }
    /** Two pages with no recorded link: a sentence running on gets a space, otherwise a new line. */
    static String jointFor(String a, String b) {
        if (Character.isWhitespace(a.charAt(a.length() - 1)) || Character.isWhitespace(b.charAt(0))) return "";
        return runsOn(a, b) ? " " : "\n";
    }
    /** Does a sentence carry on from the end of a to the start of b? Looks at the letters behind any styled lettering. */
    static boolean runsOn(String a, String b) {
        a = Lettering.plain(a.replaceAll("\u00a7.", "")).stripTrailing(); b = b.replaceAll("\u00a7.", "").stripLeading(); if (a.isEmpty() || b.isEmpty()) return false;
        char x = a.charAt(a.length() - 1); int first = b.codePointAt(0), y = Lettering.plain(first); if (x == ',') return true;
        return ".!?:;\"')]\ufe56\u2026".indexOf(x) < 0 && Character.isLowerCase(y);
    }
    /** Re-lay a run of linked pages. The cursor keeps its place in the text. */
    private Cursor reflow(int i, Cursor c) {
        int head = i; while (head > 0 && pages.get(head).cont()) head--;
        int tail = i + 1; while (tail < pages.size() && pages.get(tail).cont()) tail++;
        StringBuilder all = new StringBuilder(); int pos = -1;
        for (int k = head; k < tail; k++) {
            Page p = pages.get(k); if (k > head) all.append(p.joint());
            if (c != null && c.page == k) pos = all.length() + Math.max(0, c.offset - (k > head ? p.carryLen() : 0));
            all.append(k > head ? p.body() : p.text());
        }
        List<Page> out = layout(all.toString(), pages.get(head), divider(head, tail));
        if (out.size() > tail - head && overflow == Overflow.NEXT_PAGE && tail < pages.size() && !pages.get(tail).locked()) {
            link(tail); return reflow(head, pos < 0 ? c : at(head, pos));
        }
        int grew = out.size() - (tail - head);
        for (int k = tail - 1; k >= head; k--) pages.remove(k);
        pages.addAll(head, out);
        if (pos >= 0) return at(head, pos);
        return c == null || c.page < tail ? c : new Cursor(c.page + grew, c.offset);
    }
    /** Lay one run of linked pages out again, without an undo step. */
    void relay(int i) { if (!pages.get(i).cont()) reflow(i, null); }
    /** Turn a position in the joined text back into page and offset. */
    private Cursor at(int head, int pos) {
        int start = 0;
        for (int k = head; ; k++) {
            Page p = pages.get(k); int cl = k > head ? p.carryLen() : 0, len = p.text().length() - cl;
            boolean last = k + 1 >= pages.size() || !pages.get(k + 1).cont();
            if (last || pos < start + len || pos == start + len && !pages.get(k + 1).joint().isEmpty()) return new Cursor(k, cl + Math.max(0, Math.min(len, pos - start)));
            start += len + pages.get(k + 1).joint().length();
        }
    }
    /** What a run repeats at the top of its pages: what its linked pages already have, or what the book uses. */
    private String divider(int head, int tail) {
        for (int k = head + 1; k < tail; k++) if (!pages.get(k).carry().isEmpty()) return pages.get(k).divider();
        return tail - head > 1 ? "" : tags.getOrDefault(DIVIDER, "");
    }
    /** Tag holding the divider this book puts at the top of every page, if it has one. */
    static final String DIVIDER = "_divider";
    private List<Page> layout(String text, Page head) { return layout(text, head, ""); }
    private List<Page> layout(String text, Page head, String divider) {
        List<Page> out = new ArrayList<>(); String carry = "", joint = "", rest = text;
        while (true) {
            String full = carry + rest; int cl = carry.length();
            boolean first = out.isEmpty();
            if (m.fits(full)) { out.add(new Page(full, false, first ? head.cont() : true, joint, carry)); return out; }
            int cut = cutPoint(m, full, cl), end = cut, from = cut; String j = "";
            if (end > cl && full.charAt(end - 1) == ' ') { end--; j = " "; }
            else if (end > cl && full.charAt(end - 1) == '\n') { end--; j = "\n"; if (from < full.length() && full.charAt(from) == '\n') { from++; j = "\n\n"; } }
            String page = full.substring(0, end);
            out.add(new Page(page, false, first ? head.cont() : true, joint, carry));
            carry = divider + active(page); joint = j; rest = full.substring(from);
        }
    }
    /** Where the next page starts: always at the start of one of the game's own lines. */
    static int cutPoint(Measurer m, String s, int min) {
        List<int[]> lines = m.lines(s.length() > 4096 ? s.substring(0, 4096) : s);
        for (int k = Math.min(Measurer.MAX_LINES, lines.size() - 1); k > 0; k--) {
            int cut = lines.get(k)[0]; if (cut <= min) break;
            String page = s.substring(0, cut);
            if (page.endsWith("\n") || page.endsWith(" ")) page = page.substring(0, page.length() - 1);
            if (m.fits(page)) return cut;
        }
        int cut = Math.min(s.length(), Measurer.MAX_CHARS); // one line longer than a page can hold in characters
        while (cut > min + 1 && !m.fits(s.substring(0, cut))) cut--;
        cut = Math.max(cut, min + 1); return cut < s.length() && Character.isSurrogatePair(s.charAt(cut - 1), s.charAt(cut)) ? cut - 1 > min ? cut - 1 : cut + 1 : cut; // never half a letter
    }
    /** Formatting codes still active at the end of s. */
    static String active(String s) {
        int[] f = {0, 0}; for (int i = 0; i + 1 < s.length(); i++) if (s.charAt(i) == '\u00a7') state(f, s.charAt(++i)); return codes(f[0], f[1]);
    }
    private static final String COLOURS = "0123456789abcdef", STYLES = "klmno";
    private static void state(int[] f, char k) { // f[0]: colour + 1, or 0 for plain ink; f[1]: style bits
        k = Character.toLowerCase(k); int c = COLOURS.indexOf(k), t = STYLES.indexOf(k);
        if (c > 0) { f[0] = c + 1; f[1] = 0; } else if (c == 0 || k == 'r') { f[0] = 0; f[1] = 0; } else if (t >= 0) f[1] |= 1 << t;
    }
    private static String codes(int colour, int styles) { StringBuilder b = new StringBuilder(); if (colour > 0) b.append('\u00a7').append(COLOURS.charAt(colour - 1)); for (int i = 0; i < 5; i++) if ((styles >> i & 1) != 0) b.append('\u00a7').append(STYLES.charAt(i)); return b.toString(); }
    /** Toggle a style (klmno), set a colour (0-f) or clear everything (r) on part of a page. Returns the new selection. */
    public int[] format(int page, int start, int end, char code) {
        Page p = pages.get(page); String t = p.text(); if (p.locked() || start >= end) return null;
        start = outsideCode(t, start, false); end = outsideCode(t, end, true);
        StringBuilder plain = new StringBuilder(); List<int[]> st = new ArrayList<>(); int[] f = {0, 0}; int a = -1, z = -1;
        for (int i = 0; i < t.length(); i++) {
            if (i >= start && a < 0) a = plain.length(); if (i >= end && z < 0) z = plain.length();
            if (t.charAt(i) == '\u00a7' && i + 1 < t.length()) { state(f, t.charAt(++i)); continue; }
            plain.append(t.charAt(i)); st.add(f.clone());
        }
        if (a < 0) a = plain.length(); if (z < 0) z = plain.length(); if (a >= z) return null;
        int c = COLOURS.indexOf(code), bit = STYLES.indexOf(code); boolean all = true;
        for (int i = a; i < z; i++) if (bit >= 0) all &= (st.get(i)[1] >> bit & 1) != 0; else if (c > 0) all &= st.get(i)[0] == c + 1;
        for (int i = a; i < z; i++) { int[] q = st.get(i); if (bit >= 0) q[1] = all ? q[1] & ~(1 << bit) : q[1] | 1 << bit; else if (c > 0) q[0] = all ? 0 : c + 1; else if (c == 0) q[0] = 0; else { q[0] = 0; q[1] = 0; } }
        StringBuilder o = new StringBuilder(); int col = 0, sty = 0, ns = 0, ne = 0;
        for (int i = 0; i < plain.length(); i++) {
            int[] q = st.get(i); if (i == a) ns = o.length();
            if (q[0] != col || (sty & ~q[1]) != 0) o.append(q[0] == 0 ? "\u00a70" : "").append(codes(q[0], q[1])); else o.append(codes(0, q[1] & ~sty));
            col = q[0]; sty = q[1]; o.append(plain.charAt(i)); if (i == z - 1) ne = o.length();
        }
        if (o.length() > Measurer.MAX_CHARS) return null;
        push(new Cursor(page, start)); pages.set(page, p.withText(o.toString()));
        if (mode == Mode.AUTO && !m.fits(o.toString())) { Cursor k = reflow(page, new Cursor(page, ns)); return new int[]{k.page(), k.offset(), k.offset()}; }
        return new int[]{page, ns, ne};
    }
    /** Never cut a formatting code in half. */
    private static int outsideCode(String t, int i, boolean forward) { return i > 0 && i < t.length() && t.charAt(i - 1) == '\u00a7' ? forward ? i + 1 : i - 1 : i; }
    public static String clean(String s) {
        s = noReset(s).replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    "); StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) { char ch = s.charAt(i); if (ch == '\n' || ch >= 32 && ch != 127) b.append(ch); }
        return b.toString();
    }
    /** The reset code turns text white with a shadow on the game's reading screen, which can't be read on paper. Black does the same job safely. */
    static String noReset(String s) { return s.replace("\u00a7r", "\u00a70").replace("\u00a7R", "\u00a70"); }
    static String tidyText(String s) {
        return noReset(s).replace('\u201c', '"').replace('\u201d', '"').replace('\u201e', '"').replace('\u2018', '\'').replace('\u2019', '\'')
            .replace("\u2026", "...").replace('\u00a0', ' ').replace('\u202f', ' ').replaceAll("[\u200b\u200c\u200d\u2060\ufeff\u00ad]", "").replaceAll("[ ]+(?=\n)", "");
    }
    /** Lay plain text out as pages. A form feed or a line of --- forces a new page. */
    public static List<Page> fromText(Measurer m, String text) {
        Book b = new Book(m); List<Page> out = new ArrayList<>();
        for (String part : clean(text.replace("\f", "\n---\n")).split("(?m)^-{3,}[ ]*$\\n?")) out.addAll(b.layout(part.strip(), Page.BLANK));
        while (out.size() > 1 && out.get(0).text().isEmpty()) out.remove(0);
        return out;
    }
    public String toText() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < pages.size(); i++) { Page p = pages.get(i); boolean on = p.cont() && p.divider().isEmpty(); if (i > 0) b.append(on ? p.joint() : "\n---\n"); b.append(on ? p.body() : p.text()); }
        return b.toString();
    }

    /** The text between two places in the book, as it reads: page joins closed up, repeated dividers left out. */
    public String slice(int fromPage, int from, int toPage, int to) {
        if (fromPage == toPage) return pages.get(fromPage).text().substring(from, Math.min(to, pages.get(fromPage).text().length()));
        StringBuilder b = new StringBuilder(pages.get(fromPage).text().substring(Math.min(from, pages.get(fromPage).text().length())));
        for (int i = fromPage + 1; i <= toPage; i++) {
            Page p = pages.get(i); int cl = p.cont() ? p.carryLen() : 0, end = i == toPage ? Math.max(cl, Math.min(to, p.text().length())) : p.text().length();
            b.append(p.cont() ? p.joint() : "\n").append(p.text(), cl, end);
        }
        return b.toString();
    }
    /** Whole pages, such as pictures, put in before page `at` and locked so nothing flows into them. */
    public Cursor insertLocked(int at, List<String> texts) {
        push(new Cursor(Math.min(at, pages.size() - 1), 0)); if (texts.size() == 2 && at % 2 == 1 && ++at > pages.size()) pages.add(Page.BLANK); breakBefore(at); int k = at; for (String t : texts) pages.add(k++, Page.of(t).withLocked(true)); return new Cursor(at, 0);
    }

    // ---- paragraphs. A paragraph is what stands between two line breaks, however many pages it covers.
    private record Run(int head, int tail, String text, int pos) {}
    /** The linked pages around a page as one piece of text, and where the cursor is in it. */
    private Run run(int page, int offset) {
        int head = page; while (head > 0 && pages.get(head).cont()) head--; int tail = page + 1; while (tail < pages.size() && pages.get(tail).cont()) tail++;
        StringBuilder all = new StringBuilder(); int pos = 0;
        for (int k = head; k < tail; k++) { Page p = pages.get(k); if (k > head) all.append(p.joint()); if (k == page) pos = all.length() + Math.max(0, Math.min(p.text().length(), offset) - (k > head ? p.carryLen() : 0)); all.append(k > head ? p.body() : p.text()); }
        return new Run(head, tail, all.toString(), Math.min(pos, all.length()));
    }
    /** Put new text in place of a run and lay it out. Returns where `pos` ended up. */
    private Cursor put(Run r, String text, int pos) {
        List<Page> out = layout(text, pages.get(r.head), divider(r.head, r.tail)); boolean grew = out.size() > r.tail - r.head;
        for (int k = r.tail - 1; k >= r.head; k--) pages.remove(k); pages.addAll(r.head, out); int end = r.head + out.size(); Cursor c = at(r.head, Math.max(0, Math.min(pos, text.length())));
        if (grew && overflow == Overflow.NEXT_PAGE && end < pages.size() && !pages.get(end).locked()) { link(end); return reflow(r.head, c); }
        return c;
    }
    private static boolean blank(String t, int a, int b) { for (int i = a; i < b; i++) { if (t.charAt(i) == '\u00a7') { i++; continue; } if (!Character.isWhitespace(t.charAt(i))) return false; } return true; }
    private static int[] lineAt(String t, int pos) { int a = t.lastIndexOf('\n', pos - 1) + 1, b = t.indexOf('\n', pos); return new int[]{a, b < 0 ? t.length() : b}; }
    /** The paragraph at a place in the text, or the nearest one if that line is empty. */
    private static int[] paragraphAt(String t, int pos) {
        int[] p = lineAt(t, pos); if (!blank(t, p[0], p[1])) return p; int[] q = after(t, p[1]); return q != null ? q : before(t, p[0]);
    }
    private static int[] after(String t, int end) { while (end < t.length()) { int[] p = lineAt(t, end + 1); if (!blank(t, p[0], p[1])) return p; end = p[1]; } return null; }
    private static int[] before(String t, int start) { while (start > 0) { int[] p = lineAt(t, start - 1); if (!blank(t, p[0], p[1])) return p; start = p[0]; } return null; }
    /** A piece of text that carries its own colour and style, whatever it is put next to. */
    private static String alone(String t, int a, int b) { String s = active(t.substring(0, a)) + t.substring(a, b); return active(s).isEmpty() ? s : s + "\u00a70"; }
    /** What this book leaves between paragraphs: a line break, or an empty line as well. */
    private String gap() {
        int one = 0, two = 0; for (Page p : pages) { String t = p.text(); for (int i = t.indexOf('\n'); i >= 0; i = t.indexOf('\n', i + 1)) if (i + 1 < t.length() && t.charAt(i + 1) == '\n') { two++; i++; } else one++; }
        return two * 3 >= one && two > 0 ? "\n\n" : "\n";
    }
    private boolean sealed(int head, int tail) { for (int i = head; i < tail; i++) if (pages.get(i).locked()) return true; return false; }

    public static final List<String> PARAGRAPH = List.of("up", "down", "join", "split", "remove", "left", "centre", "right", "indent", "heading", "body", "quote");
    /** Do something to the paragraph the cursor is in. Returns the new cursor, or null if there is nothing to do or the page is locked. */
    public Cursor paragraph(int page, int offset, String what) {
        String own = pages.get(page).text(); offset = outsideCode(own, Math.max(0, Math.min(offset, own.length())), false); if (offset > 0 && offset < own.length() && Character.isSurrogatePair(own.charAt(offset - 1), own.charAt(offset))) offset--;
        Run r = run(page, offset); if (sealed(r.head, r.tail)) return null; String t = r.text; int[] p = paragraphAt(t, r.pos); if (p == null) return null; int in = Math.max(0, Math.min(r.pos, p[1]) - p[0]);
        switch (what) {
            case "split" -> {
                int a = r.pos, b = r.pos; if (a <= p[0] || a >= p[1]) return null; while (a > p[0] && t.charAt(a - 1) == ' ') a--; while (b < p[1] && t.charAt(b) == ' ') b++; if (a == p[0] || b == p[1]) return null;
                String gap = gap(); push(new Cursor(page, offset)); return put(r, t.substring(0, a) + gap + t.substring(b), a + gap.length());
            }
            case "remove" -> {
                push(new Cursor(page, offset)); int[] q = after(t, p[1]); int end = q == null ? t.length() : q[0]; String keep = q == null ? t.substring(0, p[0]).stripTrailing() : t.substring(0, p[0]) + codesFor(t, p[0], end) + t.substring(end);
                if (keep.isBlank() && pages.size() > r.tail - r.head) { for (int k = r.tail - 1; k >= r.head; k--) pages.remove(k); return new Cursor(Math.min(r.head, pages.size() - 1), 0); }
                return put(r, keep, Math.min(p[0], keep.length()));
            }
            case "join" -> { return join(r, p, new Cursor(page, offset)); }
            case "up", "down" -> { return move(r, p, in, what.equals("up"), new Cursor(page, offset)); }
            default -> {
                String was = alone(t, p[0], p[1]), now = restyle(was, what); if (now.equals(t.substring(p[0], p[1]))) return null;
                push(new Cursor(page, offset)); String rest = codesFor(t, 0, p[1]); if (p[1] == t.length()) rest = ""; return put(r, t.substring(0, p[0]) + now + rest + t.substring(p[1]), p[0] + Math.min(in, now.length()));
            }
        }
    }
    /** Codes that must be put back when the text from a to b is taken out, so what follows looks as it did. */
    private static String codesFor(String t, int a, int b) { String x = active(t.substring(0, a)), y = active(t.substring(0, b)); return x.equals(y) && a > 0 ? "" : a == 0 ? y : (y.isEmpty() ? "\u00a70" : (x.isEmpty() ? "" : "\u00a70") + y); }
    private Cursor join(Run r, int[] p, Cursor from) {
        String t = r.text; int[] q = before(t, p[0]); if (isRule(t.substring(p[0], p[1]))) return null;
        String top = topDivider(t); boolean first = q == null || q[1] <= top.length() && p[0] >= top.length(); // nothing but the page's divider above it
        if (!first && isRule(t.substring(q[0], q[1]))) return null; // a heading or a deliberate break stands between them
        if (!first) { push(from); int a = q[1]; while (a > q[0] && t.charAt(a - 1) == ' ') a--; int b = p[0]; while (b < p[1] && t.charAt(b) == ' ') b++; return put(r, t.substring(0, a) + " " + t.substring(b), a + 1); }
        if (r.head == 0) return null; Run w = run(r.head - 1, 0); if (sealed(w.head, w.tail) || w.text.isBlank()) return null; String x = w.text.stripTrailing(); if (isRule(x.substring(x.lastIndexOf('\n') + 1))) return null;
        push(from); String y = t.substring(p[0]).stripLeading(), next = x + (active(x).isEmpty() ? "" : "\u00a70") + " " + y; return put(new Run(w.head, r.tail, next, 0), next, next.length() - y.length());
    }
    private Cursor move(Run r, int[] p, int in, boolean up, Cursor from) {
        String t = r.text; int[] q = up ? before(t, p[0]) : after(t, p[1]);
        if (q != null) { // trade places with the paragraph next to it; the space between them stays put
            push(from); int[] a = up ? q : p, b = up ? p : q; String x = alone(t, a[0], a[1]), y = alone(t, b[0], b[1]), mid = t.substring(a[1], b[0]).replaceAll("\u00a7.", ""), post = t.substring(b[1]), pre = t.substring(0, a[0]);
            String clear = active(pre).isEmpty() ? "" : "\u00a70", start = pre + clear, after = post.isEmpty() ? "" : active(t.substring(0, b[1])); String next = start + y + mid + x + after + post; int at = up ? start.length() : start.length() + y.length() + mid.length(); return put(r, next, at + in);
        }
        if (up ? r.head == 0 : r.tail >= pages.size()) return null; Run w = up ? run(r.head - 1, 0) : run(r.tail, 0); if (sealed(w.head, w.tail)) return null;
        push(from); String x = alone(t, p[0], p[1]), gap = gap(), left = up ? codesFor(t, 0, p[1]) + t.substring(p[1]).stripLeading() : t.substring(0, p[0]).stripTrailing(); boolean empty = blank(left, 0, left.length()); if (empty) left = "";
        if (up) { // later pages first, so the earlier ones keep their numbers
            if (empty) for (int k = r.tail - 1; k >= r.head; k--) pages.remove(k); else put(r, left, 0);
            String b = w.text.stripTrailing(); if (!active(b).isEmpty()) b += "\u00a70"; String lead = b.isEmpty() ? "" : b + gap; return put(w, lead + x, lead.length() + in);
        }
        String divider = divider(w.head, w.tail), body = w.text, top = ""; if (!divider.isEmpty() && body.startsWith(divider)) { top = divider; body = body.substring(divider.length()); }
        String next = top + x + (body.isBlank() ? "" : gap + body.stripLeading()); Cursor c = put(w, next, top.length() + in); if (empty) { for (int k = r.tail - 1; k >= r.head; k--) pages.remove(k); return new Cursor(c.page - (r.tail - r.head), c.offset); }
        int size = pages.size(); put(r, left, 0); return new Cursor(c.page + pages.size() - size, c.offset);
    }
    private String restyle(String s, String what) {
        StringBuilder all = new StringBuilder(); for (Page p : pages) all.append(p.text()); String main = Lettering.main(all.toString()), head = "bold";
        if (tags.containsKey("_writer")) try { head = Layout.of(this).heading; } catch (IllegalArgumentException ignored) {} String bare = s.strip();
        return switch (what) {
            case "left" -> bare; case "centre" -> Craft.title(m, bare); case "right" -> Craft.right(m, bare); case "indent" -> s.startsWith("    ") ? s.stripLeading() : "    " + s.stripLeading();
            case "heading" -> Craft.title(m, Lettering.convert(bare, head)); case "body" -> Lettering.convert(bare, main);
            case "quote" -> Lettering.convert(bare, switch (main) { case "sans" -> "sans-italic"; case "sans-bold" -> "sans-bold-italic"; case "bold" -> "bold-italic"; case "italic" -> "plain"; default -> "italic"; });
            default -> throw new IllegalArgumentException("Unknown paragraph change " + what);
        };
    }

    // ---- joining up a book whose pages were never linked
    /** One page that carries on from the page before it. sure: the book's own headings or an unfinished sentence say so. */
    public record Link(int page, String joint, String carry, boolean sure) {}
    /** Which pages carry on from the page before. Changes nothing. */
    public List<Link> flowPlan() {
        List<Link> out = new ArrayList<>(); String source = tags.getOrDefault("_source", ""); int[][] src = source.isEmpty() ? null : letters(source); String gap = gap(); Map<String, Integer> tops = new HashMap<>(); int headed = 0;
        for (Page p : pages) { String d = topDivider(p.text()); if (!d.isEmpty()) tops.merge(d, 1, Integer::sum); if (startsWithHeading(p.text())) headed++; }
        for (int i = 1; i < pages.size(); i++) {
            Page a = pages.get(i - 1), b = pages.get(i); if (b.cont() || a.locked() || b.locked()) continue; String x = a.text(), y = b.text(); if (blank(x, 0, x.length()) || blank(y, 0, y.length()) || isList(x) || isList(y)) continue;
            String d = topDivider(y); if (!d.isEmpty() && tops.get(d) < 3) continue; if (d.isEmpty() && !(d = topHeading(y)).isEmpty() && !x.startsWith(d)) d = ""; String body = y.substring(d.length()); if (body.isBlank() || startsWithHeading(body)) continue;
            String end = x.replaceAll("\u00a7.", "").stripTrailing(), start = body.replaceAll("\u00a7.", ""); if (end.endsWith("--") || start.startsWith("--")) continue;
            boolean on = runsOn(x, body) && sameHand(end, start); if (i == 1 && !on) continue; // the cover stands alone
            String codes = active(x); if (!codes.isEmpty() && !body.startsWith(codes)) continue;
            String joint = Character.isWhitespace(x.charAt(x.length() - 1)) || Character.isWhitespace(body.charAt(0)) ? "" : on ? " " : src != null ? jointFrom(src, end, start, gap) : gap;
            out.add(new Link(i, joint, d + codes, on || !d.isEmpty() || headed >= 3 && headedBefore(i)));
        }
        return out;
    }
    /** Link pages without moving a single letter. Text only starts to flow the next time something is typed there. Returns pages linked. */
    public int linkFlow(boolean all) {
        List<Link> plan = flowPlan().stream().filter(l -> all || l.sure).toList(); if (plan.isEmpty()) return 0; push(new Cursor(plan.get(0).page, 0)); Map<String, Integer> n = new HashMap<>();
        for (Link l : plan) { pages.set(l.page, new Page(pages.get(l.page).text(), false, true, l.joint, l.carry)); String d = pages.get(l.page).divider(); n.merge(topDivider(d).isEmpty() ? "" : d, 1, Integer::sum); }
        String top = n.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey(); if (!top.isEmpty()) tags.put(DIVIDER, top); return plan.size();
    }
    /** A line of ornament with no words in it. */
    static boolean isRule(String l) { String s = Lettering.plain(l.replaceAll("\u00a7.", "")).strip(); return s.codePointCount(0, s.length()) >= 3 && s.codePoints().noneMatch(Character::isLetterOrDigit); }
    /** The divider a page opens with, and the empty lines under it, or nothing. */
    private static String topDivider(String t) { int e = t.indexOf('\n'); if (e < 0 || !isRule(t.substring(0, e))) return ""; while (e < t.length() && t.charAt(e) == '\n') e++; return active(t.substring(0, e)).isEmpty() ? t.substring(0, e) : ""; }
    /** Heading and divider together, for books that repeat the chapter's heading on each of its pages. */
    private static String topHeading(String t) { int s = 0; for (int k = 0; k < 4; k++) { int e = t.indexOf('\n', s); if (e < 0 || t.substring(s, e).isBlank()) return ""; if (isRule(t.substring(s, e))) { if (k == 0) return ""; while (e < t.length() && t.charAt(e) == '\n') e++; String d = t.substring(0, e); return d.indexOf('\u00a7') < 0 ? d : ""; } s = e + 1; } return ""; }
    /** A heading: a line or two of words with a divider under it, a centred line, or a short line in other lettering. */
    private static boolean startsWithHeading(String t) {
        String[] l = t.split("\n"); int k = 0; while (k < l.length && l[k].isBlank()) k++; if (k >= l.length || isRule(l[k])) return false;
        for (int j = k + 1; j < Math.min(l.length, k + 4); j++) { if (l[j].isBlank()) break; if (isRule(l[j])) return true; }
        if (l[k].replaceAll("\u00a7.", "").startsWith("      ")) return true; String s = l[k].strip(), rest = String.join("\n", Arrays.copyOfRange(l, k + 1, l.length)); if (rest.isBlank() || Lettering.plain(s).length() > 34) return false;
        String own = Lettering.main(s), main = Lettering.main(rest); return !own.equals(main) && !own.contains("italic") && Lettering.plain(s).chars().filter(Character::isLetter).count() > 2 && ".,;".indexOf(s.charAt(s.length() - 1)) < 0;
    }
    /** A directory page: most lines end in a page number. */
    static boolean isList(String t) { int n = 0; for (String l : Lettering.plain(t.replaceAll("\u00a7.", "")).split("\n")) if (l.strip().matches(".*[ ,]{2,}\\d+([\u2013-]+\\d+)?")) n++; return n >= 2; }
    private static boolean sameHand(String a, String b) { return Lettering.main(a.substring(Math.max(0, a.length() - 60))).equals(Lettering.main(b.substring(0, Math.min(60, b.length())))); }
    private boolean headedBefore(int i) { for (int k = i - 1; k >= 0; k--) if (startsWithHeading(pages.get(k).text())) return true; return false; }
    /** The letters of a text alone, each with the number of line breaks before it. */
    static int[][] letters(String s) {
        int[] cp = new int[s.length()], nl = new int[s.length()]; int n = 0, br = 0; for (int c : Lettering.plain(s.replaceAll("\u00a7.", "")).codePoints().toArray()) { if (c == '\n') br++; else if (c == '\f') br += 100; else if (Character.isLetterOrDigit(c)) { cp[n] = Character.toLowerCase(c); nl[n++] = br; br = 0; } } return new int[][]{Arrays.copyOf(cp, n), Arrays.copyOf(nl, n)};
    }
    /** What stood between two pages in the writing the book was made from. */
    private static String jointFrom(int[][] src, String a, String b, String gap) {
        int[] x = letters(a)[0], y = letters(b)[0]; int n = Math.min(16, x.length), k = Math.min(12, y.length); if (n < 6 || k < 4) return gap; int[] key = new int[n + k]; System.arraycopy(x, x.length - n, key, 0, n); System.arraycopy(y, 0, key, n, k);
        for (int i = 0; i + key.length <= src[0].length; i++) { int j = 0; while (j < key.length && src[0][i + j] == key[j]) j++; if (j == key.length) { int br = src[1][i + n]; return br == 0 ? " " : br >= 100 && gap.equals(FOUND) ? "\n\n---\n\n" : gap.equals(FOUND) ? br > 1 ? "\n\n" : "\n" : gap; } } return gap;
    }

    /** What stood between two pages: from the writing the book was made from if it says, otherwise judged from the words. */
    static String joint(int[][] src, String a, String b) { String x = a.replaceAll("\u00a7.", ""), y = b.replaceAll("\u00a7.", ""), j = src == null ? FOUND : jointFrom(src, x, y, FOUND); return !j.equals(FOUND) ? j : runsOn(x, y) ? " " : "\n\n"; }
    private static final String FOUND = "?";
    /** Put other pages in place of [from, to) without an undo step. For pages the app keeps up to date itself. */
    void swapPages(int from, int to, List<String> texts) { for (int i = to - 1; i >= from; i--) pages.remove(i); int k = from; for (String t : texts) pages.add(k++, Page.of(t)); }

    // ---- checks
    public record Size(int bytes, int allowed) {}
    /** Estimate of Paper's book size check with its default settings. Servers can change these. */
    public Size paperSize() {
        int total = 0; double allowed = 2560;
        for (Page p : pages) {
            int bytes = p.text().getBytes(java.nio.charset.StandardCharsets.UTF_8).length, len = p.text().length(), multi = 0; total += bytes;
            if (bytes != len) for (char ch : p.text().toCharArray()) if (ch > 127) multi++;
            allowed += 2560 * Math.min(1, Math.max(0.1, len / 255.0)) * 0.98; if (multi > 1) allowed -= multi;
        }
        return new Size(total, (int) allowed);
    }
}
