package afegor.bbsik.addon.ik;

import mchorse.bbs_mod.data.types.MapType;

public class AxisConstraint
{
    public double min;
    public double max;

    public AxisConstraint()
    {
        this(-360D, 360D);
    }

    public AxisConstraint(double min, double max)
    {
        this.min = min;
        this.max = max;
    }

    public static AxisConstraint fromData(MapType data)
    {
        AxisConstraint c = new AxisConstraint();

        if (data != null)
        {
            c.min = data.getDouble("min");
            c.max = data.getDouble("max");
        }

        return c;
    }

    public MapType toData()
    {
        MapType out = new MapType(false);

        out.putDouble("min", this.min);
        out.putDouble("max", this.max);

        return out;
    }
}
