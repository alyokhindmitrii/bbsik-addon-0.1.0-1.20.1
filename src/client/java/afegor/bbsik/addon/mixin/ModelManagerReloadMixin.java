package afegor.bbsik.addon.mixin;

import afegor.bbsik.addon.ik.runtime.IKRuntime;
import mchorse.bbs_mod.cubic.model.ModelManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Ensure our config cache stays coherent with BBS model reload flows (F6 → reload, watchdog reload, etc).
 */
@Mixin(value = ModelManager.class, remap = false)
public class ModelManagerReloadMixin
{
    @Inject(method = "reload", at = @At("HEAD"), require = 0)
    private void bbsik$clearIkConfigCacheOnReload(CallbackInfo ci)
    {
        IKRuntime.clearCache();
        IKRuntime.clearPoleContinuity();
    }
}
