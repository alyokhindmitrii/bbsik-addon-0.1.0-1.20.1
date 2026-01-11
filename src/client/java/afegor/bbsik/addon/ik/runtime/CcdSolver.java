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
 * CCD IK solver with constraints + pole + continuity.
 */
public final class CcdSolver
{
    private CcdSolver() {}

    private static final float EPS_LEN_SQ = 1.0e-10f;
    private static final float MAX_STEP_RAD = (float) (Math.PI / 6.0); // 30 deg

    private static String fmt3(Vector3f v)
    {
        if (v == null)
        {
            return "(null)";
        }

        return "(" + r3(v.x) + "," + r3(v.y) + "," + r3(v.z) + ")";
    }

    private static String r3(float f)
    {
        return String.format(java.util.Locale.ROOT, "%.3f", f);
    }

    public static List<Vector3f> solve(
        String modelId,
        String chainLocator,
        List<ModelGroup> groups,
        List<IKBoneEntry> entries,
        List<Vector3f> startPositions,
        Vector3f target,
        List<Quaternionf> parentWorldRot,
        Map<String, PivotFrame> frames,
        boolean debug,
        boolean full,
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

        if (target == null)
        {
            List<Vector3f> out = new ArrayList<>(n);
            for (Vector3f v : startPositions)
            {
                out.add(new Vector3f(v));
            }
            return out;
        }

        List<Vector3f> p = new ArrayList<>(n);
        for (int i = 0; i < n; i++)
        {
            p.add(new Vector3f(startPositions.get(i)));
        }

        float[] lengths = new float[n - 1];
        for (int i = 0; i < n - 1; i++)
        {
            lengths[i] = p.get(i).distance(p.get(i + 1));
        }

        Vector3f root = new Vector3f(p.get(0));
        float tolSq = tolerance * tolerance;

        Vector3f[] restDirLocal = buildRestDirections(groups, n);
        Quaternionf baseParentWorld = (parentWorldRot == null || parentWorldRot.isEmpty()) ? new Quaternionf() : new Quaternionf(parentWorldRot.get(0));

        Quaternionf[] localRot = new Quaternionf[Math.max(0, n - 1)];
        Quaternionf[] parentWorldAt = new Quaternionf[n];

        fitLocalRotationsFromPositions(p, restDirLocal, baseParentWorld, entries, localRot);
        forwardKinematicsFrom(0, p, root, restDirLocal, lengths, baseParentWorld, localRot);

        if (full && IKDebug.matchesFilters(modelId, chainLocator))
        {
            float total = 0F;
            for (float len : lengths)
            {
                total += len;
            }
            final float totalLen = total;
            final float dist = root.distance(target);
            IKDebug.full(full, modelId, chainLocator, "ccd:start:" + modelId + ":" + chainLocator,
                () -> "[BBSIK] CCD start locator=" + chainLocator +
                    " bones=" + n +
                    " root=" + fmt3(root) +
                    " target=" + fmt3(target) +
                    " dist=" + dist +
                    " totalLen=" + totalLen +
                    " maxIter=" + maxIterations +
                    " tol=" + tolerance);
        }

        for (int iter = 0; iter < maxIterations; iter++)
        {
            float errSq = p.get(n - 1).distanceSquared(target);
            if (errSq <= tolSq)
            {
                break;
            }

            if (full && IKDebug.matchesFilters(modelId, chainLocator))
            {
                int it = iter;
                IKDebug.full(full, modelId, chainLocator, "ccd:iter:" + modelId + ":" + chainLocator + ":" + iter,
                    () -> "[BBSIK] CCD iter=" + it + " err=" + (float) Math.sqrt(errSq) + " eff=" + fmt3(p.get(n - 1)));
            }

            computeParentWorldAt(baseParentWorld, localRot, parentWorldAt);

            for (int i = n - 2; i >= 0; i--)
            {
                IKBoneEntry entry = entries.get(i);
                if (entry == null)
                {
                    continue;
                }

                if (lengths[i] * lengths[i] < EPS_LEN_SQ)
                {
                    continue;
                }

                Vector3f joint = p.get(i);

                Vector3f vEff = new Vector3f(p.get(n - 1)).sub(joint);
                Vector3f vTar = new Vector3f(target).sub(joint);

                if (vEff.lengthSquared() < EPS_LEN_SQ || vTar.lengthSquared() < EPS_LEN_SQ)
                {
                    continue;
                }

                vEff.normalize();
                vTar.normalize();

                float dot = vEff.dot(vTar);
                dot = dot < -1F ? -1F : (dot > 1F ? 1F : dot);
                float angle = (float) Math.acos(dot);

                // Damped delta to avoid snapping when target is very close to the effector.
                Quaternionf qDeltaWorld = limitedRotationTo(vEff, vTar, MAX_STEP_RAD);
                if (qDeltaWorld == null)
                {
                    continue;
                }

                Quaternionf parentWorld = parentWorldAt[i] == null ? new Quaternionf(baseParentWorld) : new Quaternionf(parentWorldAt[i]);
                Quaternionf invParentWorld = new Quaternionf(parentWorld).invert();
                Quaternionf qDeltaLocal = new Quaternionf(invParentWorld).mul(qDeltaWorld).mul(parentWorld);

                Quaternionf current = localRot[i] == null ? new Quaternionf() : new Quaternionf(localRot[i]);
                Quaternionf next = new Quaternionf(qDeltaLocal).mul(current);

                if (entry.hasConstraints && entry.constraintsEnabled)
                {
                    Vector3f before = EulerUtil.toEulerBbsDegreesNoInvert(next);
                    Vector3f after = new Vector3f(before);

                    after.x = clamp((float) after.x, (float) entry.x.min, (float) entry.x.max);
                    after.y = clamp((float) after.y, (float) entry.y.min, (float) entry.y.max);
                    after.z = clamp((float) after.z, (float) entry.z.min, (float) entry.z.max);

                    next = EulerUtil.toQuaternionBbsDegreesNoInvert(after.x, after.y, after.z);

                    if (full && IKDebug.matchesFilters(modelId, chainLocator))
                    {
                        int ii = i;
                        int it = iter;
                        float angDeg = (float) Math.toDegrees(angle);
                        IKDebug.full(full, modelId, chainLocator, "ccd:joint:" + modelId + ":" + chainLocator + ":" + it + ":" + ii,
                            () -> "[BBSIK] CCD joint i=" + ii + " iter=" + it +
                                " bone=" + entry.name +
                                " angleDeg=" + angDeg +
                                " clamp before=" + fmt3(before) +
                                " after=" + fmt3(after) +
                                " eff=" + fmt3(p.get(n - 1)));
                    }
                }
                else if (full && IKDebug.matchesFilters(modelId, chainLocator))
                {
                    int ii = i;
                    int it = iter;
                    float angDeg = (float) Math.toDegrees(angle);
                    IKDebug.full(full, modelId, chainLocator, "ccd:joint:" + modelId + ":" + chainLocator + ":" + it + ":" + ii,
                        () -> "[BBSIK] CCD joint i=" + ii + " iter=" + it +
                            " bone=" + entry.name +
                            " angleDeg=" + angDeg +
                            " constraints=off" +
                            " eff=" + fmt3(p.get(n - 1)));
                }

                localRot[i] = new Quaternionf(next);

                // Rebuild downstream points deterministically from rotations (keeps lengths exact).
                forwardKinematicsFrom(i, p, root, restDirLocal, lengths, baseParentWorld, localRot);
            }

            projectPoleWithContinuity(modelId, chainLocator, p, entries, frames, full);

            // Pole moves positions; refit local rotations and re-enforce lengths.
            fitLocalRotationsFromPositions(p, restDirLocal, baseParentWorld, entries, localRot);
            forwardKinematicsFrom(0, p, root, restDirLocal, lengths, baseParentWorld, localRot);
        }

        // Final pole pass for stability.
        projectPoleWithContinuity(modelId, chainLocator, p, entries, frames, full);

        return p;
    }

