package quillwright.mod;
import java.util.*;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import quillwright.core.*;
/** Every alphabet the game can draw, each shown in itself, plus dividers and ornaments. */
final class LetteringScreen extends Screen {
    private final QuillScreen parent; private int scope, top; private boolean ornaments;
    LetteringScreen(QuillScreen parent) { super(Text.literal("Lettering")); this.parent = parent; scope = parent.selected() ? 0 : 1; }
    @Override protected void init() {
        int w = Math.min(150, (width - 20) / 2), x = width / 2 - w - 2, rows = Math.max(1, (height - 84) / 20);
        addDrawableChild(ButtonWidget.builder(Text.literal("Change: " + (scope == 0 ? "selected text" : scope == 1 ? "this page" : "whole book")), b -> { scope = (scope + 1) % 3; if (scope == 0 && !parent.selected()) scope = 1; clearAndInit(); }).dimensions(x, 24, w, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(ornaments ? "Show alphabets" : "Show dividers"), b -> { ornaments = !ornaments; top = 0; clearAndInit(); }).dimensions(x + w + 4, 24, w, 20).build());
        List<String[]> l = new ArrayList<>(); if (ornaments) for (String s : Craft.ORNAMENTS) { if (!s.isBlank()) l.add(new String[]{s, s}); } else for (var s : Lettering.all()) l.add(new String[]{s.id(), Lettering.convert(s.name(), s.id())});
        int max = Math.max(0, (l.size() + 1) / 2 - rows); top = Math.max(0, Math.min(top, max));
        for (int i = top * 2; i < Math.min(l.size(), (top + rows) * 2); i++) { String[] e = l.get(i); int y = 50 + (i / 2 - top) * 20; addDrawableChild(ButtonWidget.builder(Text.literal(e[1]), b -> { client.setScreen(parent); if (ornaments) parent.insert(e[0]); else parent.letter(e[0], scope); }).dimensions(x + i % 2 * (w + 4), y, w, 18).build()); }
        addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), b -> close()).dimensions(width / 2 - 50, height - 26, 100, 20).build());
    }
    @Override public boolean mouseScrolled(double x, double y, double h, double v) { int t = top; top = Math.max(0, top - (int) Math.signum(v)); if (t != top) clearAndInit(); return true; }
    @Override public void close() { client.setScreen(parent); }
    @Override public void render(DrawContext g, int mx, int my, float d) { super.render(g, mx, my, d); g.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFFFF); }
}
