package ee.lastpagans.recruitsrtscamera.crowd;

import com.mojang.logging.LogUtils;
import ee.lastpagans.recruitsrtscamera.crowd.config.CrowdRendererConfig;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

/**
 * GPU-instanced crowd renderer for Villager Recruits, merged from the former standalone
 * "Recruits Performance" mod (1.0.0-alpha.19). Client-only: a dedicated server loads nothing
 * but the config spec. See docs/CROWD_RENDERER.md.
 */
public final class CrowdRendering {
    public static final Logger LOGGER = LogUtils.getLogger();
    /** Mod id of the old standalone jar; if it is still installed, it keeps rendering and we stand down. */
    public static final String STANDALONE_MOD_ID = "recruitsperformance";
    private static boolean standalonePresent;

    private CrowdRendering() { }

    /** Called from the RTS mod constructor. */
    public static void bootstrap() {
        standalonePresent = ModList.get() != null && ModList.get().isLoaded(STANDALONE_MOD_ID);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, CrowdRendererConfig.SPEC,
                "recruits-rts-camera-crowd-client.toml");
        if (standalonePresent) {
            LOGGER.warn("The standalone Recruits Performance jar is installed; the crowd renderer built into "
                    + "Recruits RTS Camera is disabled to avoid drawing recruits twice. Remove recruits-performance "
                    + "to use the built-in renderer.");
        } else {
            LOGGER.info("Recruits RTS Camera crowd renderer (merged Recruits Performance 1.0.0-alpha.19) ready");
        }
    }

    /** The built-in renderer is active unless the old standalone mod is installed. */
    public static boolean active() {
        return !standalonePresent;
    }
}
