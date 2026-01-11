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

        return out;
    }
}
