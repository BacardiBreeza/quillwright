package quillwright.mod;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.screen.ingame.*;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.*;
import net.minecraft.client.input.*;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.WritableBookContentComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.*;
import net.minecraft.util.Hand;
import quillwright.core.*;
import quillwright.engine.McEngine;
/** Replaces the book and quill screen. All edits go through quillwright.core.Book, the same code the desktop app uses. */
public final class QuillScreen extends BookEditScreen {
    private static final int INK = 0xFF000000, RED = 0xFFB3261E, NOTE = 0xFFE8E2D0;
    final Book book; private final McEngine mc; private final PlayerEntity player; private final ItemStack stack; private final Hand hand;
    private int page, cursor, anchor = -1; private float wantX = -1; private boolean dragging, dirty; private String note = ""; private long noteAt, blink; private String warned = "";
    private List<McEngine.DrawLine> lines = List.of(); private final List<Runnable> labels = new ArrayList<>();

    public QuillScreen(PlayerEntity player, ItemStack stack, Hand hand, WritableBookContentComponent content) {
        super(player, stack, hand, content); this.player = player; this.stack = stack; this.hand = hand; mc = Quillwright.engine();
        List<String> pages = content.stream(MinecraftClient.getInstance().shouldFilterText()).toList(); Book b = null;
        try { b = Quillwright.files().recall(pages, mc); } catch (Exception e) { Quillwright.LOG.warn("Library not available", e); }
        if (b == null) { b = new Book(mc); b.setPages(pages.stream().map(Page::of).toList()); }
        b.mode = Quillwright.mode; b.overflow = Quillwright.overflow; book = b; cursor = book.page(0).text().length();
    }

