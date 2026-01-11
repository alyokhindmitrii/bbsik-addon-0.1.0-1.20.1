package afegor.bbsik.addon.ik.runtime;

import afegor.bbsik.addon.ik.IKChain;
import afegor.bbsik.addon.ik.IKConfig;
import afegor.bbsik.addon.ik.IKConfigIO;
import afegor.bbsik.addon.ik.IKBoneEntry;
import mchorse.bbs_mod.cubic.ModelInstance;
import mchorse.bbs_mod.cubic.data.model.Model;
import mchorse.bbs_mod.cubic.data.model.ModelGroup;
import mchorse.bbs_mod.cubic.render.ICubicRenderer;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runtime IK applier.
 *
 * Applies FABRIK to Blockbench (.bbs.json) models based on per-model config.json section.
 */
public final class IKRuntime
{
    private IKRuntime() {}

    private static final int MAX_ITERATIONS = 12;
    private static final float TOLERANCE = 1.0e-4f;

    /**
     * Lightweight cache to avoid parsing config.json every frame.
     */
    private static final class Cached
    {
        long lastModified;
        IKConfig config;
    }

    private static final Map<String, Cached> CACHE = new HashMap<>();

    /**
     * Continuity cache for pole vectors: keeps last known bend-plane normal per joint.
     * Cleared on model reload.
     */
    static final Map<PoleKey, Vector3f> POLE_CONTINUITY = new HashMap<>();

    /**
     * Continuity cache for hinge-like joints even when pole is off/invalid.
     * Used to prevent solution flipping when constraints allow both bend signs (e.g. -180..180).
     */
    static final Map<BendKey, Vector3f> BEND_CONTINUITY = new HashMap<>();

    record PoleKey(String modelId, String chainLocator, String jointName)
    {
    }

    record BendKey(String modelId, String chainLocator, String jointName)
    {
    }

    public static void clearCache()
    {
        CACHE.clear();
    }

    public static void clearPoleContinuity()
    {
        POLE_CONTINUITY.clear();
        BEND_CONTINUITY.clear();
    }

    public static boolean isEnabledForModel(String modelId)
    {
        if (modelId == null || modelId.isEmpty())
        {
            return false;
        }

        IKConfig config = getConfigCached(modelId);
        return config != null && config.enabled && config.chains != null && !config.chains.isEmpty();
    }

    public static boolean isLocatorBone(String modelId, String boneName)
    {
        if (modelId == null || modelId.isEmpty() || boneName == null || boneName.isEmpty())
        {
            return false;
        }

        IKConfig config = getConfigCached(modelId);
        if (config == null || !config.enabled || config.chains == null)
        {
            return false;
        }

        for (IKChain chain : config.chains)
        {
            if (chain == null || !chain.enabled)
            {
                continue;
            }

            if (boneName.equals(chain.locator))
            {
                return true;
            }
        }

        return false;
    }

    public static List<String> getEnabledLocators(String modelId)
    {
        if (modelId == null || modelId.isEmpty())
        {
            return java.util.Collections.emptyList();
        }

        IKConfig config = getConfigCached(modelId);
        if (config == null || !config.enabled || config.chains == null || config.chains.isEmpty())
        {
            return java.util.Collections.emptyList();
        }

        List<String> out = new ArrayList<>();

        for (IKChain chain : config.chains)
        {
            if (chain == null || !chain.enabled)
            {
                continue;
            }

            if (chain.locator != null && !chain.locator.isEmpty())
            {
                out.add(chain.locator);
            }
        }

        return out;
    }

