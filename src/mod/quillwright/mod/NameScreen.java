package quillwright.mod;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.*;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import quillwright.core.Book;
/** Names a book: a library name of any length, and the 15-character title it is signed with. */
final class NameScreen extends Screen {
    private final QuillScreen parent; private final boolean save; private TextFieldWidget name, title; private ButtonWidget ok; private String n, t;
    NameScreen(QuillScreen parent, boolean save) { super(Text.literal("Name this book")); this.parent = parent; this.save = save; n = parent.book.name.isBlank() ? parent.firstWords() : parent.book.name; t = parent.book.title; }
    @Override protected void init() {
        int x = width / 2 - 100; name = addDrawableChild(new TextFieldWidget(textRenderer, x, 54, 200, 20, Text.literal("Name"))); name.setMaxLength(60); name.setText(n); title = addDrawableChild(new TextFieldWidget(textRenderer, x, 98, 200, 20, Text.literal("In-game title"))); title.setMaxLength(Book.MAX_TITLE); title.setText(t);
        ok = addDrawableChild(ButtonWidget.builder(Text.literal(save ? "Save to library" : "Save name"), b -> finish()).dimensions(x, 144, 98, 20).build()); addDrawableChild(ButtonWidget.builder(Text.translatable("gui.cancel"), b -> close()).dimensions(width / 2 + 2, 144, 98, 20).build());
        name.setChangedListener(s -> { n = s; hint(); }); title.setChangedListener(s -> t = s); hint(); setInitialFocus(name);
    }
    private void hint() { ok.active = !n.isBlank(); title.setPlaceholder(Text.literal(Book.shorten(n, Book.MAX_TITLE)).withColor(0xFF9A9A9A)); }
    private void finish() { if (n.isBlank()) return; parent.named(n, t, save); client.setScreen(parent); }
    @Override public boolean keyPressed(KeyInput k) { if (k.isEnter() && !(getFocused() instanceof ButtonWidget)) { finish(); return true; } return super.keyPressed(k); }
    @Override public void close() { client.setScreen(parent); }
    @Override public void render(DrawContext g, int mx, int my, float d) {
        super.render(g, mx, my, d); int x = width / 2 - 100; g.drawCenteredTextWithShadow(textRenderer, getTitle(), width / 2, 20, 0xFFFFFFFF); g.drawText(textRenderer, "Name in your library", x, 42, 0xFFC8C8C8, true); g.drawText(textRenderer, "Title when signed (" + t.length() + " of 15)", x, 86, 0xFFC8C8C8, true); g.drawText(textRenderer, "Leave the title empty to use the name.", x, 124, 0xFF9A9A9A, true);
    }
}
