package ee.lastpagans.recruitsrtscamera;

import com.mojang.logging.LogUtils;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.registry.RTSEntities;
import ee.lastpagans.recruitsrtscamera.registry.RTSSounds;
import ee.lastpagans.recruitsrtscamera.registry.RTSParticles;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.config.RTSClientConfig;
import ee.lastpagans.recruitsrtscamera.compat.TrottingWagonsCompat;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

@Mod(RecruitsRTSCameraMod.MOD_ID)
public final class RecruitsRTSCameraMod {
    public static final String MOD_ID = "recruits_rts_camera";
    public static final Logger LOGGER = LogUtils.getLogger();

    public RecruitsRTSCameraMod() {
        var modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ee.lastpagans.recruitsrtscamera.crowd.CrowdRendering.bootstrap();
        RTSEntities.register(modBus);
        RTSSounds.register(modBus);
        RTSParticles.register(modBus);
        TrottingWagonsCompat.register(modBus);

        ModLoadingContext.get().registerConfig(
                ModConfig.Type.SERVER,
                RTSServerConfig.SERVER,
                "recruits-rts-camera-server.toml"
        );
        ModLoadingContext.get().registerConfig(
                ModConfig.Type.CLIENT,
                RTSClientConfig.CLIENT,
                "recruits-rts-camera-client.toml"
        );
        RTSCameraNetwork.register();
        // Officer-origin providers (e.g. a settlements mod) may only register under the id of a
        // mod that is really loaded; installed here, before any other mod's setup can register.
        ee.lastpagans.recruitsrtscamera.api.officer.OfficerIntegration.installModVerifier(
                id -> net.minecraftforge.fml.ModList.get() != null && net.minecraftforge.fml.ModList.get().isLoaded(id));
        ee.lastpagans.recruitsrtscamera.api.subtype.RegimentSubtypeIntegration.installModVerifier(
                id -> net.minecraftforge.fml.ModList.get() != null && net.minecraftforge.fml.ModList.get().isLoaded(id));
        // Training-ground authorization: exactly one trusted provider mod id ("settlements" unless
        // the server operator sets -Drecruits_rts.trainingGroundProvider=<modid>). Registration
        // closes when the server starts (see DrillService.onServerAboutToStart).
        ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundIntegration.configure(
                System.getProperty("recruits_rts.trainingGroundProvider", "settlements"),
                id -> net.minecraftforge.fml.ModList.get() != null && net.minecraftforge.fml.ModList.get().isLoaded(id));
        ee.lastpagans.recruitsrtscamera.battle.DrillService.installExecutor();
    }
}
