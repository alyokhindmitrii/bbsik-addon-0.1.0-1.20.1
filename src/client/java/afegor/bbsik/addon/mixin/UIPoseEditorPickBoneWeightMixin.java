package afegor.bbsik.addon.mixin;

import afegor.bbsik.addon.pose.BbsikPoseTransformWeightAccess;
import afegor.bbsik.addon.ui.pose.BbsikPoseKeyframeWeightUiAccess;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.utils.pose.UIPoseEditor;
import mchorse.bbs_mod.utils.pose.Pose;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = UIPoseEditor.class, remap = false)
public class UIPoseEditorPickBoneWeightMixin
{
    @Shadow public UITrackpad fix;

    @Inject(method = "pickBone", at = @At("TAIL"))
    private void bbsik$afterPickBone(String bone, CallbackInfo ci)
    {
        Object self = this;
        if (!(self instanceof BbsikPoseKeyframeWeightUiAccess access))
        {
            return;
        }

        UITrackpad weight = access.bbsik$getWeightTrackpad();
        if (weight == null)
        {
            return;
        }

        Pose pose = ((UIPoseEditor) self).getPose();
        if (pose == null || bone == null)
        {
            return;
        }

        // Keep behavior consistent with vanilla: if FIX is hidden (no bones), hide weight too.
        weight.setVisible(this.fix != null && this.fix.isVisible());

        PoseTransform t = pose.get(bone);
        if (t instanceof BbsikPoseTransformWeightAccess w)
        {
            weight.setValue(w.bbsik$getWeight());
        }
        else
        {
            weight.setValue(1F);
        }
    }
}
