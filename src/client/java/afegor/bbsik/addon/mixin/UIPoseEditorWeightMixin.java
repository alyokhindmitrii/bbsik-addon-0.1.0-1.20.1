package afegor.bbsik.addon.mixin;

import afegor.bbsik.addon.ik.runtime.IKRuntime;
import afegor.bbsik.addon.pose.BbsikPoseTransformWeightAccess;
import afegor.bbsik.addon.ui.pose.BbsikPoseKeyframeWeightUiAccess;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.pose.UIPoseEditor;
import mchorse.bbs_mod.utils.pose.Pose;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = UIPoseEditor.class, remap = false)
public class UIPoseEditorWeightMixin
{
    @Inject(method = "pickBone", at = @At("TAIL"), require = 0)
    private void bbsik$afterPickBone(String bone, CallbackInfo ci)
    {
        Object self = this;
        if (!(self instanceof BbsikPoseKeyframeWeightUiAccess access))
        {
            return;
        }

        UILabel weightLabel = access.bbsik$getWeightLabel();
        UITrackpad weight = access.bbsik$getWeightTrackpad();
        if (weight == null || weightLabel == null)
        {
            return;
        }

        UIPoseEditor editor = (UIPoseEditor) self;
        Pose pose = editor.getPose();
        if (pose == null || bone == null)
        {
            return;
        }

        PoseTransform t = pose.get(bone);
        if (t instanceof BbsikPoseTransformWeightAccess w)
        {
            weight.setValue(w.bbsik$getWeight());
        }
        else
        {
            weight.setValue(1F);
        }

        String modelId = access.bbsik$getWeightModelId();
        boolean canEdit = IKRuntime.isLocatorBone(modelId, bone);
        weight.setEnabled(canEdit);

        weightLabel.setVisible(editor.fix.isVisible());
        weight.setVisible(editor.fix.isVisible());
    }
}