    static void computeParentWorldAt(Quaternionf baseParentWorld, Quaternionf[] localRot, Quaternionf[] out)
    {
        if (out == null || out.length == 0)
        {
            return;
        }

        Quaternionf parentWorld = new Quaternionf(baseParentWorld);
        out[0] = new Quaternionf(parentWorld);

        int n = out.length;
        for (int i = 1; i < n; i++)
        {
            int seg = i - 1;
            if (localRot != null && seg >= 0 && seg < localRot.length && localRot[seg] != null)
            {
                parentWorld.mul(localRot[seg]);
            }
            out[i] = new Quaternionf(parentWorld);
        }
    }

    static void forwardKinematicsFrom(
        int startIndex,
        List<Vector3f> p,
        Vector3f root,
        Vector3f[] restDirLocal,
        float[] lengths,
        Quaternionf baseParentWorld,
        Quaternionf[] localRot
    )
    {
        int n = Math.min(p.size(), restDirLocal.length + 1);
        if (n < 2)
        {
            return;
        }

        if (startIndex <= 0)
        {
            p.set(0, new Vector3f(root));
            startIndex = 0;
        }

        Quaternionf parentWorld = new Quaternionf(baseParentWorld);
        for (int i = 0; i < startIndex; i++)
        {
            if (i < localRot.length && localRot[i] != null)
            {
                parentWorld.mul(localRot[i]);
            }
        }

        for (int i = startIndex; i < n - 1; i++)
        {
            Quaternionf lr = (i < localRot.length && localRot[i] != null) ? localRot[i] : new Quaternionf();

            Vector3f dirLocal = new Vector3f(restDirLocal[i]);
            lr.transform(dirLocal);
            if (dirLocal.lengthSquared() < EPS_LEN_SQ)
            {
                dirLocal.set(0F, 1F, 0F);
            }
            else
            {
                dirLocal.normalize();
            }

            Vector3f dirWorld = new Vector3f(dirLocal);
            new Quaternionf(parentWorld).transform(dirWorld);
            if (dirWorld.lengthSquared() < EPS_LEN_SQ)
            {
                dirWorld.set(0F, 1F, 0F);
            }
            else
            {
                dirWorld.normalize();
            }

            Vector3f pi = p.get(i);
            p.set(i + 1, new Vector3f(pi).fma(lengths[i], dirWorld));

            parentWorld.mul(lr);
        }
    }

