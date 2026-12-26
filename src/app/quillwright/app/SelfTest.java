package quillwright.app;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import quillwright.core.*;
import quillwright.engine.McEngine;
/** Checks the page engine with Minecraft's own text code, on every book in the library. Reads books, never saves them. */
final class SelfTest {
    private static int checks;
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); checks++; }
    static boolean run() {
        try {
            McEngine mc = new McEngine(Path.of(System.getProperty("quillwright.client")), Path.of(System.getProperty("quillwright.assets")), Path.of(System.getProperty("quillwright.index")), null);
            BookFile files = new BookFile(Path.of(System.getProperty("quillwright.app")).getParent().resolve("library")); int books = 0, pages = 0, joins = 0; Map<String, Integer> did = new TreeMap<>();
            for (String id : files.ids()) {
                Book b = files.load(id, mc); books++; pages += b.size(); List<String> was = texts(b); joins += b.linkFlow(false); check(texts(b).equals(was), id + ": joining pages moved text"); Random r = new Random(id.hashCode());
                List<List<Page>> back = new ArrayList<>();
                for (int k = 0; k < 40; k++) {
                    String what = Book.PARAGRAPH.get(r.nextInt(Book.PARAGRAPH.size())); int p = r.nextInt(b.size()), at = r.nextInt(b.page(p).text().length() + 1); List<Page> before = List.copyOf(b.pages()); String words = words(b), where = id + ", " + what + " on page " + (p + 1) + " at " + at;
                    Book.Cursor c = b.paragraph(p, at, what); if (c == null) { check(b.pages().equals(before), where + ": refused but changed"); continue; } back.add(before); did.merge(what, 1, Integer::sum);
                    check(c.page() < b.size() && c.offset() <= b.page(c.page()).text().length(), where + ": cursor left the book"); if (!what.equals("remove")) check(words(b).equals(words), where + ": words changed");
                    for (Page q : b.pages()) if (!before.contains(q)) check(mc.fits(q.text()), where + ": a page runs over");
                }
                for (int k = back.size() - 1; k >= 0; k--) { b.undo(); check(b.pages().equals(back.get(k)), id + ": undo was not exact"); }
            }
            System.out.println("Paragraphs: " + books + " books, " + pages + " pages, " + joins + " joins, changes made " + did);
            Layout.open(Path.of(System.getProperty("quillwright.app")).resolve("layouts"));
            int built = 0; for (String id : files.ids()) {
                Book b = files.load(id, mc); if (b.tags.containsKey("_source") && b.tags.containsKey("_writer") && Layout.all().stream().anyMatch(l -> l.id.equals(b.tags.get("_writer")))) { Craft.read(mc, b); checks++; } if (b.size() < 9) continue;
                for (String style : List.of("plain-page", "scholar", "penny-dreadful")) {
                    Layout w = Layout.get(style); String where = id + " as " + style, text = Craft.convert(mc, w, b); if (text.isBlank()) continue; Craft.Built k = Craft.make(mc, w, "A Trial", "", "", text); Book n = k.book(); built++;
                    for (Page q : n.pages()) check(mc.fits(q.text()), where + ": a built page runs over"); check(Craft.refresh(mc, w, n, -1) == null, where + ": the directory didn't settle"); check(Craft.read(mc, n).text().equals(text) || n.name.isEmpty(), where + ": boxes changed by themselves");
                    if (k.sections().size() < 3) continue; int p = k.sections().get(1)[0], at = n.page(p).text().length(); String before = n.page(1).text(); n.insertPages(k.sections().get(1)[1] + 1, 1); Craft.refresh(mc, w, n, -1); check(!n.page(1).text().equals(before) || n.size() > 1 && k.sections().get(0)[0] > 2, where + ": the directory didn't follow a new page");
                }
            }
            System.out.println("Builder: " + built + " books built");
            BufferedImage im = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB); Graphics2D g = im.createGraphics(); g.setPaint(new GradientPaint(0, 0, Color.WHITE, 400, 300, Color.BLACK)); g.fillRect(0, 0, 400, 300); g.setColor(Color.RED); g.fillOval(120, 60, 160, 160); g.dispose(); int made = 0;
            for (String style : List.of("ink", "dots", "letters")) for (int rows : new int[]{7, 14}) for (int wide : new int[]{1, 2}) for (int v : new int[]{-100, 0, 100}) for (boolean f : new boolean[]{false, true})
                for (String t : Art.pages(mc, cp -> { var q = mc.glyph(cp); return new Art.Sign(q.w(), q.h(), q.dy(), q.scale(), q.argb()); }, im, new Art.Options(style, rows, wide, v, -v, v, f, f, !f, 50, 50, "A test"))) {
                    check(mc.fits(t) && mc.lineCount(t) <= rows, style + " picture runs over: " + mc.lineCount(t) + " lines of " + rows); made++;
                    if (v == 0) check(t.codePoints().allMatch(c -> c == '\n' || c == 0xa7 || c == ' ' || mc.hasGlyph(c)), style + " picture uses a character the game lacks");
                }
            System.out.println("Pictures: " + made + " made, all fit"); System.out.println("SELFTEST PASSED, " + checks + " checks"); return true;
        } catch (Throwable t) { t.printStackTrace(System.out); System.out.println("SELFTEST FAILED: " + t.getMessage()); return false; }
    }
    private static List<String> texts(Book b) { return b.pages().stream().map(Page::text).toList(); }
    private static String words(Book b) {
        StringBuilder s = new StringBuilder(); for (Page p : b.pages()) { String t = p.text(); if (p.cont() && t.startsWith(p.carry())) t = t.substring(p.carry().length()); s.append(t); }
        int[] c = Lettering.plain(s.toString().replaceAll("\u00a7.", "")).toLowerCase().codePoints().filter(Character::isLetterOrDigit).sorted().toArray(); return new String(c, 0, c.length);
    }
}
