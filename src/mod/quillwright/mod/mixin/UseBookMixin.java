package quillwright.mod.mixin;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import quillwright.mod.*;
@Mixin(ClientPlayerEntity.class)
abstract class UseBookMixin {
    @Inject(method = "method_7315", at = @At("HEAD"), cancellable = true, remap = false)
    private void quillwright$open(ItemStack stack, Hand hand, CallbackInfo ci) {
        var content = stack.get(DataComponentTypes.field_49653);
        if (content == null || !Quillwright.enabled) return;
        try { MinecraftClient.getInstance().setScreen(new QuillScreen((ClientPlayerEntity) (Object) this, stack, hand, content)); ci.cancel(); }
        catch (Throwable t) { Quillwright.LOG.error("Quillwright could not open; using the normal book screen", t); }
    }
}
