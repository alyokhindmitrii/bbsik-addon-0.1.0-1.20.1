package afegor.bbsik.addon.ik.runtime;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * World-space pivot frame at a ModelGroup pivot.
 *
 * position: pivot position in the same space BBS uses for rendering (blocks).
 * parentRotation: normalized rotation basis inherited from parents at that pivot.
 */
public record PivotFrame(Vector3f position, Quaternionf parentRotation)
{
}
