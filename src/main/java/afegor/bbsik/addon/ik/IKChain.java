package afegor.bbsik.addon.ik;

import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.ListType;
import mchorse.bbs_mod.data.types.MapType;

import java.util.ArrayList;
import java.util.List;

public class IKChain
{
    public enum Solver
    {
        AUTO("auto", "Auto"),
        CCD("ccd", "CCD"),
        FABRIK("fabrik", "FABRIK"),
        CONSTRAINED_FABRIK("constrainedfabrik", "Constrained FABRIK");

        public final String id;
        public final String ui;

        Solver(String id, String ui)
        {
            this.id = id;
            this.ui = ui;
        }

        public static Solver fromId(String id)
        {
            if (id == null)
            {
                return AUTO;
            }

            String v = id.trim().toLowerCase(java.util.Locale.ROOT);
            return switch (v)
            {
                case "ccd" -> CCD;
                case "fabrik" -> FABRIK;
                case "constrainedfabrik", "constrained_fabrik", "constrained-fabrik" -> CONSTRAINED_FABRIK;
                case "auto" -> AUTO;
                default -> AUTO;
            };
        }

        public static Solver fromUi(String ui)
        {
            if (ui == null)
            {
                return AUTO;
            }

            String v = ui.trim();
            for (Solver s : values())
            {
                if (s.ui.equalsIgnoreCase(v))
                {
                    return s;
                }
            }

            return fromId(v);
        }
    }

    public boolean enabled = true;
    public String locator = "";
    public Solver solver = Solver.AUTO;
    public final List<IKBoneEntry> bones = new ArrayList<>();

    public static IKChain fromData(MapType data)
    {
        IKChain chain = new IKChain();

        if (data == null)
        {
            return chain;
        }

        chain.enabled = data.getBool("enabled", true);
        chain.locator = data.getString("locator", "");
        chain.solver = Solver.fromId(data.getString("solver", "auto"));

        ListType bones = data.getList("bones");
        if (bones != null)
        {
            for (BaseType boneType : bones)
            {
                if (boneType != null && boneType.isMap())
                {
                    chain.bones.add(IKBoneEntry.fromData(boneType.asMap()));
                }
            }
        }

        return chain;
    }

    public MapType toData()
    {
        MapType out = new MapType(false);
        ListType bones = new ListType();

        for (int i = 0; i < this.bones.size(); i++)
        {
            IKBoneEntry entry = this.bones.get(i);
            bones.add(entry.toDataWithLabel("bone " + (i + 1)));
        }

        out.putBool("enabled", this.enabled);
        out.putString("locator", this.locator);
        out.putString("solver", this.solver == null ? "auto" : this.solver.id);
        out.put("bones", bones);

        return out;
    }
}