    static void fitLocalRotationsFromPositions(
        List<Vector3f> p,
        Vector3f[] restDirLocal,
        Quaternionf baseParentWorld,
        List<IKBoneEntry> entries,
        Quaternionf[] outLocalRot
    )
    {
        int n = Math.min(Math.min(p.size(), entries.size()), restDirLocal.length + 1);
        if (n < 2)
        {
            return;
        }

        Quaternionf parentWorld = new Quaternionf(baseParentWorld);

        for (int i = 0; i < n - 1; i++)
        {
            IKBoneEntry entry = entries.get(i);

            Vector3f desiredDirWorld = new Vector3f(p.get(i + 1)).sub(p.get(i));
            if (desiredDirWorld.lengthSquared() < EPS_LEN_SQ)
            {
                outLocalRot[i] = new Quaternionf();
                continue;
            }
            desiredDirWorld.normalize();

            Quaternionf invParent = new Quaternionf(parentWorld).invert();
            Vector3f desiredDirLocal = new Vector3f(desiredDirWorld);
            invParent.transform(desiredDirLocal);
            if (desiredDirLocal.lengthSquared() < EPS_LEN_SQ)
            {
                outLocalRot[i] = new Quaternionf();
                continue;
            }
            desiredDirLocal.normalize();

            Quaternionf local = fromToMirroredX(restDirLocal[i], desiredDirLocal);

            if (entry != null && entry.hasConstraints && entry.constraintsEnabled)
            {
                Vector3f eulerDeg = EulerUtil.toEulerBbsDegreesNoInvert(local);

                eulerDeg.x = clamp((float) eulerDeg.x, (float) entry.x.min, (float) entry.x.max);
                eulerDeg.y = clamp((float) eulerDeg.y, (float) entry.y.min, (float) entry.y.max);
                eulerDeg.z = clamp((float) eulerDeg.z, (float) entry.z.min, (float) entry.z.max);

                local = EulerUtil.toQuaternionBbsDegreesNoInvert(eulerDeg.x, eulerDeg.y, eulerDeg.z);
            }

            outLocalRot[i] = new Quaternionf(local);
            parentWorld.mul(local);
        }
    }

