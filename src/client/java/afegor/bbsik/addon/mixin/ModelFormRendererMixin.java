package afegor.bbsik.addon.mixin;

import afegor.bbsik.addon.ik.runtime.IKPoseWeightContext;
import afegor.bbsik.addon.ik.runtime.IKRuntime;
import afegor.bbsik.addon.ik.runtime.IKVisualDebugContext;
import afegor.bbsik.addon.ik.runtime.IKVisualDebugRenderer;
import afegor.bbsik.addon.pose.BbsikPoseTransformWeightAccess;
import mchorse.bbs_mod.cubic.ModelInstance;
import mchorse.bbs_mod.forms.entities.IEntity;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.forms.renderers.ModelFormRenderer;
import mchorse.bbs_mod.ui.framework.elements.utils.StencilMap;
import mchorse.bbs_mod.utils.colors.Color;
import mchorse.bbs_mod.utils.pose.Pose;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashMap;
import java.util.List;
import java.util.function.Supplier;

@Mixin(value = ModelFormRenderer.class, remap = false)
public class ModelFormRendererMixin
{
    @Unique
    private boolean bbsik$ikAppliedThisRender;

    @Unique
    private Matrix4f bbsik$visualDebugMatrix;

    @Inject(method = "renderModel", at = @At("HEAD"), require = 0)
    private void bbsik$resetApplyIkOnce(IEntity target, Supplier<ShaderProgram> program, MatrixStack stack, ModelInstance model, int light, int overlay, Color color, boolean ui, StencilMap stencilMap, float transition, CallbackInfo ci)
    {
        this.bbsik$ikAppliedThisRender = false;
        this.bbsik$visualDebugMatrix = null;
        IKVisualDebugContext.clear();
    }

    @Unique
    private void bbsik$applyIkOnce(ModelInstance model)
    {
        if (this.bbsik$ikAppliedThisRender)
        {
            return;
        }

        this.bbsik$ikAppliedThisRender = true;

        try
        {
            IKRuntime.apply(model);
        }
        finally
        {
            IKPoseWeightContext.clear();
        }
    }

    @Inject(method = "getPose", at = @At("RETURN"), require = 0)
    private void bbsik$captureLocatorWeights(CallbackInfoReturnable<Pose> cir)
    {
        IKPoseWeightContext.clear();

        ModelForm form = ((ModelFormRenderer) (Object) this).getForm();
        if (form == null)
        {
            return;
        }

        String modelId = form.model.get();
        if (!IKRuntime.isEnabledForModel(modelId))
        {
            return;
        }

        Pose pose = cir.getReturnValue();
        if (pose == null)
        {
            return;
        }

        List<String> locators = IKRuntime.getEnabledLocators(modelId);
        if (locators.isEmpty())
        {
            return;
        }

        HashMap<String, Float> weights = new HashMap<>(locators.size() * 2);

        for (String locator : locators)
        {
            PoseTransform t = pose.transforms.get(locator);
            float w = 1F;
            if (t instanceof BbsikPoseTransformWeightAccess access)
            {
                w = access.bbsik$getWeight();
            }
            weights.put(locator, w);
        }

        IKPoseWeightContext.set(modelId, weights);
    }

    @Inject(
        method = "renderModel",
        at = @At(
            value = "INVOKE",
            target = "Lmchorse/bbs_mod/cubic/ModelInstance;render(Lnet/minecraft/client/util/math/MatrixStack;Ljava/util/function/Supplier;Lmchorse/bbs_mod/utils/colors/Color;IILmchorse/bbs_mod/ui/framework/elements/utils/StencilMap;Lmchorse/bbs_mod/obj/shapes/ShapeKeys;Lmchorse/bbs_mod/resources/Link;)V",
            shift = At.Shift.BEFORE
        ),
        require = 0
    )
    private void bbsik$applyIkBeforeRender(IEntity target, Supplier<ShaderProgram> program, MatrixStack stack, ModelInstance model, int light, int overlay, Color color, boolean ui, StencilMap stencilMap, float transition, CallbackInfo ci)
    {
        this.bbsik$applyIkOnce(model);

        if (stack != null)
        {
            this.bbsik$visualDebugMatrix = new Matrix4f(stack.peek().getPositionMatrix());
        }
    }

    @Inject(
        method = "renderModel",
        at = @At(
            value = "INVOKE",
            target = "Lmchorse/bbs_mod/cubic/ModelInstance;render(Lnet/minecraft/client/util/math/MatrixStack;Ljava/util/function/Supplier;Lmchorse/bbs_mod/utils/colors/Color;IILmchorse/bbs_mod/ui/framework/elements/utils/StencilMap;Lmchorse/bbs_mod/obj/shapes/ShapeKeys;Lmchorse/bbs_mod/resources/Link;)V",
            shift = At.Shift.AFTER
        ),
        require = 0
    )
    private void bbsik$visualDebugAfterRender(IEntity target, Supplier<ShaderProgram> program, MatrixStack stack, ModelInstance model, int light, int overlay, Color color, boolean ui, StencilMap stencilMap, float transition, CallbackInfo ci)
    {
        IKVisualDebugRenderer.render(this.bbsik$visualDebugMatrix);
    }

    @Inject(
        method = "renderModel",
        at = @At(
            value = "INVOKE",
            target = "Lmchorse/bbs_mod/cubic/ModelInstance;render(Lnet/minecraft/client/util/math/MatrixStack;Ljava/util/function/Supplier;Lmchorse/bbs_mod/utils/colors/Color;IILmchorse/bbs_mod/ui/framework/elements/utils/StencilMap;Lmchorse/bbs_mod/obj/shapes/ShapeKeys;)V",
            shift = At.Shift.BEFORE
        ),
        require = 0
    )
    private void bbsik$applyIkBeforeRender$noLink(IEntity target, Supplier<ShaderProgram> program, MatrixStack stack, ModelInstance model, int light, int overlay, Color color, boolean ui, StencilMap stencilMap, float transition, CallbackInfo ci)
    {
        this.bbsik$applyIkOnce(model);

        if (stack != null)
        {
            this.bbsik$visualDebugMatrix = new Matrix4f(stack.peek().getPositionMatrix());
        }
    }

    @Inject(
        method = "renderModel",
        at = @At(
            value = "INVOKE",
            target = "Lmchorse/bbs_mod/cubic/ModelInstance;render(Lnet/minecraft/client/util/math/MatrixStack;Ljava/util/function/Supplier;Lmchorse/bbs_mod/utils/colors/Color;IILmchorse/bbs_mod/ui/framework/elements/utils/StencilMap;Lmchorse/bbs_mod/obj/shapes/ShapeKeys;)V",
            shift = At.Shift.AFTER
        ),
        require = 0
    )
    private void bbsik$visualDebugAfterRender$noLink(IEntity target, Supplier<ShaderProgram> program, MatrixStack stack, ModelInstance model, int light, int overlay, Color color, boolean ui, StencilMap stencilMap, float transition, CallbackInfo ci)
    {
        IKVisualDebugRenderer.render(this.bbsik$visualDebugMatrix);
    }
}
