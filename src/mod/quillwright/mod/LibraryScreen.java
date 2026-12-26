package quillwright.mod;
import java.util.*;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.BookScreen;
import net.minecraft.client.gui.widget.*;
import net.minecraft.text.Text;
import quillwright.core.*;
/** The shared library. Books over 100 pages are offered in parts. */
public final class LibraryScreen extends Screen {
    private record Entry(String label, String id, String name, String title, List<Page> pages, boolean whole) {}
    /** The game's reading screen, going back to the library when closed. */
    public static final class Reader extends BookScreen {
        private final Screen back; Reader(Screen back, List<Page> pages) { super(new BookScreen.Contents(pages.stream().map(p -> (Text) Text.literal(p.text())).toList())); this.back = back; }
        @Override public void close() { client.setScreen(back); } @Override protected void closeScreen() { client.setScreen(back); }
    }
    private final QuillScreen parent; private final List<Entry> all = new ArrayList<>(); private String find = ""; private int top; private String error = "", note = "Copy all books I'm carrying";
    LibraryScreen(QuillScreen parent, String note) { this(parent); this.note = note; }
    LibraryScreen(QuillScreen parent) {
        super(Text.literal("Library")); this.parent = parent;
        try { BookFile f = Quillwright.files();
            for (String id : f.ids()) try {
                Book b = f.load(id, Quillwright.engine()); int n = b.size(), parts = (n + 99) / 100;
                for (int i = 0; i < parts; i++) { List<Page> p = b.pages().subList(i * 100, Math.min(n, i * 100 + 100)); all.add(new Entry((b.name.isBlank() ? id : b.name) + (parts > 1 ? " (part " + (i + 1) + " of " + parts + ")" : "") + ", " + p.size() + (p.size() == 1 ? " page" : " pages"), id, b.name, parts > 1 ? Book.shorten(b.signTitle(), 13) + " " + (i + 1) : b.title, List.copyOf(p), parts == 1)); }
            } catch (Exception e) { Quillwright.LOG.warn("Skipping unreadable book " + id, e); }
        } catch (Exception e) { error = "Could not open the library folder"; Quillwright.LOG.error(error, e); }
    }
    private List<Entry> shown() { return all.stream().filter(e -> e.label.toLowerCase().contains(find.toLowerCase())).toList(); }
    private int rows() { return Math.max(1, (height - 86) / 22); }
    @Override protected void init() {
        TextFieldWidget s = addDrawableChild(new TextFieldWidget(textRenderer, width / 2 - 110, 24, 220, 18, Text.literal("Search"))); s.setPlaceholder(Text.literal("Search books")); s.setText(find); s.setChangedListener(t -> { if (!t.equals(find)) { find = t; top = 0; clearAndInit(); } }); setInitialFocus(s);
        List<Entry> l = shown(); int y = 48; for (int i = top; i < Math.min(l.size(), top + rows()); i++, y += 22) { Entry e = l.get(i); addDrawableChild(ButtonWidget.builder(Text.literal(e.label), b -> { parent.load(e.pages, e.name, e.title, e.id, e.whole); client.setScreen(parent); }).dimensions(width / 2 - 110, y, 172, 20).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Load into the book you are holding"))).build()); addDrawableChild(ButtonWidget.builder(Text.literal("Read"), b -> client.setScreen(new Reader(this, e.pages))).dimensions(width / 2 + 64, y, 46, 20).build()); }
        addDrawableChild(ButtonWidget.builder(Text.literal(note), b -> { note = SaveRead.everything(); client.setScreen(new LibraryScreen(parent, note)); }).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Copies every book in your inventory. Ones already saved are skipped."))).dimensions(width / 2 - 110, height - 28, 164, 20).build()); addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), b -> close()).dimensions(width / 2 + 58, height - 28, 52, 20).build());
    }
    @Override public boolean mouseScrolled(double x, double y, double h, double v) { int max = Math.max(0, shown().size() - rows()); int t = Math.max(0, Math.min(max, top - (int) Math.signum(v))); if (t != top) { top = t; clearAndInit(); } return true; }
    @Override public void close() { client.setScreen(parent); }
    @Override public void render(DrawContext g, int mx, int my, float d) { super.render(g, mx, my, d); g.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFFFF); if (shown().isEmpty()) g.drawCenteredTextWithShadow(textRenderer, error.isEmpty() ? all.isEmpty() ? "No saved books yet" : "No books match" : error, width / 2, 60, 0xFFCCCCCC); }
}
