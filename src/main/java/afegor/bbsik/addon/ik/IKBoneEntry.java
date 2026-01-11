package afegor.bbsik.addon.ik;

import mchorse.bbs_mod.data.types.MapType;

public class IKBoneEntry
{
    public String name = "";
    public boolean hasConstraints = false;
    /**
     * When {@link #hasConstraints} is true, this flag controls whether constraints are applied.
     * When false, constraints are present in config but disabled ("Remove constraints" in UI).
     */
    public boolean constraintsEnabled = false;
    public AxisConstraint x = new AxisConstraint();
    public AxisConstraint y = new AxisConstraint();
    public AxisConstraint z = new AxisConstraint();

    public boolean hasPole = false;
    /**
     * When {@link #hasPole} is true, this flag controls whether pole vector is applied.
     * When false, pole settings are present in config but disabled (mirrors constraints UX).
     */
    public boolean poleEnabled = false;
    /**
        * Pole offset in the bone pivot local space, authored in model units (pixels).
        * Runtime pivot frames are in world units (blocks), so solvers scale by 1/16 when applying.
     */
    public double poleX;
    public double poleY;
    public double poleZ;

    public static IKBoneEntry fromData(MapType data)
    {
        IKBoneEntry entry = new IKBoneEntry();

        if (data == null)
        {
            return entry;
        }

        entry.name = data.getString("name", "");

        MapType constraints = data.getMap("constraints");
        if (constraints != null)
        {
            entry.hasConstraints = true;
            /* Backward compatible: old configs didn't have enabled flag, so default is enabled=true. */
            entry.constraintsEnabled = constraints.getBool("enabled", true);
            entry.x = AxisConstraint.fromData(constraints.getMap("x"));
            entry.y = AxisConstraint.fromData(constraints.getMap("y"));
            entry.z = AxisConstraint.fromData(constraints.getMap("z"));
        }

        MapType pole = data.getMap("pole");
        if (pole != null)
        {
            entry.hasPole = true;
            /* Backward compatible: if enabled flag is absent, treat as enabled. */
            entry.poleEnabled = pole.getBool("enabled", true);
            entry.poleX = pole.getDouble("x");
            entry.poleY = pole.getDouble("y");
            entry.poleZ = pole.getDouble("z");
        }

        return entry;
    }

    public MapType toData()
    {
        return this.toDataWithLabel("");
    }

    public MapType toDataWithLabel(String label)
    {
        MapType out = new MapType(false);

        if (label != null && !label.isEmpty())
        {
            out.putString("label", label);
        }

        out.putString("name", this.name);

        if (this.hasConstraints)
        {
            MapType constraints = new MapType(false);

            constraints.putBool("enabled", this.constraintsEnabled);

            constraints.put("x", this.x.toData());
            constraints.put("y", this.y.toData());
            constraints.put("z", this.z.toData());

            out.put("constraints", constraints);
        }

        if (this.hasPole)
        {
            MapType pole = new MapType(false);

            pole.putBool("enabled", this.poleEnabled);
            pole.putDouble("x", this.poleX);
            pole.putDouble("y", this.poleY);
            pole.putDouble("z", this.poleZ);

            out.put("pole", pole);
        }

        return out;
    }
}
