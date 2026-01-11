package afegor.bbsik.addon.mixin;

import mchorse.bbs_mod.cubic.ModelInstance;
import mchorse.bbs_mod.cubic.data.model.Model;
import mchorse.bbs_mod.forms.forms.Form;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.forms.renderers.ModelFormRenderer;
import mchorse.bbs_mod.ui.forms.editors.panels.UIGeneralFormPanel;
import mchorse.bbs_mod.ui.forms.editors.panels.UIFormPanel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import afegor.bbsik.addon.ik.IKConfig;
import afegor.bbsik.addon.ik.IKConfigIO;
import afegor.bbsik.addon.ui.ik.UIIKSection;

import java.util.Collections;
import java.util.List;

@Mixin(value = UIGeneralFormPanel.class, remap = false)
public class UIGeneralFormPanelMixin
{
    @Unique
    private UIIKSection bbsik$ikSection;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void bbsik$init(CallbackInfo ci)
    {
        UIFormPanel<?> panel = (UIFormPanel<?>)(Object) this;

        this.bbsik$ikSection = new UIIKSection();
        this.bbsik$ikSection.setVisible(false);

        panel.options.add(this.bbsik$ikSection.marginTop(12));
        panel.options.resize();
    }

    @Inject(method = "startEdit", at = @At("TAIL"))
    private void bbsik$startEdit(Form form, CallbackInfo ci)
    {
        UIFormPanel<?> panel = (UIFormPanel<?>)(Object) this;

        if (!(form instanceof ModelForm modelForm))
        {
            this.bbsik$ikSection.setVisible(false);
            return;
        }

        String modelId = modelForm.model.get();

        if (!IKConfigIO.isBlockbenchModel(modelId))
        {
            this.bbsik$ikSection.setVisible(false);
            return;
        }

        IKConfig cfg = IKConfigIO.read(modelId);

        ModelInstance instance = ModelFormRenderer.getModel(modelForm);
        List<String> bones = Collections.emptyList();

        if (instance != null && instance.model instanceof Model)
        {
            bones = new java.util.ArrayList<>(instance.model.getAllGroupKeys());
        }

        this.bbsik$ikSection.setVisible(true);
        this.bbsik$ikSection.setContext(modelId, bones, cfg);

        panel.options.resize();
    }
}