    public static void apply(ModelInstance instance)
    {
        if (instance == null)
        {
            return;
        }

        if (!(instance.model instanceof Model model))
        {
            return;
        }

        String modelId = instance.id;

        if (modelId == null || modelId.isEmpty())
        {
            return;
        }

        // Log model seen (once) so we know the hook works.
        IKDebug.once(Boolean.getBoolean("bbsik.debugIk"), "apply:model:" + modelId, "[BBSIK] apply() called for modelId=" + modelId);

        if (!IKConfigIO.isBlockbenchModel(modelId))
        {
            return;
        }

        IKConfig config = getConfigCached(modelId);
        boolean debug = IKDebug.isEnabled(config != null && config.debug);
        boolean full = IKDebug.isFullEnabled(config != null && config.debug);

        IKDebug.once(debug, "apply:debugEnabled:" + modelId,
            "[BBSIK] debug enabled modelId=" + modelId + " full=" + full);

        // Avoid log spam: heartbeat only in full mode.
        IKDebug.throttle(full, "apply:heartbeat:" + modelId, 1500L,
            () -> "[BBSIK] heartbeat modelId=" + modelId + " modelClass=" + model.getClass().getSimpleName());

        if (config == null || !config.enabled || config.chains.isEmpty())
        {
            IKDebug.once(debug, "apply:disabled:" + modelId, "[BBSIK] IK disabled or no chains for modelId=" + modelId);
            return;
        }

        try
        {
            IKDebug.throttle(full, "apply:running:" + modelId, 1500L,
                () -> "[BBSIK] IK running for modelId=" + modelId + " chains=" + config.chains.size());
            applyToModel(modelId, model, config, debug, full);
        }
        catch (Throwable throwable)
        {
            // No runtime spam: in debug mode log stacktrace once per modelId.
            IKDebug.errorOnce(debug, "apply:exception:" + modelId,
                "[BBSIK] IK exception for modelId=" + modelId,
                throwable);
        }
    }

    private static IKConfig getConfigCached(String modelId)
    {
        File file = IKConfigIO.getModelConfigFile(modelId);

        long lm = file != null && file.exists() ? file.lastModified() : -1L;

        Cached cached = CACHE.get(modelId);

        if (cached != null && cached.lastModified == lm && cached.config != null)
        {
            return cached.config;
        }

        IKConfig cfg = IKConfigIO.read(modelId);

        boolean debug = IKDebug.isEnabled(cfg != null && cfg.debug);
        IKDebug.once(debug, "config:reload:" + modelId + ":" + lm,
            "[BBSIK] config reloaded modelId=" + modelId + " lastModified=" + lm + " enabled=" + (cfg != null && cfg.enabled) + " chains=" + (cfg != null ? cfg.chains.size() : 0));

        Cached next = cached != null ? cached : new Cached();
        next.lastModified = lm;
        next.config = cfg;

        CACHE.put(modelId, next);

        return cfg;
    }

    private static void applyToModel(String modelId, Model model, IKConfig config, boolean debug, boolean full)
    {
        // We will gather pivot frames for all bones/locators we need in one traversal.
        Set<String> wanted = new HashSet<>();

        for (IKChain chain : config.chains)
        {
            if (chain == null || !chain.enabled)
            {
                continue;
            }

            if (chain.locator != null && !chain.locator.isEmpty())
            {
                wanted.add(chain.locator);
            }

            for (IKBoneEntry bone : chain.bones)
            {
                if (bone != null && bone.name != null && !bone.name.isEmpty())
                {
                    wanted.add(bone.name);
                }
            }
        }

        if (wanted.isEmpty())
        {
            IKDebug.once(debug, "applyToModel:wantedEmpty", "[BBSIK] wanted set is empty (no locator/bones?)");
            return;
        }

        Map<String, PivotFrame> frames = new HashMap<>(wanted.size() * 2);
        collectPivotFrames(model, wanted, frames);

        IKDebug.throttle(full, "frames:count", 1500L,
            () -> "[BBSIK] captured pivot frames=" + frames.size() + "/" + wanted.size());

        for (IKChain chain : config.chains)
        {
            if (chain == null || !chain.enabled)
            {
                continue;
            }

            applyChain(modelId, model, chain, frames, debug, full);
        }
    }

