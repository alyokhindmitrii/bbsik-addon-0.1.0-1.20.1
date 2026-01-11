package afegor.bbsik.addon.mixin;

import afegor.bbsik.addon.pose.BbsikPoseTransformWeightAccess;
import afegor.bbsik.addon.ik.runtime.IKRuntime;
import afegor.bbsik.addon.ui.pose.BbsikPoseKeyframeWeightUiAccess;
import mchorse.bbs_mod.forms.FormUtils;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.input.keyframes.UIKeyframes;
import mchorse.bbs_mod.ui.framework.elements.input.keyframes.factories.UIPoseKeyframeFactory;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.ui.framework.elements.input.keyframes.UIKeyframeSheet;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.utils.pose.Pose;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import mchorse.bbs_mod.utils.keyframes.Keyframe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = UIPoseKeyframeFactory.UIPoseFactoryEditor.class, remap = false)
public class UIPoseFactoryEditorWeightMixin implements BbsikPoseKeyframeWeightUiAccess
{
    @Shadow private UIKeyframes editor;
    @Shadow private Keyframe<Pose> keyframe;

    @Unique
    private UITrackpad bbsik$weight;

    @Unique
    private UILabel bbsik$weightLabel;

    @Unique
    private String bbsik$modelId = "";

    @Inject(method = "<init>", at = @At("TAIL"))
    private void bbsik$init(UIKeyframes editor, Keyframe<Pose> keyframe, CallbackInfo ci)
    {
        UIKeyframeSheet sheet = editor == null ? null : editor.getGraph().getSheet(keyframe);
        if (sheet != null && FormUtils.getForm(sheet.property) instanceof ModelForm modelForm)
        {
            String modelId = modelForm.model.get();
            this.bbsik$modelId = modelId == null ? "" : modelId;
        }

        this.bbsik$weightLabel = UI.label(IKey.raw("Weight")).labelAnchor(0F, 0.5F);

        this.bbsik$weight = new UITrackpad((v) ->
        {
            Object self = this;
            UIPoseKeyframeFactory.UIPoseFactoryEditor poseEditor = (UIPoseKeyframeFactory.UIPoseFactoryEditor) self;

            String bone = poseEditor.getGroup();
            if (!IKRuntime.isLocatorBone(this.bbsik$modelId, bone))
            {
                return;
            }

            if (poseEditor.transform.getTransform() instanceof PoseTransform)
            {
                float value = v.floatValue();
                this.bbsik$setWeight(value);
            }
        });

        this.bbsik$weight.limit(0D, 1D).increment(1D).values(0.1, 0.05D, 0.2D);
        this.bbsik$weight.tooltip(IKey.raw("Weight (0..1) — IK strength for the selected locator bone. Locked for non-locator bones."));
    }

    @Override
    public UITrackpad bbsik$getWeightTrackpad()
    {
        return this.bbsik$weight;
    }

    @Override
    public UILabel bbsik$getWeightLabel()
    {
        return this.bbsik$weightLabel;
    }

    @Override
    public String bbsik$getWeightModelId()
    {
        return this.bbsik$modelId;
    }

    @Unique
    private void bbsik$setWeight(float value)
    {
        float clamped = value < 0F ? 0F : (value > 1F ? 1F : value);

        // Apply to selection exactly like FIX does.
        UIPoseKeyframeFactory.UIPoseFactoryEditor poseEditor = (UIPoseKeyframeFactory.UIPoseFactoryEditor) (Object) this;
        String group = poseEditor.getGroup();

        UIPoseKeyframeFactory.UIPoseFactoryEditor.apply(this.editor, this.keyframe, group, (poseT) ->
        {
            if (poseT instanceof BbsikPoseTransformWeightAccess access)
            {
                access.bbsik$setWeight(clamped);
            }
        });
    }
}
