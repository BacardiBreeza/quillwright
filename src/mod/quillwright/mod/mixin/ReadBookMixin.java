package quillwright.mod.mixin;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.BookScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import quillwright.mod.*;
@Mixin(BookScreen.class)
abstract class ReadBookMixin extends Screen {
    @Shadow(remap = false) private BookScreen.Contents field_17418;
    protected ReadBookMixin(Text t) { super(t); }
    @Inject(method = "method_25426", at = @At("TAIL"), remap = false)
    private void quillwright$button(CallbackInfo ci) {
        if (field_17418.comp_2438().isEmpty() || (Object) this instanceof LibraryScreen.Reader) return;
        addDrawableChild(ButtonWidget.builder(Text.literal("Copy to library"), b -> { b.active = false; SaveRead.start(() -> field_17418, s -> b.setMessage(Text.literal(s))); }).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Copies the whole book, including text hidden past the bottom of a page. Reads it three times and checks the saved file."))).dimensions(width / 2 + 104, 4, Math.min(120, width / 2 - 108), 20).build());
    }
}
