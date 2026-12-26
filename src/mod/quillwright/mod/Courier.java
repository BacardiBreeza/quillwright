package quillwright.mod;
import java.util.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.BookSigningScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.BookUpdateC2SPacket;
import net.minecraft.text.Text;
/**
 * Delivers a book to the server and checks it arrived. The server sends its own copy of the item back after an edit,
 * so that copy is compared with what was sent, page by page. Up to three tries, five seconds apart: servers
 * disconnect anyone who edits a book twice within a second.
 */
public final class Courier {
    private static final int TRIES = 3, GAP = 100, SAFE = 30;
    private record Later(int at, Runnable run) {}
    private static final List<Later> later = new ArrayList<>(); private static int now, lastSent = -1000;
    private static List<String> sent; private static ItemStack mine; private static int slot, tries, sentAt; private static boolean waitingToSend, signing; public static String last = "";

    public static void after(int ticks, Runnable r) { later.add(new Later(now + ticks, r)); }
    /** True if another book edit now would risk being disconnected. */
    public static boolean tooSoon() { return now - lastSent < SAFE; }
    static void deliver(int toSlot, ItemStack stack, List<String> pages) { sent = List.copyOf(pages); mine = stack; slot = toSlot; tries = 0; signing = false; waitingToSend = true; push(); }
    /** The signing screen sends the pages itself; we only check the finished book. */
    static void expectSigned(int toSlot, List<String> pages) { sent = List.copyOf(pages); mine = null; slot = toSlot; tries = TRIES; signing = true; waitingToSend = false; sentAt = now; }
    private static void push() {
        MinecraftClient c = MinecraftClient.getInstance(); if (tooSoon() || c.getNetworkHandler() == null) return;
        c.getNetworkHandler().sendPacket(new BookUpdateC2SPacket(slot, sent, Optional.empty())); lastSent = sentAt = now; tries++; waitingToSend = false;
    }
    static void tell(String s, boolean chat) { last = s; Quillwright.LOG.info(s); var p = MinecraftClient.getInstance().player; if (p != null) p.sendMessage(Text.literal(chat ? "[Quillwright] " + s : s), !chat); }
    public static void tick() {
        now++; for (Later l : List.copyOf(later)) if (l.at <= now) { later.remove(l); try { l.run.run(); } catch (RuntimeException e) { Quillwright.LOG.error("Delayed step failed", e); } }
        if (sent == null) return; MinecraftClient c = MinecraftClient.getInstance();
        if (c.player == null) { sent = null; return; }
        ItemStack s = c.player.getInventory().getStack(slot); var writable = s.get(DataComponentTypes.field_49653); var written = s.get(DataComponentTypes.field_49606);
        if (signing) {
            if (written != null) { report(written.pages().stream().map(p -> SaveRead.text(p.comp_2369())).toList(), true); sent = null; }
            else if (writable == null || c.currentScreen == null && now - sentAt > GAP) sent = null; else if (c.currentScreen instanceof BookSigningScreen) sentAt = now; return;
        }
        if (writable == null) { sent = null; if (written == null) tell("The book left your hand before it could be checked. Your text is safe in the library's backups.", true); return; }
        if (waitingToSend) { push(); return; }
        if (s != mine) { // the server's own copy has arrived
            List<String> got = writable.pages().stream().map(p -> p.comp_2369()).toList(); if (got.equals(sent)) { report(got, false); sent = null; return; }
            if (tries >= TRIES) { report(got, false); sent = null; return; }
            if (now - sentAt >= GAP && !(c.currentScreen instanceof QuillScreen)) { mine = s; Quillwright.LOG.info("Server copy differs, sending again ({} of {})", tries + 1, TRIES); push(); } return;
        }
        if (now - sentAt >= GAP) { if (tries < TRIES && !(c.currentScreen instanceof QuillScreen)) push(); else if (tries >= TRIES) { sent = null; tell("Sent the book " + TRIES + " times, but the server hasn't confirmed it. Reopen it to check. Your text is safe in the library's backups.", true); } }
    }
    private static void report(List<String> got, boolean signed) {
        List<Integer> bad = new ArrayList<>(); for (int i = 0; i < Math.max(got.size(), sent.size()); i++) if (i >= got.size() || i >= sent.size() || !got.get(i).equals(sent.get(i))) bad.add(i + 1);
        if (bad.isEmpty()) tell((signed ? "Signed" : "Saved") + ": all " + sent.size() + (sent.size() == 1 ? " page" : " pages") + " checked with the server", false);
        else tell("The server changed or dropped text on " + (bad.size() == 1 ? "page " : "pages ") + String.join(", ", bad.stream().limit(12).map(String::valueOf).toList()) + (bad.size() > 12 ? " and more" : "") + ". Your full text is safe in the library's backups.", true);
    }
}
