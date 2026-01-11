package afegor.bbsik.addon.ui.pose;

import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;

public interface BbsikPoseKeyframeWeightUiAccess
{
    UITrackpad bbsik$getWeightTrackpad();

    UILabel bbsik$getWeightLabel();

    /**
     * Model id (from {@link mchorse.bbs_mod.forms.forms.ModelForm#model}) or empty if not available.
     */
    String bbsik$getWeightModelId();
}