    // ---- layout
    private int left() { return (width - 192) / 2; }
    private int tx() { return left() + 36; }
    private static final int TY = 32;
    private int columnWidth() { return Math.min(118, left() - 6); }
    private ButtonWidget button(int x, int y, int w, Supplier<String> text, String tip, Runnable act) {
        ButtonWidget b = ButtonWidget.builder(Text.literal(text.get()), k -> { act.run(); refresh(); }).dimensions(x, y, w, 18).tooltip(Tooltip.of(Text.literal(tip))).build();
        labels.add(() -> b.setMessage(Text.literal(text.get()))); return addDrawableChild(b);
    }
    @Override protected void init() {
        labels.clear(); int w = columnWidth(), x = left() - w - 2, r = left() + 194, y = 6, s = 20;
        button(x, y, w, () -> "Insert page before", "Adds a blank page here. This page and every one after it moves along by one.", () -> go(book.insertPages(page, 1)));
        button(x, y += s, w, () -> "Insert page after", "Adds a blank page after this one. Later pages move along by one.", () -> go(book.insertPages(page + 1, 1)));
        button(x, y += s, w, () -> "Delete page", "Removes this page. Undo with Ctrl+Z.", () -> go(book.deletePages(page, 1)));
        button(x, y += s, w, () -> book.page(page).locked() ? "Unlock page" : "Lock page", "A locked page is never changed by text flowing past it.", () -> { book.setLocked(page, !book.page(page).locked()); dirty = true; });
        button(x, y += s, w, () -> "Break page here", "Starts a new page at the cursor (Ctrl+Enter).", () -> go(book.splitAt(page, cursor)));
        button(x, y += s, w, () -> page > 0 && book.page(page).cont() ? "Unlink from last" : "Link to last page", "Linked pages share their text, so it flows back and forth between them.", () -> { if (page > 0) go(book.page(page).cont() ? book.unlink(page) : book.joinToPrevious(page)); });
        button(x, y += s, w, () -> "Undo", "Ctrl+Z", () -> go(book.undo()));
        button(x, y += s, w, () -> "Redo", "Ctrl+Y", () -> go(book.redo()));
        button(x, y += s, w, () -> "Lettering", "Change letters into any alphabet the game can draw, or add a divider.", () -> client.setScreen(new LetteringScreen(this)));
        y = 6;
        button(r, y, w, () -> "Flow: " + switch (book.mode) { case AUTO -> "automatic"; case BUTTON -> "on button"; case VANILLA -> "off"; },
            "Automatic: text moves between pages as you type.\nOn button: pages can run over until you press Push.\nOff: like the normal game.", () -> { book.mode = Mode.values()[(book.mode.ordinal() + 1) % 3]; Quillwright.mode = book.mode; Quillwright.saveConfig(); });
        button(r, y += s, w, () -> book.overflow == Overflow.NEW_PAGE ? "Extra: new page" : "Extra: next page", "New page: extra text gets its own page and later pages keep their layout.\nNext page: extra text goes to the top of the next page.", () -> { book.overflow = Overflow.values()[1 - book.overflow.ordinal()]; Quillwright.overflow = book.overflow; Quillwright.saveConfig(); });
        button(r, y += s, w, () -> "Push extra text", "Moves everything that does not fit, on every page.", () -> go(book.pushAll(new Book.Cursor(page, cursor))));
        button(r, y += s, w, () -> "Copy whole book", "Copies all pages as text. Pages are split by a line of ---", () -> { client.keyboard.setClipboard(book.toText()); say("Copied " + book.size() + " pages"); });
        button(r, y += s, w, () -> "Paste whole book", "Replaces this book with the clipboard, laid out to fit. Undo with Ctrl+Z.", () -> { String t = client.keyboard.getClipboard(); if (!t.isBlank()) { book.replacePagesUndoable(Book.fromText(mc, t)); go(new Book.Cursor(0, 0)); say("Pasted " + book.size() + " pages"); } });
        button(r, y += s, w, () -> "Tidy characters", "Straightens curly quotes and removes hidden characters from Docs or Discord.", () -> { int n = book.tidy(); if (n > 0) go(new Book.Cursor(Math.min(page, book.size() - 1), 0)); say(n == 0 ? "Nothing to tidy" : "Tidied " + n + " pages"); });
        button(r, y += s, w, () -> "Save to library", "Saves a copy the desktop editor can open.", this::saveToLibrary);
        button(r, y += s, w, () -> "Open library", "Load a saved book into this one.", () -> client.setScreen(new LibraryScreen(this)));
        button(r, y += s, w, () -> book.name.isBlank() ? "Name this book" : "Name: " + book.name, "The name in your library, and the title it is signed with.", () -> client.setScreen(new NameScreen(this, false)));
        addDrawableChild(new PageTurnWidget(left() + 43, 159, false, b -> { turn(-1); refresh(); }, true)); addDrawableChild(new PageTurnWidget(left() + 116, 159, true, b -> { turn(1); refresh(); }, true));
        addDrawableChild(ButtonWidget.builder(Text.translatable("book.signButton"), b -> { if (Courier.tooSoon()) { say("One moment, then press Sign again"); return; } if (ready()) { backup(); client.setScreen(signing()); } }).dimensions(width / 2 - 100, 196, 98, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> done()).dimensions(width / 2 + 2, 196, 98, 20).build());
        refresh();
    }
    @Override protected void setInitialFocus() {}
    private void refresh() { page = Math.max(0, Math.min(page, book.size() - 1)); cursor = Math.max(0, Math.min(cursor, text().length())); lines = mc.draw(text()); labels.forEach(Runnable::run); setFocused(null); blink = System.currentTimeMillis(); }
    private String text() { return book.page(page).text(); }
    private void say(String s) { note = s; noteAt = System.currentTimeMillis(); }

