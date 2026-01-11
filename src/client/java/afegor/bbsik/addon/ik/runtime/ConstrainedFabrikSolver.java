package afegor.bbsik.addon.ik.runtime;

import afegor.bbsik.addon.ik.IKBoneEntry;
import mchorse.bbs_mod.cubic.data.model.ModelGroup;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Constrained FABRIK solver.
 *
 * Keeps the original {@link FabrikSolver} intact.
 *
 * Differences vs. plain FABRIK:
 * - Applies constraints (Euler clamp) during backward and forward sweeps, using the same mirrored-X and Euler order
 *   as IKRuntime writeback.
 * - Applies pole vector projection with continuity (chooses stable bend plane) between sweeps.
 */
public final class ConstrainedFabrikSolver
{
    private ConstrainedFabrikSolver() {}

    private static final float EPS_LEN_SQ = 1.0e-10f;

    public static List<Vector3f> solve(
        String modelId,
        String chainLocator,
        List<ModelGroup> groups,
        List<IKBoneEntry> entries,
        List<Vector3f> startPositions,
        Vector3f target,
        List<Quaternionf> parentWorldRot,
        Map<String, PivotFrame> frames,
        int maxIterations,
        float tolerance
    )
    {
        if (startPositions == null)
        {
            return null;
        }

        int n = startPositions.size();
        if (n < 2)
        {
            return startPositions;
        }

        List<Vector3f> p = new ArrayList<>(n);
        for (int i = 0; i < n; i++)
        {
            p.add(new Vector3f(startPositions.get(i)));
        }

        float[] d = new float[n - 1];
        float total = 0F;

        for (int i = 0; i < n - 1; i++)
        {
            float len = p.get(i).distance(p.get(i + 1));
            d[i] = len;
            total += len;
        }

        Vector3f root = new Vector3f(p.get(0));

        if (target == null)
        {
            return p;
        }

        float rootToTarget = root.distance(target);

        // Precompute parent-local rest directions (root->effector order) from initial pivots.
        Vector3f[] restDirLocal = buildRestDirections(groups, n);

        // Unreachable: stretch towards target.
        if (rootToTarget > total)
        {
            Vector3f dir = new Vector3f(target).sub(root);
            if (dir.lengthSquared() < EPS_LEN_SQ)
            {
                return p;
            }

            dir.normalize();

            p.set(0, root);
            for (int i = 0; i < n - 1; i++)
            {
                Vector3f next = new Vector3f(p.get(i)).fma(d[i], dir);
                p.set(i + 1, next);
            }

            // Still apply constraints/pole once to keep orientation stable.
            forwardPassWithConstraints(p, root, restDirLocal, d, entries, parentWorldRot);
            projectPoleWithContinuity(modelId, chainLocator, p, entries, frames);

            return p;
        }

        if (p.get(n - 1).distanceSquared(target) <= tolerance * tolerance)
        {
            // Already at target; still project once for stability.
            forwardPassWithConstraints(p, root, restDirLocal, d, entries, parentWorldRot);
            projectPoleWithContinuity(modelId, chainLocator, p, entries, frames);
            return p;
        }

        Vector3f[] constrainedDirWorldSnapshot = new Vector3f[n - 1];

        for (int iter = 0; iter < maxIterations; iter++)
        {
            computeConstrainedSegmentDirectionsSnapshot(
                p,
                restDirLocal,
                d,
                entries,
                parentWorldRot,
                constrainedDirWorldSnapshot
            );

            // Backward
            p.set(n - 1, new Vector3f(target));
            for (int i = n - 2; i >= 0; i--)
            {
                Vector3f pj = p.get(i + 1);

                Vector3f dirWorld = constrainedDirWorldSnapshot[i];
                if (dirWorld == null || dirWorld.lengthSquared() < EPS_LEN_SQ)
                {
                    Vector3f fallback = new Vector3f(p.get(i)).sub(pj);
                    if (fallback.lengthSquared() < EPS_LEN_SQ)
                    {
                        continue;
                    }
                    fallback.normalize();
                    dirWorld = fallback.negate();
                }

                // Place parent so that segment i points along constrained dir (parent -> child)
                p.set(i, new Vector3f(pj).fma(-d[i], dirWorld));
            }

            // Let pole influence the plane before we sweep forward.
            projectPoleWithContinuity(modelId, chainLocator, p, entries, frames);

            // Forward
            forwardPassWithConstraints(p, root, restDirLocal, d, entries, parentWorldRot);

            // And again after constraints settle.
            projectPoleWithContinuity(modelId, chainLocator, p, entries, frames);

            if (p.get(n - 1).distanceSquared(target) <= tolerance * tolerance)
            {
                break;
            }
        }

        return p;
    }

