package afegor.bbsik.addon.ik;

import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.ListType;
import mchorse.bbs_mod.data.types.MapType;

import java.util.ArrayList;
import java.util.List;

public class IKConfig
{
    public boolean enabled = false;
    public boolean debug = false;
    public final List<IKChain> chains = new ArrayList<>();

    public static IKConfig fromRoot(MapType root)
    {
        IKConfig cfg = new IKConfig();

        if (root == null || !root.has(IKConstants.IK_KEY, BaseType.TYPE_MAP))
        {
            return cfg;
        }

        MapType data = root.getMap(IKConstants.IK_KEY);

        cfg.enabled = data.getBool("enabled", false);
        cfg.debug = data.getBool("debug", false);

        ListType chains = data.getList("chains");
        if (chains != null)
        {
            for (BaseType chainType : chains)
            {
                if (chainType != null && chainType.isMap())
                {
                    cfg.chains.add(IKChain.fromData(chainType.asMap()));
                }
            }
        }

        return cfg;
    }

    public MapType toSectionData()
    {
        MapType out = new MapType(false);
        ListType chains = new ListType();

        for (IKChain chain : this.chains)
        {
            chains.add(chain.toData());
        }

        out.putBool("enabled", this.enabled);
        out.putBool("debug", this.debug);
        out.put("chains", chains);

        return out;
    }
}
