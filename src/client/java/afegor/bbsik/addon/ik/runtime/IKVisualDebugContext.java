package afegor.bbsik.addon.ik.runtime;

import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Per-render thread-local storage for IK visual debug geometry.
 */
public final class IKVisualDebugContext
{
    private IKVisualDebugContext() {}

    private static final ThreadLocal<List<Chain>> CHAINS = ThreadLocal.withInitial(ArrayList::new);

    public static void clear()
    {
        CHAINS.get().clear();
    }

    public static void addChain(Chain chain)
    {
        if (chain == null)
        {
            return;
        }

        CHAINS.get().add(chain);
    }

    public static List<Chain> snapshot()
    {
        List<Chain> list = CHAINS.get();
        if (list.isEmpty())
        {
            return Collections.emptyList();
        }

        return new ArrayList<>(list);
    }

    public static final class Chain
    {
        public final String locator;
        public final List<Vector3f> solvedPositions;
        public final List<PolePoint> polePoints;

        public Chain(String locator, List<Vector3f> solvedPositions, List<PolePoint> polePoints)
        {
            this.locator = locator == null ? "" : locator;
            this.solvedPositions = solvedPositions == null ? List.of() : solvedPositions;
            this.polePoints = polePoints == null ? List.of() : polePoints;
        }
    }

    public static final class PolePoint
    {
        public final String joint;
        public final Vector3f position;

        public PolePoint(String joint, Vector3f position)
        {
            this.joint = joint == null ? "" : joint;
            this.position = position;
        }
    }
}