    private static void applyChain(String modelId, Model model, IKChain chain, Map<String, PivotFrame> frames, boolean debug, boolean full)
    {
        if (chain.bones == null || chain.bones.size() < 2)
        {
            IKDebug.once(debug, "chain:tooShort:" + chain.locator, "[BBSIK] chain skipped: less than 2 bones locator=" + chain.locator);
            return;
        }

        if (chain.locator == null || chain.locator.isEmpty())
        {
            IKDebug.once(debug, "chain:noLocator", "[BBSIK] chain skipped: locator is empty");
            return;
        }

        PivotFrame targetFrame = frames.get(chain.locator);
        if (targetFrame == null)
        {
            IKDebug.once(debug, "chain:missingLocator:" + chain.locator, "[BBSIK] chain skipped: locator not found in frames locator=" + chain.locator);
            return;
        }

        float chainWeight = IKPoseWeightContext.getWeight(modelId, chain.locator);
        if (chainWeight <= 0F)
        {
            return;
        }

        // The config semantics: bone 1 is the end-effector, bone 2 follows it, etc (effector -> root).
        // FABRIK and our writeback logic are easier/safer in root -> effector order, so we build both.
        List<ModelGroup> groupsEffectorToRoot = new ArrayList<>(chain.bones.size());
        List<IKBoneEntry> entriesEffectorToRoot = new ArrayList<>(chain.bones.size());
        List<Vector3f> currentPositionsEffectorToRoot = new ArrayList<>(chain.bones.size());
        List<Quaternionf> parentWorldRotEffectorToRoot = new ArrayList<>(chain.bones.size());

        for (IKBoneEntry entry : chain.bones)
        {
            if (entry == null || entry.name == null || entry.name.isEmpty())
            {
                IKDebug.once(debug, "chain:badEntry:" + chain.locator, "[BBSIK] chain skipped: empty bone entry locator=" + chain.locator);
                return;
            }

            ModelGroup group = model.getGroup(entry.name);
            PivotFrame frame = frames.get(entry.name);

            if (group == null || frame == null)
            {
                IKDebug.once(debug, "chain:missingBone:" + entry.name, "[BBSIK] chain skipped: bone not found name=" + entry.name + " locator=" + chain.locator + " group=" + (group != null) + " frame=" + (frame != null));
                return;
            }

            groupsEffectorToRoot.add(group);
            entriesEffectorToRoot.add(entry);
            currentPositionsEffectorToRoot.add(new Vector3f(frame.position()));
            parentWorldRotEffectorToRoot.add(new Quaternionf(frame.parentRotation()));
        }

        List<ModelGroup> groups = reversedCopy(groupsEffectorToRoot); // root -> effector
        List<IKBoneEntry> entries = reversedCopy(entriesEffectorToRoot);
        List<Vector3f> currentPositions = reversedCopy(currentPositionsEffectorToRoot);
        List<Quaternionf> parentWorldRot = reversedCopy(parentWorldRotEffectorToRoot);

        Vector3f target = new Vector3f(targetFrame.position());

        // Sample full (very verbose) logging so it doesn't spam every frame.
        long fullIntervalMs = Long.getLong("bbsik.debugIkIntervalMs", 200L);
        boolean sampledFull = IKDebug.sampleFull(full, modelId, chain.locator, fullIntervalMs);

        if (sampledFull)
        {
            IKDebug.full(full, modelId, chain.locator, "chain:header:" + modelId + ":" + chain.locator,
                () -> "[BBSIK] chain begin modelId=" + modelId +
                    " locator=" + chain.locator +
                    " weight=" + chainWeight +
                    " bones=" + groups.size() +
                    " target=" + fmt3(target));

            StringBuilder sb = new StringBuilder();
            sb.append("[BBSIK] chain pivots locator=").append(chain.locator);
            for (int i = 0; i < entries.size(); i++)
            {
                IKBoneEntry e = entries.get(i);
                PivotFrame f = frames.get(e.name);
                sb.append("\n  [").append(i).append("] bone=").append(e.name)
                    .append(" pos=").append(fmt3(new Vector3f(f.position())))
                    .append(" parentRot=").append(fmt4(new Quaternionf(f.parentRotation())));

                if (e.hasConstraints && e.constraintsEnabled)
                {
                    sb.append(" constraints=ON")
                        .append(" x[").append(e.x.min).append("..").append(e.x.max).append("]")
                        .append(" y[").append(e.y.min).append("..").append(e.y.max).append("]")
                        .append(" z[").append(e.z.min).append("..").append(e.z.max).append("]");
                }
                else
                {
                    sb.append(" constraints=off");
                }

                if (e.hasPole && e.poleEnabled)
                {
                    sb.append(" pole=ON")
                        .append(" offset=").append(fmt3(new Vector3f((float) e.poleX, (float) e.poleY, (float) e.poleZ)));
                }
                else
                {
                    sb.append(" pole=off");
                }
            }
            IKDebug.full(full, modelId, chain.locator, "chain:pivots:" + modelId + ":" + chain.locator, sb::toString);
        }

        if (debug)
        {
            String key = "chain:input:" + modelId + ":" + chain.locator;
            IKDebug.throttle(full, key, 250L,
                () -> "[BBSIK] chain input locator=" + chain.locator +
                    " bones=" + groups.size() +
                    " order=root->effector" +
                    " target=" + fmt3(target) +
                    " p0=" + fmt3(currentPositions.get(0)) +
                    " pLast=" + fmt3(currentPositions.get(currentPositions.size() - 1))
            );
        }

        // Solve
        List<Vector3f> solved = currentPositions;

        IKChain.Solver solver = chain.solver == null ? IKChain.Solver.AUTO : chain.solver;

        boolean hasActiveConstraintsOrPole = false;
        for (IKBoneEntry e : entries)
        {
            if (e == null)
            {
                continue;
            }

            if ((e.hasConstraints && e.constraintsEnabled) || (e.hasPole && e.poleEnabled))
            {
                hasActiveConstraintsOrPole = true;
                break;
            }
        }

        IKChain.Solver effectiveSolver = solver == null ? IKChain.Solver.AUTO : solver;
        if (effectiveSolver == IKChain.Solver.AUTO)
        {
            effectiveSolver = hasActiveConstraintsOrPole ? IKChain.Solver.CCD : IKChain.Solver.FABRIK;
        }

        switch (effectiveSolver)
        {
            case CCD -> solved = CcdSolver.solve(
                modelId,
                chain.locator,
                groups,
                entries,
                currentPositions,
                target,
                parentWorldRot,
                frames,
                debug,
                sampledFull,
                MAX_ITERATIONS,
                TOLERANCE
            );
            case CONSTRAINED_FABRIK -> solved = ConstrainedFabrikSolver.solve(
                modelId,
                chain.locator,
                groups,
                entries,
                currentPositions,
                target,
                parentWorldRot,
                frames,
                MAX_ITERATIONS,
                TOLERANCE
            );
            case FABRIK ->
            {
                solved = FabrikSolver.solve(currentPositions, target, MAX_ITERATIONS, TOLERANCE);
                // FABRIK (plain) semantics: constraints/poles are applied as a post-pass.
                // Constraints are enforced during writeback (rotation clamp); pole is projected onto positions here.
                applyPoleVectors(modelId, chain.locator, solved, entries, frames);
            }
            case AUTO -> throw new IllegalStateException("AUTO must be resolved to an effective solver");
        }

        final List<Vector3f> solvedForLogs = solved;
        final Vector3f targetForLogs = target;

        IKDebug.throttle(full, "chain:solved:" + chain.locator, 1500L,
            () -> {
                Vector3f eff = solvedForLogs.get(solvedForLogs.size() - 1);
                float err = eff != null ? eff.distance(targetForLogs) : Float.NaN;
                boolean converged = !(Float.isNaN(err) || Float.isInfinite(err)) && err <= TOLERANCE;
                return "[BBSIK] chain result locator=" + chain.locator +
                    " bones=" + groups.size() +
                    " target=" + fmt3(targetForLogs) +
                    " effector=" + fmt3(eff) +
                    " err=" + err +
                    " converged=" + converged;
            });

        // Visual debug: solved polyline + pole points.
        // Gate by normal debug so it remains visible even when sampledFull is false.
        if (debug && IKDebug.matchesFilters(modelId, chain.locator))
        {
            List<Vector3f> solvedCopy = new ArrayList<>(solved.size());
            for (Vector3f v : solved)
            {
                solvedCopy.add(v == null ? null : new Vector3f(v));
            }

            List<IKVisualDebugContext.PolePoint> poles = new ArrayList<>();
            for (int i = 1; i < entries.size() - 1; i++)
            {
                IKBoneEntry e = entries.get(i);
                if (e == null || e.name == null || e.name.isEmpty())
                {
                    continue;
                }

                if (!(e.hasPole && e.poleEnabled))
                {
                    continue;
                }

                PivotFrame frame = frames.get(e.name);
                if (frame == null)
                {
                    continue;
                }

                Vector3f offsetLocal = new Vector3f((float) e.poleX, (float) e.poleY, (float) e.poleZ).mul(1F / 16F);
                if (offsetLocal.lengthSquared() < 1.0e-10f)
                {
                    continue;
                }

                Vector3f offsetWorld = new Vector3f(offsetLocal);
                new Quaternionf(frame.parentRotation()).transform(offsetWorld);

                Vector3f P = new Vector3f(frame.position()).add(offsetWorld);
                poles.add(new IKVisualDebugContext.PolePoint(e.name, P));
            }

            IKVisualDebugContext.addChain(new IKVisualDebugContext.Chain(chain.locator, solvedCopy, poles));
        }

        // Weight (0..1): blend between current rotation and IK result.

        // Writeback using the proven scheme:
        // - restDir in parent-local from initial pivots
        // - desiredDir in model-space from solved positions
        // - convert desiredDir to parent-local via inverse accumulated parentWorldRot
        // - compute from-to rotation in mirrored X space, then un-mirror via M*R*M
        // - extract Euler in BBS order and write directly to bone.current.rotate (clear rotate2)
        Quaternionf parentWorld = new Quaternionf(parentWorldRot.get(0));

        for (int i = 0; i < groups.size() - 1; i++)
        {
            ModelGroup bone = groups.get(i);
            ModelGroup child = groups.get(i + 1);
            IKBoneEntry entry = entries.get(i);

            Vector3f restDirLocal = new Vector3f(child.initial.translate).sub(bone.initial.translate).mul(1.0f / 16.0f);
            Vector3f desiredDirWorld = new Vector3f(solved.get(i + 1)).sub(solved.get(i));

            if (restDirLocal.lengthSquared() < 1.0e-8f || desiredDirWorld.lengthSquared() < 1.0e-8f)
            {
                continue;
            }

            restDirLocal.normalize();
            desiredDirWorld.normalize();

            Quaternionf invParent = new Quaternionf(parentWorld).invert();
            Vector3f desiredDirLocal = new Vector3f(desiredDirWorld);
            invParent.transform(desiredDirLocal);
            if (desiredDirLocal.lengthSquared() < 1.0e-8f)
            {
                continue;
            }
            desiredDirLocal.normalize();

            Quaternionf localRot = fromToMirroredX(restDirLocal, desiredDirLocal);
            Vector3f nextEulerDeg = EulerUtil.toEulerBbsDegreesNoInvert(localRot);

            if (entry.hasConstraints && entry.constraintsEnabled)
            {
                nextEulerDeg.x = clamp((float) nextEulerDeg.x, (float) entry.x.min, (float) entry.x.max);
                nextEulerDeg.y = clamp((float) nextEulerDeg.y, (float) entry.y.min, (float) entry.y.max);
                nextEulerDeg.z = clamp((float) nextEulerDeg.z, (float) entry.z.min, (float) entry.z.max);
            }

            if (full && debug && i == 0 && IKDebug.matchesFilters(modelId, chain.locator))
            {
                String key = "scheme:chain:" + modelId + ":" + chain.locator;
                IKDebug.throttle(true, key, 250L,
                    "[BBSIK] scheme dbg locator=" + chain.locator +
                        " bone=" + bone.id +
                        " restLocal=" + fmt3(restDirLocal) +
                        " desWorld=" + fmt3(desiredDirWorld) +
                        " desLocal=" + fmt3(desiredDirLocal) +
                        " parentW=" + fmt4(parentWorld) +
                        " rotLocal=" + fmt4(localRot) +
                        " eulerNext=" + fmt3(nextEulerDeg)
                );
            }

            Quaternionf targetRot = EulerUtil.toQuaternionBbsDegreesNoInvert(nextEulerDeg.x, nextEulerDeg.y, nextEulerDeg.z);

            Quaternionf appliedRot;

            if (chainWeight >= 1F)
            {
                appliedRot = new Quaternionf(targetRot);
            }
            else
            {
                Quaternionf baseRot = EulerUtil.toQuaternionBbsDegreesNoInvert(bone.current.rotate.x, bone.current.rotate.y, bone.current.rotate.z);
                Quaternionf baseRot2 = EulerUtil.toQuaternionBbsDegreesNoInvert(bone.current.rotate2.x, bone.current.rotate2.y, bone.current.rotate2.z);
                baseRot.mul(baseRot2);
                appliedRot = new Quaternionf(baseRot).slerp(targetRot, chainWeight);
            }
            Vector3f appliedEuler = EulerUtil.toEulerBbsDegreesNoInvert(appliedRot);

            if (entry.hasConstraints && entry.constraintsEnabled)
            {
                appliedEuler.x = clamp((float) appliedEuler.x, (float) entry.x.min, (float) entry.x.max);
                appliedEuler.y = clamp((float) appliedEuler.y, (float) entry.y.min, (float) entry.y.max);
                appliedEuler.z = clamp((float) appliedEuler.z, (float) entry.z.min, (float) entry.z.max);
            }

            bone.current.rotate.set(appliedEuler);
            bone.current.rotate2.set(0F, 0F, 0F);

            Quaternionf appliedForChain = EulerUtil.toQuaternionBbsDegreesNoInvert(appliedEuler.x, appliedEuler.y, appliedEuler.z);
            parentWorld.mul(appliedForChain);
        }

        // Keep previous behaviour: try to make the last bone visually participate
        if (groups.size() >= 2)
        {
            int i = groups.size() - 1;
            ModelGroup bone = groups.get(i);
            ModelGroup prev = groups.get(i - 1);
            IKBoneEntry entry = entries.get(i);

            Vector3f restDirLocal = new Vector3f(bone.initial.translate).sub(prev.initial.translate).mul(1.0f / 16.0f);
            Vector3f desiredDirWorld = new Vector3f(target).sub(solved.get(i));

            if (restDirLocal.lengthSquared() >= 1.0e-8f && desiredDirWorld.lengthSquared() >= 1.0e-8f)
            {
                restDirLocal.normalize();
                desiredDirWorld.normalize();

                Quaternionf invParent = new Quaternionf(parentWorld).invert();
                Vector3f desiredDirLocal = new Vector3f(desiredDirWorld);
                invParent.transform(desiredDirLocal);
                if (desiredDirLocal.lengthSquared() >= 1.0e-8f)
                {
                    desiredDirLocal.normalize();
                    Quaternionf localRot = fromToMirroredX(restDirLocal, desiredDirLocal);
                    Vector3f nextEulerDeg = EulerUtil.toEulerBbsDegreesNoInvert(localRot);

                    if (entry.hasConstraints && entry.constraintsEnabled)
                    {
                        nextEulerDeg.x = clamp((float) nextEulerDeg.x, (float) entry.x.min, (float) entry.x.max);
                        nextEulerDeg.y = clamp((float) nextEulerDeg.y, (float) entry.y.min, (float) entry.y.max);
                        nextEulerDeg.z = clamp((float) nextEulerDeg.z, (float) entry.z.min, (float) entry.z.max);
                    }

                    Quaternionf targetRot = EulerUtil.toQuaternionBbsDegreesNoInvert(nextEulerDeg.x, nextEulerDeg.y, nextEulerDeg.z);

                    Quaternionf appliedRot;

                    if (chainWeight >= 1F)
                    {
                        appliedRot = new Quaternionf(targetRot);
                    }
                    else
                    {
                        Quaternionf baseRot = EulerUtil.toQuaternionBbsDegreesNoInvert(bone.current.rotate.x, bone.current.rotate.y, bone.current.rotate.z);
                        Quaternionf baseRot2 = EulerUtil.toQuaternionBbsDegreesNoInvert(bone.current.rotate2.x, bone.current.rotate2.y, bone.current.rotate2.z);
                        baseRot.mul(baseRot2);
                        appliedRot = new Quaternionf(baseRot).slerp(targetRot, chainWeight);
                    }
                    Vector3f appliedEuler = EulerUtil.toEulerBbsDegreesNoInvert(appliedRot);

                    if (entry.hasConstraints && entry.constraintsEnabled)
                    {
                        appliedEuler.x = clamp((float) appliedEuler.x, (float) entry.x.min, (float) entry.x.max);
                        appliedEuler.y = clamp((float) appliedEuler.y, (float) entry.y.min, (float) entry.y.max);
                        appliedEuler.z = clamp((float) appliedEuler.z, (float) entry.z.min, (float) entry.z.max);
                    }

                    bone.current.rotate.set(appliedEuler);
                    bone.current.rotate2.set(0F, 0F, 0F);

                    if (full && debug && IKDebug.matchesFilters(modelId, chain.locator))
                    {
                        String key = "scheme:last:" + modelId + ":" + chain.locator;
                        IKDebug.throttle(true, key, 250L,
                            "[BBSIK] scheme dbg (last) locator=" + chain.locator +
                                " bone=" + bone.id +
                                " restLocal=" + fmt3(restDirLocal) +
                                " desWorld=" + fmt3(desiredDirWorld) +
                                " desLocal=" + fmt3(desiredDirLocal) +
                                " parentW=" + fmt4(parentWorld) +
                                " eulerNext=" + fmt3(nextEulerDeg)
                        );
                    }
                }
            }
        }
    }

