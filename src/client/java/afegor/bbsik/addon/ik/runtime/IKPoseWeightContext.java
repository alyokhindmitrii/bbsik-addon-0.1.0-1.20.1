package afegor.bbsik.addon.ik.runtime;

import java.util.Collections;
import java.util.Map;

/**
 * Per-render context carrying locator IK weights extracted from the current Pose keyframe.
 */
public final class IKPoseWeightContext
{
    private IKPoseWeightContext() {}

    private static final class State
    {
        String modelId;
        Map<String, Float> weights;
    }

    private static final ThreadLocal<State> TLS = ThreadLocal.withInitial(State::new);

    public static void set(String modelId, Map<String, Float> weights)
    {
        State state = TLS.get();
        state.modelId = modelId;
        state.weights = weights == null ? Collections.emptyMap() : weights;
    }

    public static float getWeight(String modelId, String locator)
    {
        if (modelId == null || modelId.isEmpty() || locator == null || locator.isEmpty())
        {
            return 1F;
        }

        State state = TLS.get();
        if (state.modelId == null || !modelId.equals(state.modelId) || state.weights == null || state.weights.isEmpty())
        {
            return 1F;
        }

        Float value = state.weights.get(locator);
        if (value == null)
        {
            return 1F;
        }

        float v = value;
        return v < 0F ? 0F : (v > 1F ? 1F : v);
    }

    public static void clear()
    {
        State state = TLS.get();
        state.modelId = null;
        state.weights = null;
    }
}