    private static Quaternionf limitedRotationTo(Vector3f fromDir, Vector3f toDir, float maxAngle)
    {
        float dot = fromDir.dot(toDir);
        dot = dot < -1F ? -1F : (dot > 1F ? 1F : dot);

        float angle = (float) Math.acos(dot);
        if (angle < 1.0e-6f)
        {
            return null;
        }

        Vector3f axis = new Vector3f(fromDir).cross(toDir);
        if (axis.lengthSquared() < EPS_LEN_SQ)
        {
            // Near-parallel (or anti-parallel) vectors: cross is too small.
            // For the anti-parallel case (~180 deg), pick a deterministic perpendicular axis so CCD can still progress.
            if (dot < -0.9999f)
            {
                Vector3f tmp = Math.abs(fromDir.y) < 0.99f ? new Vector3f(0F, 1F, 0F) : new Vector3f(1F, 0F, 0F);
                axis.set(fromDir).cross(tmp);
                if (axis.lengthSquared() < EPS_LEN_SQ)
                {
                    return null;
                }
            }
            else
            {
                return null;
            }
        }
        axis.normalize();

        if (angle > maxAngle)
        {
            angle = maxAngle;
        }

        return new Quaternionf().fromAxisAngleRad(axis, angle);
    }

    static Vector3f[] buildRestDirections(List<ModelGroup> groups, int n)
    {
        Vector3f[] restDirLocal = new Vector3f[Math.max(0, n - 1)];

        if (groups == null || groups.size() < n)
        {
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

    static void projectPoleWithContinuity(
        String modelId,
        String chainLocator,
        List<Vector3f> p,
        List<IKBoneEntry> entries,
        Map<String, PivotFrame> frames,
        boolean full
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

            if (entry == null || entry.name == null || entry.name.isEmpty())
            {
                continue;
            }

            boolean wantsPole = entry.hasPole && entry.poleEnabled;
            PivotFrame frame = wantsPole ? frames.get(entry.name) : null;

            Vector3f A = p.get(i - 1);
            Vector3f B = p.get(i);
            Vector3f C = p.get(i + 1);

            Vector3f axis = new Vector3f(C).sub(A);
            float acLenSq = axis.lengthSquared();
            if (acLenSq < EPS_LEN_SQ)
            {
                continue;
            }
            float acLen = (float) Math.sqrt(acLenSq);
            axis.mul(1F / acLen);

            Vector3f AC = new Vector3f(C).sub(A);

            Vector3f nPole = null;
            Vector3f poleDir = null;
            Vector3f P = null;

            if (wantsPole)
            {
                // UI/config pole offsets are authored in model units (pixels). Pivot frames are in world units (blocks), so scale by 1/16.
                Vector3f offsetLocal = new Vector3f((float) entry.poleX, (float) entry.poleY, (float) entry.poleZ).mul(1F / 16F);
                if (frame == null || offsetLocal.lengthSquared() < EPS_LEN_SQ)
                {
                    IKRuntime.POLE_CONTINUITY.remove(new IKRuntime.PoleKey(modelId, chainLocator == null ? "" : chainLocator, entry.name));
                    wantsPole = false;
                }
                else
                {
                    Vector3f offsetWorld = new Vector3f(offsetLocal);
                    new Quaternionf(frame.parentRotation()).transform(offsetWorld);
                    P = new Vector3f(frame.position()).add(offsetWorld);

                    nPole = new Vector3f(P).sub(A).cross(AC);
                    if (nPole.lengthSquared() < EPS_LEN_SQ)
                    {
                        IKRuntime.POLE_CONTINUITY.remove(new IKRuntime.PoleKey(modelId, chainLocator == null ? "" : chainLocator, entry.name));
                        wantsPole = false;
                        nPole = null;
                    }
                    else
                    {
                        nPole.normalize();
                    }
                }
            }

            if (!wantsPole)
            {
                if (isSymmetricHinge(entry))
                {
                    applyHingeContinuity(modelId, chainLocator, entry.name, A, B, C, axis);
                }
                else
                {
                    IKRuntime.BEND_CONTINUITY.remove(new IKRuntime.BendKey(modelId, chainLocator == null ? "" : chainLocator, entry.name));
                }
                continue;
            }

            // Compute middle joint position in the pole plane using triangle geometry.
            // This also works in the straight-chain singularity where rotating B around AC does nothing.
            float l1 = B.distance(A);
            float l2 = B.distance(C);
            if (l1 * l1 < EPS_LEN_SQ || l2 * l2 < EPS_LEN_SQ)
            {
                continue;
            }

            float x = (l1 * l1 - l2 * l2 + acLen * acLen) / (2F * acLen);
            float h2 = l1 * l1 - x * x;
            if (h2 < 0F)
            {
                h2 = 0F;
            }
            float h = (float) Math.sqrt(h2);

            poleDir = new Vector3f(P).sub(A);
            float proj = poleDir.dot(axis);
            poleDir.fma(-proj, axis);
            if (poleDir.lengthSquared() < EPS_LEN_SQ)
            {
                // Fallback perpendicular direction.
                Vector3f tmp = Math.abs(axis.y) < 0.99f ? new Vector3f(0F, 1F, 0F) : new Vector3f(1F, 0F, 0F);
                poleDir.set(axis).cross(tmp);
            }
            if (poleDir.lengthSquared() < EPS_LEN_SQ)
            {
                continue;
            }
            poleDir.normalize();

            IKRuntime.PoleKey key = new IKRuntime.PoleKey(modelId, chainLocator == null ? "" : chainLocator, entry.name);
            Vector3f prevNormal = IKRuntime.POLE_CONTINUITY.get(key);
            if (prevNormal != null && prevNormal.lengthSquared() >= EPS_LEN_SQ && nPole != null)
            {
                // If continuity disagrees with pole, reset continuity so pole wins.
                if (prevNormal.dot(nPole) < 0F)
                {
                    prevNormal = null;
                    IKRuntime.POLE_CONTINUITY.remove(key);
                }
            }

            Vector3f chosenPos = null;
            Vector3f chosenNormal = null;
            float bestScore = -Float.MAX_VALUE;

            for (int s = 0; s < 2; s++)
            {
                float sign = (s == 0) ? 1F : -1F;

                Vector3f candPos = new Vector3f(A).fma(x, axis).fma(sign * h, poleDir);

                Vector3f candNormal = new Vector3f(candPos).sub(A).cross(AC);
                if (candNormal.lengthSquared() < EPS_LEN_SQ)
                {
                    continue;
                }
                candNormal.normalize();

                // Always prefer pole direction; continuity only stabilizes within that solution.
                float score = candNormal.dot(nPole);
                if (prevNormal != null && prevNormal.lengthSquared() >= EPS_LEN_SQ)
                {
                    score += 0.15f * candNormal.dot(prevNormal);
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
                if (full && IKDebug.matchesFilters(modelId, chainLocator))
                {
                    final Vector3f chosenPosFinal = new Vector3f(chosenPos);
                    final Vector3f poleDirFinal = poleDir != null ? new Vector3f(poleDir) : null;
                    final Vector3f polePointFinal = P != null ? new Vector3f(P) : null;
                    final float bestScoreFinal = bestScore;
                    float prevDot = prevNormal != null && prevNormal.lengthSquared() >= EPS_LEN_SQ && chosenNormal != null ? chosenNormal.dot(prevNormal) : Float.NaN;
                    float poleDot = chosenNormal != null && nPole != null ? chosenNormal.dot(nPole) : Float.NaN;

                    IKDebug.full(true, modelId, chainLocator, "pole:joint:" + modelId + ":" + chainLocator + ":" + entry.name,
                        () -> "[BBSIK] pole joint=" + entry.name +
                            " A=" + fmt3(A) +
                            " B(old)=" + fmt3(B) +
                            " C=" + fmt3(C) +
                            " P=" + fmt3(polePointFinal) +
                            " l1=" + l1 + " l2=" + l2 + " |AC|=" + acLen +
                            " x=" + x + " h=" + h +
                            " poleDir=" + fmt3(poleDirFinal) +
                            " chosen=" + fmt3(chosenPosFinal) +
                            " score=" + bestScoreFinal +
                            " prevDot=" + prevDot +
                            " poleDot=" + poleDot);
                }

                B.set(chosenPos);
                if (chosenNormal != null)
                {
                    IKRuntime.POLE_CONTINUITY.put(key, chosenNormal);
                }

                // When pole is active, also prime hinge continuity so the joint can't later flip if pole becomes invalid.
                if (chosenNormal != null)
                {
                    IKRuntime.BEND_CONTINUITY.put(new IKRuntime.BendKey(modelId, chainLocator == null ? "" : chainLocator, entry.name), new Vector3f(chosenNormal));
                }
            }
        }
    }

    static boolean isSymmetricHinge(IKBoneEntry entry)
    {
        if (entry == null || !(entry.hasConstraints && entry.constraintsEnabled))
        {
            return false;
        }

        // Count axes with a non-trivial range.
        double rx = entry.x.max - entry.x.min;
        double ry = entry.y.max - entry.y.min;
        double rz = entry.z.max - entry.z.min;

        int free = 0;
        if (Math.abs(rx) > 1.0e-4) free++;
        if (Math.abs(ry) > 1.0e-4) free++;
        if (Math.abs(rz) > 1.0e-4) free++;

        if (free != 1)
        {
            return false;
        }

        // Symmetric range around 0 on the free axis -> two valid bend solutions.
        if (Math.abs(rx) > 1.0e-4)
        {
            return entry.x.min < 0.0 && entry.x.max > 0.0;
        }
        if (Math.abs(ry) > 1.0e-4)
        {
            return entry.y.min < 0.0 && entry.y.max > 0.0;
        }
        return entry.z.min < 0.0 && entry.z.max > 0.0;
    }

    static void applyHingeContinuity(
        String modelId,
        String chainLocator,
        String jointName,
        Vector3f A,
        Vector3f B,
        Vector3f C,
        Vector3f axisUnit
    )
    {
        if (modelId == null || modelId.isEmpty() || jointName == null || jointName.isEmpty())
        {
            return;
        }

        IKRuntime.BendKey key = new IKRuntime.BendKey(modelId, chainLocator == null ? "" : chainLocator, jointName);
        Vector3f prevNormal = IKRuntime.BEND_CONTINUITY.get(key);

        Vector3f AC = new Vector3f(C).sub(A);
        Vector3f curNormal = new Vector3f(B).sub(A).cross(AC);
        float curLenSq = curNormal.lengthSquared();
        if (curLenSq >= EPS_LEN_SQ)
        {
            curNormal.mul(1F / (float) Math.sqrt(curLenSq));
        }

        if (prevNormal == null || prevNormal.lengthSquared() < EPS_LEN_SQ)
        {
            // Prime continuity from the current plane; if chain is straight, choose a deterministic normal.
            if (curLenSq >= EPS_LEN_SQ)
            {
                IKRuntime.BEND_CONTINUITY.put(key, new Vector3f(curNormal));
            }
            else
            {
                Vector3f ref = Math.abs(axisUnit.y) < 0.99f ? new Vector3f(0F, 1F, 0F) : new Vector3f(1F, 0F, 0F);
                Vector3f det = new Vector3f(axisUnit).cross(ref);
                if (det.lengthSquared() >= EPS_LEN_SQ)
                {
                    det.normalize();
                    IKRuntime.BEND_CONTINUITY.put(key, det);
                }
            }
            return;
        }

        if (curLenSq < EPS_LEN_SQ)
        {
            return;
        }

        float dot = curNormal.dot(prevNormal);
        if (dot >= 0F)
        {
            // Same side: keep updating normal slowly by overwriting.
            IKRuntime.BEND_CONTINUITY.put(key, new Vector3f(curNormal));
            return;
        }

        // Mirror B around the axis line AC to flip bend side while preserving lengths.
        Vector3f AB = new Vector3f(B).sub(A);
        float t = AB.dot(axisUnit);
        Vector3f proj = new Vector3f(axisUnit).mul(t);
        Vector3f radial = AB.sub(proj);
        if (radial.lengthSquared() < EPS_LEN_SQ)
        {
            return;
        }

        B.sub(new Vector3f(radial).mul(2F));

        // Update stored normal to the corrected one.
        IKRuntime.BEND_CONTINUITY.put(key, new Vector3f(curNormal).mul(-1F));
    }

    static float clamp(float v, float min, float max)
    {
        return v < min ? min : (v > max ? max : v);
    }

    static Quaternionf fromToMirroredX(Vector3f restDirLocal, Vector3f desiredDirLocal)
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
