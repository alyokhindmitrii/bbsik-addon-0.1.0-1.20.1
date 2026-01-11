package afegor.bbsik.addon;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BBSIKAddon implements ModInitializer
{
    public static final String MOD_ID = "bbsik-addon";

    private static final Logger LOGGER = LoggerFactory.getLogger("BBSIK");

    @Override
    public void onInitialize()
    {
        boolean isBbsLoaded = FabricLoader.getInstance().isModLoaded("bbs");

        if (!isBbsLoaded)
        {
            return;
        }

        LOGGER.info("[BBSIK] addon initialized");
    }
}
