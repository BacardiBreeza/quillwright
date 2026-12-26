package quillwright.mod.mixin;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import quillwright.mod.Courier;
@Mixin(MinecraftClient.class)
abstract class TickMixin {
    @Inject(method = "method_1574", at = @At("TAIL"), remap = false)
    private void quillwright$tick(CallbackInfo ci) { Courier.tick(); }
}
