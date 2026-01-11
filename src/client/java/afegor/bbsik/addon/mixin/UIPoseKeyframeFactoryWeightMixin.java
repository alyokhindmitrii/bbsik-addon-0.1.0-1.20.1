package afegor.bbsik.addon.mixin;

import afegor.bbsik.addon.pose.BbsikPoseTransformWeightAccess;
import afegor.bbsik.addon.ui.pose.BbsikPoseKeyframeWeightUiAccess;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.framework.elements.input.keyframes.factories.UIPoseKeyframeFactory;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = UIPoseKeyframeFactory.class, remap = false)
public class UIPoseKeyframeFactoryWeightMixin
{
    @Shadow public UIPoseKeyframeFactory.UIPoseFactoryEditor poseEditor;

    @Inject(
        method = "resize",
        at = @At(
            value = "INVOKE",
            target = "Lmchorse/bbs_mod/ui/framework/elements/input/keyframes/factories/UIKeyframeFactory;resize()V",
            shift = At.Shift.BEFORE
        ),
        require = 0
    )
    private void bbsik$beforeSuperResize(CallbackInfo ci)
    {
        if (!(this.poseEditor instanceof BbsikPoseKeyframeWeightUiAccess access))
        {
            return;
        }

        UILabel weightLabel = access.bbsik$getWeightLabel();
        UITrackpad weight = access.bbsik$getWeightTrackpad();
        if (weight == null || weightLabel == null)
        {
            return;
        }

        // Initialize displayed value from current bone selection.
        if (this.poseEditor.transform.getTransform() instanceof PoseTransform t)
        {
            if (t instanceof BbsikPoseTransformWeightAccess w)
            {
                weight.setValue(w.bbsik$getWeight());
            }
            else
            {
                weight.setValue(1F);
            }
        }

        UIElement fixParent = this.poseEditor.fix.getParent();
        if (fixParent == null)
        {
            return;
        }

        UIElement oldLabelParent = weightLabel.getParent();
        if (oldLabelParent != null && oldLabelParent != fixParent)
        {
            oldLabelParent.remove(weightLabel);
        }

        UIElement oldParent = weight.getParent();
        if (oldParent != null && oldParent != fixParent)
        {
            oldParent.remove(weight);
        }

        if (weightLabel.getParent() != fixParent)
        {
            fixParent.addAfter(this.poseEditor.fix, weightLabel);
        }

        if (weight.getParent() != fixParent)
        {
            fixParent.addAfter(weightLabel, weight);
        }

        // Mirror visibility of FIX; keeps layout stable without extra logic.
        weightLabel.setVisible(this.poseEditor.fix.isVisible());
        weight.setVisible(this.poseEditor.fix.isVisible());
    }
}