    private static void applyPoleVectors(String modelId, String chainLocator, List<Vector3f> solved, List<IKBoneEntry> entries, Map<String, PivotFrame> frames)
    {
        if (modelId == null || modelId.isEmpty() || solved == null || entries == null || frames == null)
        {
            return;
        }

        int n = Math.min(solved.size(), entries.size());
        if (n < 3)
        {
            return;
        }

        // Apply per-joint pole as a post-pass on positions. This keeps segment lengths intact
        // (rotation around axis A->C preserves distances to A and C) and stabilizes bend direction.
        for (int i = 1; i < n - 1; i++)
        {
            IKBoneEntry entry = entries.get(i);

            if (entry == null || !entry.hasPole || !entry.poleEnabled)
            {
                // Pole disabled -> continuity should not apply.
                if (entry != null && entry.name != null && !entry.name.isEmpty())
                {
                    POLE_CONTINUITY.remove(new PoleKey(modelId, chainLocator == null ? "" : chainLocator, entry.name));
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

            Vector3f A = solved.get(i - 1);
            Vector3f B = solved.get(i);
            Vector3f C = solved.get(i + 1);

            if (A == null || B == null || C == null)
            {
                continue;
            }

            Vector3f axis = new Vector3f(C).sub(A);
            if (axis.lengthSquared() < 1.0e-8f)
            {
                continue;
            }
            axis.normalize();

            Vector3f offsetLocal = new Vector3f((float) entry.poleX, (float) entry.poleY, (float) entry.poleZ).mul(1F / 16F);
            if (offsetLocal.lengthSquared() < 1.0e-10f)
            {
                continue;
            }

            Vector3f offsetWorld = new Vector3f(offsetLocal);
            new Quaternionf(frame.parentRotation()).transform(offsetWorld);

            Vector3f P = new Vector3f(frame.position()).add(offsetWorld);

            Vector3f AC = new Vector3f(C).sub(A);
            Vector3f nPole = new Vector3f(P).sub(A).cross(AC);
            if (nPole.lengthSquared() < 1.0e-10f)
            {
                continue;
            }
            nPole.normalize();

            Vector3f nCur = new Vector3f(B).sub(A).cross(AC);
            if (nCur.lengthSquared() < 1.0e-10f)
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

            // Continuity: choose between +angle and -angle by comparing resulting bend-plane
            // normal to the last frame's normal for this joint.
            PoleKey key = new PoleKey(modelId, chainLocator == null ? "" : chainLocator, entry.name);
            Vector3f prevNormal = POLE_CONTINUITY.get(key);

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
                if (candNormal.lengthSquared() < 1.0e-10f)
                {
                    continue;
                }
                candNormal.normalize();

                float score;
                if (prevNormal != null && prevNormal.lengthSquared() >= 1.0e-10f)
                {
                    // Prefer closest to previous frame (continuity).
                    score = candNormal.dot(prevNormal);
                }
                else
                {
                    // First frame: prefer the pole plane.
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
                    POLE_CONTINUITY.put(key, chosenNormal);
                }
            }
        }
    }

    private static <T> List<T> reversedCopy(List<T> list)
    {
        List<T> out = new ArrayList<>(list.size());
        for (int i = list.size() - 1; i >= 0; i--)
        {
            out.add(list.get(i));
        }
        return out;
    }

    private static float clamp(float v, float min, float max)
    {
        return v < min ? min : (v > max ? max : v);
    }

    private static String fmt3(Vector3f v)
    {
        if (v == null)
        {
            return "(null)";
        }

        return "(" + r3(v.x) + "," + r3(v.y) + "," + r3(v.z) + ")";
    }

    private static String fmt4(Quaternionf q)
    {
        if (q == null)
        {
            return "(null)";
        }

        return "(" + r3(q.x) + "," + r3(q.y) + "," + r3(q.z) + "," + r3(q.w) + ")";
    }

    private static String r3(float f)
    {
        return String.format(java.util.Locale.ROOT, "%.3f", f);
    }

    private static Quaternionf fromToMirroredX(Vector3f restDirLocal, Vector3f desiredDirLocal)
    {
        Vector3f restM = new Vector3f(restDirLocal);
        Vector3f desM = new Vector3f(desiredDirLocal);

        // Mirror X (handedness fix)
        restM.x = -restM.x;
        desM.x = -desM.x;

        restM.normalize();
        desM.normalize();

        Quaternionf qMir = new Quaternionf().rotationTo(restM, desM);

        // Un-mirror via rot = M * rot * M, M = diag(-1, 1, 1)
        Matrix3f rotMir = new Matrix3f().set(qMir);
        Matrix3f mirror = new Matrix3f().scaling(-1F, 1F, 1F);
        Matrix3f rot = new Matrix3f(mirror).mul(rotMir).mul(mirror);

        return new Quaternionf().setFromNormalized(rot);
    }

    /**
     * Captures per-group pivot frame: pivot position and parent-world rotation (basis) at that pivot.
     *
     * This traversal intentionally mirrors BBS's group transformation order.
     */
    private static void collectPivotFrames(Model model, Set<String> wanted, Map<String, PivotFrame> out)
    {
        MatrixStack stack = new MatrixStack();

        for (ModelGroup group : model.topGroups)
        {
            collectPivotFramesRec(stack, group, wanted, out);
        }
    }

    private static void collectPivotFramesRec(MatrixStack stack, ModelGroup group, Set<String> wanted, Map<String, PivotFrame> out)
    {
        stack.push();

        // translateGroup then moveToPivot -> gives pivot frame in parent's rotated space
        ICubicRenderer.translateGroup(stack, group);
        ICubicRenderer.moveToGroupPivot(stack, group);

        if (wanted.contains(group.id))
        {
            Matrix4f mat = stack.peek().getPositionMatrix();

            Vector3f pos = mat.getTranslation(new Vector3f());
            Quaternionf rot = mat.getNormalizedRotation(new Quaternionf());

            out.put(group.id, new PivotFrame(pos, rot));
        }

        // Continue with the remaining operations so children inherit correct transforms.
        ICubicRenderer.rotateGroup(stack, group);
        ICubicRenderer.scaleGroup(stack, group);
        ICubicRenderer.moveBackFromGroupPivot(stack, group);

        for (ModelGroup child : group.children)
        {
            collectPivotFramesRec(stack, child, wanted, out);
        }

        stack.pop();
    }
}