    // ---- editing
    private void go(Book.Cursor c) { if (c == null) return; page = c.page(); cursor = c.offset(); anchor = -1; wantX = -1; dirty = true; warned = ""; }
    private void type(String s) {
        int a = anchor < 0 ? cursor : Math.min(anchor, cursor), b = anchor < 0 ? cursor : Math.max(anchor, cursor); Book.Cursor c = book.edit(page, a, b, s);
        if (c == null) say(book.page(page).locked() ? "This page is locked and full" : "No room on this page"); else go(c); refresh();
    }
    void turn(int d) {
        int to = page + d; if (to < 0) return; if (to >= book.size()) { if (text().isEmpty() && !book.page(page).locked()) return; book.insertPages(book.size(), 1); dirty = true; }
        page = to; cursor = 0; anchor = -1; if (client != null) refresh();
    }
    private void move(int to, boolean select) { if (select) { if (anchor < 0) anchor = cursor; } else anchor = -1; cursor = to; if (anchor == cursor) anchor = -1; blink = System.currentTimeMillis(); }
    private void vertical(int d, boolean select) {
        int l = McEngine.lineOf(lines, cursor); if (wantX < 0) wantX = McEngine.caretX(lines, cursor); float x = wantX;
        if (l + d < 0 || l + d >= lines.size()) { if (!select && page + d >= 0 && page + d < book.size()) { page += d; anchor = -1; lines = mc.draw(text()); cursor = McEngine.offsetAt(lines, d > 0 ? 0 : lines.size() - 1, x); } else move(d < 0 ? 0 : text().length(), select); }
        else move(McEngine.offsetAt(lines, l + d, x), select); wantX = x;
    }
    @Override public boolean keyPressed(KeyInput k) {
        boolean ctrl = k.hasCtrlOrCmd(), shift = k.hasShift(); String t = text(); int key = k.comp_4795();
        if (key != 264 && key != 265) wantX = -1;
        switch (key) {
            case 256 -> { done(); return true; }
            case 266 -> turn(-1); case 267 -> turn(1);
            case 263 -> { if (cursor == 0 && !shift && page > 0) { page--; cursor = text().length(); anchor = -1; } else if (anchor >= 0 && !shift) move(Math.min(anchor, cursor), false); else move(ctrl ? Book.wordLeft(t, cursor) : Book.prev(t, cursor), shift); }
            case 262 -> { if (cursor == t.length() && !shift && page + 1 < book.size()) { page++; cursor = 0; anchor = -1; } else if (anchor >= 0 && !shift) move(Math.max(anchor, cursor), false); else move(ctrl ? Book.wordRight(t, cursor) : Book.next(t, cursor), shift); }
            case 265 -> vertical(-1, shift); case 264 -> vertical(1, shift);
            case 268 -> move(ctrl ? 0 : lines.get(McEngine.lineOf(lines, cursor)).start(), shift);
            case 269 -> move(ctrl ? t.length() : lines.get(McEngine.lineOf(lines, cursor)).end(), shift);
            case 257, 335 -> { if (ctrl) go(book.splitAt(page, cursor)); else type("\n"); }
            case 259 -> { if (anchor >= 0) type(""); else if (ctrl && cursor > 0) { anchor = Book.wordLeft(t, cursor); type(""); } else go(book.backspace(page, cursor)); }
            case 261 -> { if (anchor >= 0) type(""); else go(book.deleteForward(page, cursor)); }
            default -> {
                if (!ctrl) return super.keyPressed(k);
                switch (key) {
                    case 65 -> { anchor = 0; cursor = t.length(); if (cursor == 0) anchor = -1; }
                    case 67 -> copy(); case 88 -> { if (copy()) type(""); }
                    case 86 -> { int before = book.size(); type(client.keyboard.getClipboard()); if (book.size() > before) say("Pasted across " + (book.size() - before + 1) + " pages"); }
                    case 90 -> go(shift ? book.redo() : book.undo()); case 89 -> go(book.redo()); case 83 -> saveToLibrary();
                    default -> { return super.keyPressed(k); }
                }
            }
        }
        float keep = wantX; refresh(); wantX = keep; return true;
    }
    private boolean copy() { if (anchor < 0) return false; client.keyboard.setClipboard(text().substring(Math.min(anchor, cursor), Math.max(anchor, cursor))); return true; }
    @Override public boolean charTyped(CharInput c) { if (!c.isValidChar()) return false; type(new String(Character.toChars(c.comp_4793()))); return true; }
    private int hit(double mx, double my) { return McEngine.offsetAt(lines, (int) Math.floor((my - TY) / 9), (float) (mx - tx())); }
    private boolean inPage(double mx, double my) { return mx >= tx() - 6 && mx < tx() + 122 && my >= TY - 4 && my < TY + 126; }
    @Override public boolean mouseClicked(Click c, boolean twice) {
        if (super.mouseClicked(c, twice)) return true; if (!inPage(c.comp_4798(), c.comp_4799())) return false;
        int at = hit(c.comp_4798(), c.comp_4799()); if (twice) { String t = text(); int e = at; while (e < t.length() && !Character.isWhitespace(t.charAt(e))) e++; int s = at; while (s > 0 && !Character.isWhitespace(t.charAt(s - 1))) s--; anchor = s; cursor = e; if (s == e) anchor = -1; }
        else { move(at, c.hasShift()); dragging = true; } wantX = -1; return true;
    }
    @Override public boolean mouseDragged(Click c, double dx, double dy) { if (dragging) { move(hit(c.comp_4798(), c.comp_4799()), true); return true; } return super.mouseDragged(c, dx, dy); }
    @Override public boolean mouseReleased(Click c) { dragging = false; return super.mouseReleased(c); }
    @Override public boolean mouseScrolled(double x, double y, double h, double v) { if (v > 0) turn(-1); else if (v < 0 && page + 1 < book.size()) turn(1); return true; }

