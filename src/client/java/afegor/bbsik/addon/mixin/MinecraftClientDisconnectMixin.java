package afegor.bbsik.addon.mixin;

import afegor.bbsik.addon.ik.runtime.IKRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clear continuity caches when leaving a world/server.
 */
@Mixin(MinecraftClient.class)
public class MinecraftClientDisconnectMixin
{
    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screen/Screen;)V", at = @At("HEAD"), require = 0)
    private void bbsik$clearContinuityOnDisconnect(Screen screen, CallbackInfo ci)
    {
        IKRuntime.clearCache();
        IKRuntime.clearPoleContinuity();
    }

    @Inject(method = "setWorld(Lnet/minecraft/client/world/ClientWorld;)V", at = @At("HEAD"), require = 0)
    private void bbsik$clearContinuityOnWorldUnload(ClientWorld world, CallbackInfo ci)
    {
        if (world == null)
        {
            IKRuntime.clearCache();
            IKRuntime.clearPoleContinuity();
        }
    }
}