    private static Vector3f[] buildRestDirections(List<ModelGroup> groups, int n)
    {
        Vector3f[] restDirLocal = new Vector3f[Math.max(0, n - 1)];

        if (groups == null || groups.size() < n)
        {
            // Fallback: unit axis; constraints projection will effectively no-op.
            for (int i = 0; i < restDirLocal.length; i++)
            {
                restDirLocal[i] = new Vector3f(0F, 1F, 0F);
            }
            return restDirLocal;
        }

        for (int i = 0; i < n - 1; i++)
        {
            ModelGroup bone = groups.get(i);
            ModelGroup child = groups.get(i + 1);

            Vector3f dir = new Vector3f(child.initial.translate).sub(bone.initial.translate).mul(1.0f / 16.0f);
            if (dir.lengthSquared() < EPS_LEN_SQ)
            {
                dir.set(0F, 1F, 0F);
            }
            else
            {
                dir.normalize();
            }

            restDirLocal[i] = dir;
        }

        return restDirLocal;
    }

    private static void projectConstraints(
        List<Vector3f> p,
        Vector3f[] restDirLocal,
        float[] lengths,
        List<IKBoneEntry> entries,
        List<Quaternionf> parentWorldRot
    )
    {
        if (p == null || restDirLocal == null || lengths == null || entries == null || parentWorldRot == null)
        {
            return;
        }

        int n = Math.min(Math.min(p.size(), entries.size()), restDirLocal.length + 1);
        if (n < 2)
        {
            return;
        }

        Quaternionf parentWorld = parentWorldRot.isEmpty() ? new Quaternionf() : new Quaternionf(parentWorldRot.get(0));

        for (int i = 0; i < n - 1; i++)
        {
            IKBoneEntry entry = entries.get(i);
            if (entry == null)
            {
                continue;
            }

            Vector3f pi = p.get(i);
            Vector3f pj = p.get(i + 1);

            Vector3f desiredDirWorld = new Vector3f(pj).sub(pi);
            if (desiredDirWorld.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            desiredDirWorld.normalize();

            Quaternionf invParent = new Quaternionf(parentWorld).invert();
            Vector3f desiredDirLocal = new Vector3f(desiredDirWorld);
            invParent.transform(desiredDirLocal);
            if (desiredDirLocal.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            desiredDirLocal.normalize();

            Quaternionf localRot = fromToMirroredX(restDirLocal[i], desiredDirLocal);

            Quaternionf appliedRot = localRot;

            // Always keep segment length consistent, even when constraints are disabled,
            // because previous constrained joints may have moved pi.
            Vector3f dirWorldToUse = new Vector3f(desiredDirWorld);

            if (entry.hasConstraints && entry.constraintsEnabled)
            {
                Vector3f eulerDeg = EulerUtil.toEulerBbsDegreesNoInvert(localRot);

                eulerDeg.x = clamp((float) eulerDeg.x, (float) entry.x.min, (float) entry.x.max);
                eulerDeg.y = clamp((float) eulerDeg.y, (float) entry.y.min, (float) entry.y.max);
                eulerDeg.z = clamp((float) eulerDeg.z, (float) entry.z.min, (float) entry.z.max);

                appliedRot = EulerUtil.toQuaternionBbsDegreesNoInvert(eulerDeg.x, eulerDeg.y, eulerDeg.z);

                Vector3f constrainedDirLocal = new Vector3f(restDirLocal[i]);
                appliedRot.transform(constrainedDirLocal);
                if (constrainedDirLocal.lengthSquared() >= EPS_LEN_SQ)
                {
                    constrainedDirLocal.normalize();

                    Vector3f constrainedDirWorld = new Vector3f(constrainedDirLocal);
                    new Quaternionf(parentWorld).transform(constrainedDirWorld);
                    if (constrainedDirWorld.lengthSquared() >= EPS_LEN_SQ)
                    {
                        constrainedDirWorld.normalize();
                        dirWorldToUse = constrainedDirWorld;
                    }
                }
            }

            float len = lengths[i];
            p.set(i + 1, new Vector3f(pi).fma(len, dirWorldToUse));

            parentWorld.mul(appliedRot);
        }
    }

    private static void forwardPassWithConstraints(
        List<Vector3f> p,
        Vector3f root,
        Vector3f[] restDirLocal,
        float[] lengths,
        List<IKBoneEntry> entries,
        List<Quaternionf> parentWorldRot
    )
    {
        if (p == null || root == null || restDirLocal == null || lengths == null || entries == null)
        {
            return;
        }

        int n = Math.min(Math.min(p.size(), entries.size()), restDirLocal.length + 1);
        if (n < 2)
        {
            return;
        }

        p.set(0, new Vector3f(root));

        Quaternionf parentWorld = (parentWorldRot == null || parentWorldRot.isEmpty()) ? new Quaternionf() : new Quaternionf(parentWorldRot.get(0));

        for (int i = 0; i < n - 1; i++)
        {
            IKBoneEntry entry = entries.get(i);
            if (entry == null)
            {
                continue;
            }

            Vector3f pi = p.get(i);
            Vector3f pj = p.get(i + 1);

            Vector3f desiredDirWorld = new Vector3f(pj).sub(pi);
            if (desiredDirWorld.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            desiredDirWorld.normalize();

            Quaternionf invParent = new Quaternionf(parentWorld).invert();
            Vector3f desiredDirLocal = new Vector3f(desiredDirWorld);
            invParent.transform(desiredDirLocal);
            if (desiredDirLocal.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            desiredDirLocal.normalize();

            Quaternionf localRot = fromToMirroredX(restDirLocal[i], desiredDirLocal);
            Quaternionf appliedRot = localRot;

            if (entry.hasConstraints && entry.constraintsEnabled)
            {
                Vector3f eulerDeg = EulerUtil.toEulerBbsDegreesNoInvert(localRot);

                eulerDeg.x = clamp((float) eulerDeg.x, (float) entry.x.min, (float) entry.x.max);
                eulerDeg.y = clamp((float) eulerDeg.y, (float) entry.y.min, (float) entry.y.max);
                eulerDeg.z = clamp((float) eulerDeg.z, (float) entry.z.min, (float) entry.z.max);

                appliedRot = EulerUtil.toQuaternionBbsDegreesNoInvert(eulerDeg.x, eulerDeg.y, eulerDeg.z);
            }

            Vector3f dirLocal = new Vector3f(restDirLocal[i]);
            appliedRot.transform(dirLocal);
            if (dirLocal.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            dirLocal.normalize();

            Vector3f dirWorld = new Vector3f(dirLocal);
            new Quaternionf(parentWorld).transform(dirWorld);
            if (dirWorld.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            dirWorld.normalize();

            float len = lengths[i];
            p.set(i + 1, new Vector3f(pi).fma(len, dirWorld));

            parentWorld.mul(appliedRot);
        }
    }

    private static void computeConstrainedSegmentDirectionsSnapshot(
        List<Vector3f> p,
        Vector3f[] restDirLocal,
        float[] lengths,
        List<IKBoneEntry> entries,
        List<Quaternionf> parentWorldRot,
        Vector3f[] outDirWorld
    )
    {
        if (p == null || restDirLocal == null || lengths == null || entries == null || outDirWorld == null)
        {
            return;
        }

        int n = Math.min(Math.min(p.size(), entries.size()), restDirLocal.length + 1);
        if (n < 2)
        {
            return;
        }

        Quaternionf parentWorld = (parentWorldRot == null || parentWorldRot.isEmpty()) ? new Quaternionf() : new Quaternionf(parentWorldRot.get(0));

        for (int i = 0; i < n - 1; i++)
        {
            IKBoneEntry entry = entries.get(i);
            if (entry == null)
            {
                outDirWorld[i] = null;
                continue;
            }

            Vector3f pi = p.get(i);
            Vector3f pj = p.get(i + 1);

            Vector3f desiredDirWorld = new Vector3f(pj).sub(pi);
            if (desiredDirWorld.lengthSquared() < EPS_LEN_SQ)
            {
                outDirWorld[i] = null;
                continue;
            }
            desiredDirWorld.normalize();

            Quaternionf invParent = new Quaternionf(parentWorld).invert();
            Vector3f desiredDirLocal = new Vector3f(desiredDirWorld);
            invParent.transform(desiredDirLocal);
            if (desiredDirLocal.lengthSquared() < EPS_LEN_SQ)
            {
                outDirWorld[i] = null;
                continue;
            }
            desiredDirLocal.normalize();

            Quaternionf localRot = fromToMirroredX(restDirLocal[i], desiredDirLocal);
            Quaternionf appliedRot = localRot;

            if (entry.hasConstraints && entry.constraintsEnabled)
            {
                Vector3f eulerDeg = EulerUtil.toEulerBbsDegreesNoInvert(localRot);

                eulerDeg.x = clamp((float) eulerDeg.x, (float) entry.x.min, (float) entry.x.max);
                eulerDeg.y = clamp((float) eulerDeg.y, (float) entry.y.min, (float) entry.y.max);
                eulerDeg.z = clamp((float) eulerDeg.z, (float) entry.z.min, (float) entry.z.max);

                appliedRot = EulerUtil.toQuaternionBbsDegreesNoInvert(eulerDeg.x, eulerDeg.y, eulerDeg.z);
            }

            Vector3f dirLocal = new Vector3f(restDirLocal[i]);
            appliedRot.transform(dirLocal);
            if (dirLocal.lengthSquared() < EPS_LEN_SQ)
            {
                outDirWorld[i] = null;
                continue;
            }
            dirLocal.normalize();

            Vector3f dirWorld = new Vector3f(dirLocal);
            new Quaternionf(parentWorld).transform(dirWorld);
            if (dirWorld.lengthSquared() < EPS_LEN_SQ)
            {
                outDirWorld[i] = null;
                continue;
            }
            dirWorld.normalize();
            outDirWorld[i] = dirWorld;

            parentWorld.mul(appliedRot);
        }
    }

    private static void projectPoleWithContinuity(
        String modelId,
        String chainLocator,
        List<Vector3f> p,
        List<IKBoneEntry> entries,
        Map<String, PivotFrame> frames
    )
    {
        if (modelId == null || modelId.isEmpty() || p == null || entries == null || frames == null)
        {
            return;
        }

        int n = Math.min(p.size(), entries.size());
        if (n < 3)
        {
            return;
        }

        for (int i = 1; i < n - 1; i++)
        {
            IKBoneEntry entry = entries.get(i);

            if (entry == null || !entry.hasPole || !entry.poleEnabled)
            {
                if (entry != null && entry.name != null && !entry.name.isEmpty())
                {
                    IKRuntime.POLE_CONTINUITY.remove(new IKRuntime.PoleKey(modelId, chainLocator == null ? "" : chainLocator, entry.name));
                }
                continue;
            }

            if (entry.name == null || entry.name.isEmpty())
            {
                continue;
            }

            PivotFrame frame = frames.get(entry.name);
            if (frame == null)
            {
                continue;
            }

            Vector3f A = p.get(i - 1);
            Vector3f B = p.get(i);
            Vector3f C = p.get(i + 1);

            Vector3f axis = new Vector3f(C).sub(A);
            if (axis.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            axis.normalize();

            Vector3f offsetLocal = new Vector3f((float) entry.poleX, (float) entry.poleY, (float) entry.poleZ).mul(1F / 16F);
            if (offsetLocal.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }

            Vector3f offsetWorld = new Vector3f(offsetLocal);
            new Quaternionf(frame.parentRotation()).transform(offsetWorld);
            Vector3f P = new Vector3f(frame.position()).add(offsetWorld);

            Vector3f AC = new Vector3f(C).sub(A);
            Vector3f nPole = new Vector3f(P).sub(A).cross(AC);
            if (nPole.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            nPole.normalize();

            Vector3f nCur = new Vector3f(B).sub(A).cross(AC);
            if (nCur.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            nCur.normalize();

            float dot = nCur.dot(nPole);
            dot = dot < -1F ? -1F : (dot > 1F ? 1F : dot);

            float angle = (float) Math.acos(dot);
            if (angle < 1.0e-6f)
            {
                continue;
            }

            IKRuntime.PoleKey key = new IKRuntime.PoleKey(modelId, chainLocator == null ? "" : chainLocator, entry.name);
            Vector3f prevNormal = IKRuntime.POLE_CONTINUITY.get(key);

            Vector3f chosenPos = null;
            Vector3f chosenNormal = null;
            float bestScore = -Float.MAX_VALUE;

            for (int s = 0; s < 2; s++)
            {
                float signed = (s == 0) ? angle : -angle;

                Quaternionf q = new Quaternionf().fromAxisAngleRad(axis, signed);
                Vector3f v = new Vector3f(B).sub(A);
                q.transform(v);
                Vector3f candPos = new Vector3f(A).add(v);

                Vector3f candNormal = new Vector3f(candPos).sub(A).cross(AC);
                if (candNormal.lengthSquared() < EPS_LEN_SQ)
                {
                    continue;
                }
                candNormal.normalize();

                float score;
                if (prevNormal != null && prevNormal.lengthSquared() >= EPS_LEN_SQ)
                {
                    score = candNormal.dot(prevNormal);
                }
                else
                {
                    score = candNormal.dot(nPole);
                }

                if (score > bestScore)
                {
                    bestScore = score;
                    chosenPos = candPos;
                    chosenNormal = candNormal;
                }
            }

            if (chosenPos != null)
            {
                B.set(chosenPos);
                if (chosenNormal != null)
                {
                    IKRuntime.POLE_CONTINUITY.put(key, chosenNormal);
                }
            }
        }
    }

    private static float clamp(float v, float min, float max)
    {
        return v < min ? min : (v > max ? max : v);
    }

    /**
     * Same mirrored-X handedness fix used by IKRuntime writeback.
     */
    private static Quaternionf fromToMirroredX(Vector3f restDirLocal, Vector3f desiredDirLocal)
    {
        Vector3f restM = new Vector3f(restDirLocal);
        Vector3f desM = new Vector3f(desiredDirLocal);

        restM.x = -restM.x;
        desM.x = -desM.x;

        restM.normalize();
        desM.normalize();

        Quaternionf qMir = new Quaternionf().rotationTo(restM, desM);

        Matrix3f rotMir = new Matrix3f().set(qMir);
        Matrix3f mirror = new Matrix3f().scaling(-1F, 1F, 1F);
        Matrix3f rot = new Matrix3f(mirror).mul(rotMir).mul(mirror);

        return new Quaternionf().setFromNormalized(rot);
    }
}