    // ---- saving
    private List<String> out() { List<String> p = new ArrayList<>(book.pages().stream().map(Page::text).toList()); while (!p.isEmpty() && p.get(p.size() - 1).isEmpty()) p.remove(p.size() - 1); return p; }
    private boolean ready() {
        String problem = null; boolean hard = false;
        if (out().size() > Measurer.MAX_PAGES) { problem = "Over 100 pages. Save to library, then load it in parts."; hard = true; }
        for (int i = 0; i < book.size() && !hard; i++) { String t = book.page(i).text(); if (t.length() > Measurer.MAX_CHARS) { problem = "Page " + (i + 1) + " is too long to send. Press Push extra text."; hard = true; page = i; } else if (problem == null && !mc.fits(t)) { problem = "Page " + (i + 1) + " runs over: readers won't see the end. Press again to keep it."; page = i; } }
        Book.Size z = book.paperSize(); if (problem == null && z.bytes() > z.allowed()) problem = "This may be too big for the server and could disconnect you. Press again to try.";
        if (problem == null) return true; if (!hard && warned.equals(problem)) return true; say(problem); warned = problem; refresh(); return false;
    }
    private void write() {
        if (!dirty) return; List<String> p = out(); backup(); ItemStack stack = player.getInventory().getStack(slot());
        if (stack.get(DataComponentTypes.field_49653) == null) { Courier.tell("The book isn't in your hand any more. Your text is safe in the library's backups.", true); return; }
        stack.set(DataComponentTypes.field_49653, new WritableBookContentComponent(p.stream().map(RawFilteredPair::of).toList()));
        Courier.deliver(slot(), stack, p); dirty = false;
    }
    private int slot() { return hand == Hand.field_5808 ? player.getInventory().getSelectedSlot() : 40; }
    private void backup() { book.author = player.getName().getString(); try { Quillwright.files().backupInGame(book); } catch (Exception e) { Quillwright.LOG.warn("Could not back up the book", e); } }
    private void done() { if (ready()) { write(); client.setScreen(null); } }
    /** The game's own signing screen, with the title already filled in. */
    private BookSigningScreen signing() {
        List<String> p = out(); BookSigningScreen s = new BookSigningScreen(this, player, hand, p) { @Override public void close() { client.setScreen(QuillScreen.this); } }; Courier.expectSigned(slot(), p); // Escape used to throw the edits away
        try { for (var f : BookSigningScreen.class.getDeclaredFields()) if (f.getType() == String.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) { f.setAccessible(true); f.set(s, book.signTitle()); } } catch (ReflectiveOperationException e) { Quillwright.LOG.warn("Could not fill in the title", e); }
        return s;
    }
    String firstWords() { return BookFile.guessName(out()); }
    /** Called by the naming screen. Renames the library copy if there is one. */
    void named(String name, String title, boolean save) {
        book.name = name.strip(); book.title = title.strip(); String id = book.tags.get("_id");
        try { BookFile f = Quillwright.files(); if (id != null && f.exists(id)) { book.tags.put("_id", f.rename(id, book.name)); store(f); } else if (save) store(f); }
        catch (Exception e) { Quillwright.LOG.error("Could not save to library", e); say("Could not save to the library"); }
    }
    private void saveToLibrary() {
        if (book.name.isBlank()) { client.setScreen(new NameScreen(this, true)); return; }
        try { store(Quillwright.files()); } catch (Exception e) { Quillwright.LOG.error("Could not save to library", e); say("Could not save to the library"); }
    }
    private void store(BookFile f) throws java.io.IOException {
        if (book.author.isBlank()) book.author = player.getName().getString();
        String id = book.tags.get("_id"); if (id == null || !f.exists(id)) { id = f.freeId(book.name); book.tags.put("_id", id); } else f.backup(id); f.save(id, book); say("Saved: " + id);
    }
    boolean selected() { return anchor >= 0; }
    /** scope 0: selection, 1: this page, 2: whole book. */
    void letter(String style, int scope) {
        if (scope == 0 && anchor >= 0) { int a = Math.min(anchor, cursor), b = Math.max(anchor, cursor); String v = Lettering.convert(text().substring(a, b), style); type(v); return; }
        int n = scope == 2 ? book.letter(0, book.size(), style, true) : book.letter(page, page + 1, style, true); if (n > 0) go(new Book.Cursor(Math.min(page, book.size() - 1), 0)); say(n == 0 ? "Already in that lettering" : "Changed " + n + (n == 1 ? " page" : " pages")); refresh();
    }
    void insert(String s) { type(s); }
    void load(List<Page> pages, String name, String title, String id, boolean whole) { book.replacePagesUndoable(pages); book.name = name; book.title = title; book.tags.clear(); if (whole) { try { Book was = Quillwright.files().load(id, mc); book.tags.putAll(was.tags); book.author = was.author; } catch (Exception e) { Quillwright.LOG.warn("Could not read the details of " + id, e); } book.tags.put("_id", id); } page = 0; cursor = 0; anchor = -1; dirty = true; say("Loaded " + name + ". Ctrl+Z brings the old text back."); }

