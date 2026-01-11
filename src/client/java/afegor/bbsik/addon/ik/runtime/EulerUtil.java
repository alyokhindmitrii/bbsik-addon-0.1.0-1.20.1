package afegor.bbsik.addon.ik.runtime;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Euler<->Quaternion conversions with the addon-specific convention:
 * - Before converting euler->quat, invert X.
 * - After converting quat->euler, invert X back.
 *
 * IMPORTANT:
 * BBS applies group rotations in Z->Y->X order (see ICubicRenderer.rotateGroup).
 * These helpers therefore use ZYX order so that writing back into group.current.rotate
 * produces the same orientation as the quaternion.
 */
public final class EulerUtil
{
    private EulerUtil() {}

    private static final float RAD_TO_DEG = (float) (180.0 / Math.PI);
    private static final float DEG_TO_RAD = (float) (Math.PI / 180.0);

    public static Quaternionf toQuaternionBbsDegrees(float xDeg, float yDeg, float zDeg)
    {
        float x = -xDeg * DEG_TO_RAD;
        float y = yDeg * DEG_TO_RAD;
        float z = zDeg * DEG_TO_RAD;

        // BBS rotation application order is Z, Y, X
        return new Quaternionf().rotationZYX(z, y, x);
    }

    /**
     * Same as {@link #toQuaternionBbsDegrees(float, float, float)} but without any X inversion.
     * Useful when handedness/mirroring is handled elsewhere (e.g. mirror-unmirror matrix trick).
     */
    public static Quaternionf toQuaternionBbsDegreesNoInvert(float xDeg, float yDeg, float zDeg)
    {
        float x = xDeg * DEG_TO_RAD;
        float y = yDeg * DEG_TO_RAD;
        float z = zDeg * DEG_TO_RAD;

        return new Quaternionf().rotationZYX(z, y, x);
    }

    public static Vector3f toEulerBbsDegrees(Quaternionf q)
    {
        Vector3f radZYX = new Vector3f();
        new Quaternionf(q).normalize().getEulerAnglesZYX(radZYX);

        // Per JOML docs: angles are always returned as angle around X in .x,
        // around Y in .y and around Z in .z (independent of rotation sequence).
        float x = radZYX.x;
        float y = radZYX.y;
        float z = radZYX.z;

        // Invert X back
        x = -x;

        return new Vector3f(x * RAD_TO_DEG, y * RAD_TO_DEG, z * RAD_TO_DEG);
    }

    /**
     * Same as {@link #toEulerBbsDegrees(Quaternionf)} but without any X inversion.
     */
    public static Vector3f toEulerBbsDegreesNoInvert(Quaternionf q)
    {
        Vector3f radZYX = new Vector3f();
        new Quaternionf(q).normalize().getEulerAnglesZYX(radZYX);

        float x = radZYX.x;
        float y = radZYX.y;
        float z = radZYX.z;

        return new Vector3f(x * RAD_TO_DEG, y * RAD_TO_DEG, z * RAD_TO_DEG);
    }
}
