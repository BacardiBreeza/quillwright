package quillwright.mod;
import java.util.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.BookScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.text.*;
import net.minecraft.util.Formatting;
import quillwright.core.*;
/**
 * Copies books out of the game. The game holds a page's whole text even when only 14 lines can be seen, so hidden
 * text is copied too. Each book is read three times and the fullest version of every page is kept, then the saved
 * file is read back and compared.
 */
public final class SaveRead {
    /** Start copying the book on screen. `status` is told how it is going. */
    public static void start(java.util.function.Supplier<BookScreen.Contents> screen, java.util.function.Consumer<String> status) {
        List<String> best = new ArrayList<>(); ItemStack held = held(screen.get().comp_2438().size()); pass(screen, held, best, 1, status);
    }
    private static void pass(java.util.function.Supplier<BookScreen.Contents> screen, ItemStack held, List<String> best, int n, java.util.function.Consumer<String> status) {
        status.accept("Copying, " + n + " of 3"); fullest(best, screen.get().comp_2438().stream().map(SaveRead::text).toList()); if (held != null) fullest(best, pages(held));
        if (n < 3) Courier.after(8, () -> pass(screen, held, best, n + 1, status));
        else { var w = held == null ? null : held.get(DataComponentTypes.field_49606); Result r = keep(best, w == null ? "" : w.comp_2419().comp_2369(), w == null ? "" : w.comp_2420()); status.accept(r.ok ? "Copied " + best.size() + (best.size() == 1 ? " page" : " pages") : "Could not copy"); Courier.tell(r.message, true); }
    }
    private static ItemStack held(int pages) { var p = MinecraftClient.getInstance().player; if (p != null) for (ItemStack s : List.of(p.getMainHandStack(), p.getOffHandStack())) if (pages(s) != null && pages(s).size() == pages) return s; return null; }
    /** Every page of a book item, unfiltered; null if it is not a book. */
    static List<String> pages(ItemStack s) {
        var w = s.get(DataComponentTypes.field_49606); if (w != null) return w.pages().stream().map(p -> text(p.comp_2369())).toList();
        var q = s.get(DataComponentTypes.field_49653); return q == null ? null : q.pages().stream().map(p -> p.comp_2369()).toList();
    }
    static void fullest(List<String> best, List<String> read) { for (int i = 0; i < read.size(); i++) if (i >= best.size()) best.add(read.get(i)); else if (read.get(i).length() > best.get(i).length()) best.set(i, read.get(i)); }
    public record Result(boolean ok, boolean already, String message) {}
    /** Save the exact copy, check it, and add a repaired copy if the book needs one. */
    static Result keep(List<String> text, String title, String author) {
        try {
            BookFile f = Quillwright.files(); var m = Quillwright.engine(); String was = f.same(text); if (was != null) return new Result(true, true, "\"" + was + "\" is already in your library, word for word.");
            Book b = new Book(m); b.setPages(text.stream().map(Page::of).toList()); b.author = author; String first = BookFile.guessName(text); if (author.isBlank()) b.author = BookFile.guessAuthor(text); else b.author = author.replaceAll("\u00a7.", "");
            b.name = title.isBlank() ? first : title.replaceAll("\u00a7.", ""); b.title = Book.shorten(title.replaceAll("\u00a7.", ""), Book.MAX_TITLE); String id = f.freeId(b.name); f.save(id, b);
            if (!f.load(id, m).pages().stream().map(Page::text).toList().equals(text)) return new Result(false, false, "The saved copy of \"" + id + "\" doesn't match the book. Try again.");
            String msg = "Copied \"" + id + "\": all " + text.size() + (text.size() == 1 ? " page" : " pages") + ", checked."; Repair r = Repair.of(b, m);
            if (r.changed()) { r.book.name = b.name + " (repaired)"; if (r.damagedChars > 0) r.book.tags.put("Damaged text", String.join(" | ", r.damaged.subList(0, Math.min(40, r.damaged.size())))); f.save(f.freeId(r.book.name), r.book); msg += " " + r.summary() + " The repaired copy has " + r.book.size() + " pages."; } else if (r.damagedChars > 0) msg += " " + r.summary();
            return new Result(true, false, msg);
        } catch (Exception e) { Quillwright.LOG.error("Could not copy book", e); return new Result(false, false, "Could not copy this book: " + e.getMessage()); }
    }
    /** Copy every book in your inventory. */
    static String everything() {
        var p = MinecraftClient.getInstance().player; if (p == null) return "Join a world first"; int made = 0, had = 0, bad = 0; var inv = p.getInventory();
        for (int i = 0; i < inv.size(); i++) { ItemStack s = inv.getStack(i); List<String> a = pages(s); if (a == null || a.stream().allMatch(String::isBlank)) continue; List<String> best = new ArrayList<>(a); fullest(best, pages(s)); var w = s.get(DataComponentTypes.field_49606); Result r = keep(best, w == null ? "" : w.comp_2419().comp_2369(), w == null ? "" : w.comp_2420()); if (!r.ok) { bad++; Courier.tell(r.message, true); } else if (r.already) had++; else { made++; Courier.tell(r.message, true); } }
        return "Copied " + made + (made == 1 ? " book" : " books") + (had > 0 ? ", " + had + " already saved" : "") + (bad > 0 ? ", " + bad + " failed" : "");
    }
    /** Styled text back to formatting codes. */
    static String text(Text t) {
        StringBuilder b = new StringBuilder(); String[] last = {""};
        t.visit((s, str) -> {
            String code = ""; if (s.getColor() != null) for (Formatting f : Formatting.values()) if (f.isColor() && f.getColorValue() != null && f.getColorValue() == s.getColor().getRgb()) code = "\u00a7" + f.getCode();
            if (s.isObfuscated()) code += "\u00a7k"; if (s.isBold()) code += "\u00a7l"; if (s.isStrikethrough()) code += "\u00a7m"; if (s.isUnderlined()) code += "\u00a7n"; if (s.isItalic()) code += "\u00a7o";
            if (!code.equals(last[0])) { b.append(last[0].isEmpty() ? "" : "\u00a70").append(code); last[0] = code; } b.append(str); return Optional.empty();
        }, Style.EMPTY);
        return b.toString();
    }
}