    // ---- drawing
    @Override public void render(DrawContext g, int mx, int my, float d) {
        super.render(g, mx, my, d); int x = tx(); Page p = book.page(page);
        Text head = Text.translatable("book.pageIndicator", page + 1, book.size()); g.drawText(textRenderer, head, left() + 148 - textRenderer.getWidth(head), 18, INK, false);
        String flags = (p.locked() ? "Locked" : "") + (p.cont() ? "Linked" : ""); if (!flags.isEmpty()) g.drawText(textRenderer, Text.literal(flags), x, 18, 0xFF8A6D3B, false);
        int a = anchor < 0 ? 0 : Math.min(anchor, cursor), b = anchor < 0 ? 0 : Math.max(anchor, cursor);
        for (int i = 0; i < lines.size() && i < 18; i++) {
            McEngine.DrawLine l = lines.get(i); int y = TY + i * 9;
            if (a < b && a <= l.end() && b > l.start()) { int s = Math.max(a, l.start()), e = Math.min(b, l.end()); g.fill(x + (int) l.xs()[s - l.start()], y - 1, x + (int) l.xs()[e - l.start()] + (b > l.end() ? 3 : 0), y + 8, 0x663A6EA5); }
            g.drawText(textRenderer, OrderedText.styledForwardsVisitedString(text().substring(l.start(), l.end()), l.style()), x, y, i < Measurer.MAX_LINES ? INK : RED, false);
        }
        if ((System.currentTimeMillis() - blink) / 500 % 2 == 0) { int l = McEngine.lineOf(lines, cursor); if (l < 18) { int cx = x + (int) McEngine.caretX(lines, cursor), cy = TY + l * 9; g.fill(cx, cy - 1, cx + 1, cy + 8, INK); } }
        int n = Math.max(1, mc.lineCount(text())); String st = "Line " + n + " of 14, " + text().length() + " of 1024 characters"; if (System.currentTimeMillis() - noteAt < 5000) st = note;
        g.drawCenteredTextWithShadow(textRenderer, st, width / 2, 220, n > 14 && st != note ? 0xFFFF8A80 : NOTE);
    }
}
