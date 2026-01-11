package afegor.bbsik.addon.mixin;

import afegor.bbsik.addon.pose.BbsikPoseTransformWeightAccess;
import mchorse.bbs_mod.data.types.MapType;
import mchorse.bbs_mod.utils.interps.IInterp;
import mchorse.bbs_mod.utils.interps.Lerps;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import mchorse.bbs_mod.utils.pose.Transform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PoseTransform.class, remap = false)
public class PoseTransformWeightMixin implements BbsikPoseTransformWeightAccess
{
    @Unique
    private static final String BBSIK_WEIGHT_KEY = "bbsik_weight";

    @Unique
    private static final float BBSIK_WEIGHT_EPS = 1.0e-6F;

    /** Default = 1 (full IK) */
    @Unique
    private float bbsik$weight = 1F;

    @Override
    public float bbsik$getWeight()
    {
        return this.bbsik$weight;
    }

    @Override
    public void bbsik$setWeight(float value)
    {
        this.bbsik$weight = normalize01(value);
    }

    @Inject(method = "identity", at = @At("TAIL"))
    private void bbsik$identity(CallbackInfo ci)
    {
        this.bbsik$weight = 1F;
    }

    @Inject(method = "copy(Lmchorse/bbs_mod/utils/pose/Transform;)V", at = @At("TAIL"))
    private void bbsik$copy(Transform transform, CallbackInfo ci)
    {
        if (transform instanceof BbsikPoseTransformWeightAccess access)
        {
            this.bbsik$weight = normalize01(access.bbsik$getWeight());
        }
        else
        {
            this.bbsik$weight = 1F;
        }
    }

    @Inject(method = "lerp(Lmchorse/bbs_mod/utils/pose/Transform;F)V", at = @At("HEAD"))
    private void bbsik$lerp(Transform transform, float a, CallbackInfo ci)
    {
        if (transform instanceof BbsikPoseTransformWeightAccess access)
        {
            this.bbsik$weight = normalize01(Lerps.lerp(this.bbsik$weight, access.bbsik$getWeight(), a));
        }
    }

    @Inject(method = "lerp(Lmchorse/bbs_mod/utils/pose/Transform;Lmchorse/bbs_mod/utils/pose/Transform;Lmchorse/bbs_mod/utils/pose/Transform;Lmchorse/bbs_mod/utils/pose/Transform;Lmchorse/bbs_mod/utils/interps/IInterp;F)V", at = @At("TAIL"))
    private void bbsik$lerp4(Transform preA, Transform a, Transform b, Transform postB, IInterp interp, float x, CallbackInfo ci)
    {
        if (preA instanceof BbsikPoseTransformWeightAccess preA1 && a instanceof BbsikPoseTransformWeightAccess a1 && b instanceof BbsikPoseTransformWeightAccess b1 && postB instanceof BbsikPoseTransformWeightAccess postB1)
        {
            this.bbsik$weight = normalize01((float) interp.interpolate(IInterp.context.set(preA1.bbsik$getWeight(), a1.bbsik$getWeight(), b1.bbsik$getWeight(), postB1.bbsik$getWeight(), x)));
        }
    }

    @Inject(method = "toData", at = @At("TAIL"))
    private void bbsik$toData(MapType data, CallbackInfo ci)
    {
        if (data == null)
        {
            return;
        }

        float w = normalize01(this.bbsik$weight);

        if (w != 1F)
        {
            data.putFloat(BBSIK_WEIGHT_KEY, w);
        }
    }

    @Inject(method = "fromData", at = @At("TAIL"))
    private void bbsik$fromData(MapType data, CallbackInfo ci)
    {
        if (data == null)
        {
            this.bbsik$weight = 1F;
            return;
        }

        this.bbsik$weight = normalize01(data.getFloat(BBSIK_WEIGHT_KEY, 1F));
    }

    @Inject(method = "equals", at = @At("RETURN"), cancellable = true)
    private void bbsik$equals(Object obj, CallbackInfoReturnable<Boolean> cir)
    {
        if (!cir.getReturnValue())
        {
            return;
        }

        if (obj instanceof BbsikPoseTransformWeightAccess access)
        {
            cir.setReturnValue(this.bbsik$weight == access.bbsik$getWeight());
        }
    }

    @Unique
    private static float clamp01(float v)
    {
        return v < 0F ? 0F : (v > 1F ? 1F : v);
    }

    @Unique
    private static float normalize01(float v)
    {
        float c = clamp01(v);

        if (Math.abs(c) <= BBSIK_WEIGHT_EPS)
        {
            return 0F;
        }

        if (Math.abs(1F - c) <= BBSIK_WEIGHT_EPS)
        {
            return 1F;
        }

        return c;
    }
}
