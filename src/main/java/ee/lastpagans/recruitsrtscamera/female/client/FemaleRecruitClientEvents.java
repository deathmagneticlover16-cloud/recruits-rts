package ee.lastpagans.recruitsrtscamera.female.client;

import com.talhanation.recruits.client.render.RecruitHumanRenderer;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.female.FemaleRecruits;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class FemaleRecruitClientEvents {
    private FemaleRecruitClientEvents() { }

    /** Adds the figure layer to every Recruits human renderer (including addon subclasses). */
    @SubscribeEvent
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        if (!FemaleRecruits.wildfireLoaded()) return;
        for (EntityType<?> type : ForgeRegistries.ENTITY_TYPES) {
            EntityRenderer<?> renderer;
            try {
                renderer = event.getRenderer((EntityType) type);
            } catch (RuntimeException notLiving) {
                continue;
            }
            if (renderer instanceof RecruitHumanRenderer human) {
                human.addLayer(new RecruitFigureLayer(human));
            }
        }
    }

    @SubscribeEvent
    public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            RecruitFigureGeometry.clear();
            RecruitArmorLook.clear();
        });
    }
}
