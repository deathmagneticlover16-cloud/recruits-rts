package ee.lastpagans.recruitsrtscamera.female.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.DyeableLeatherItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.ForgeHooksClient;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Textures for drawing the chest shape over a chestplate. Only standard-shaped armor qualifies:
 * items with their own armor model (Epic Knights, uniform packs) have no chest cell we could map onto
 * a wedge, so those recruits stay flat rather than get a mis-textured box.
 */
public final class RecruitArmorLook {
    public record Look(ResourceLocation texture, int tint, ResourceLocation overlay) { }

    private static final ConcurrentHashMap<Item, Boolean> STANDARD = new ConcurrentHashMap<>();
    private static HumanoidModel<LivingEntity> fallback;

    private RecruitArmorLook() { }

    public static Look look(LivingEntity entity, ItemStack stack) {
        if (!(stack.getItem() instanceof ArmorItem armor)) return null;
        if (!STANDARD.computeIfAbsent(stack.getItem(), item -> standardModel(entity, stack))) return null;
        String base = defaultTexture(armor, null);
        ResourceLocation texture = new ResourceLocation(
                ForgeHooksClient.getArmorTexture(entity, stack, base, EquipmentSlot.CHEST, null));
        if (stack.getItem() instanceof DyeableLeatherItem dyeable) {
            String overlayBase = defaultTexture(armor, "overlay");
            ResourceLocation overlay = new ResourceLocation(
                    ForgeHooksClient.getArmorTexture(entity, stack, overlayBase, EquipmentSlot.CHEST, "overlay"));
            return new Look(texture, 0xFF000000 | dyeable.getColor(stack), overlay);
        }
        return new Look(texture, 0xFFFFFFFF, null);
    }

    public static void clear() {
        STANDARD.clear();
        fallback = null;
    }

    private static boolean standardModel(LivingEntity entity, ItemStack stack) {
        try {
            if (fallback == null) {
                fallback = new HumanoidModel<>(Minecraft.getInstance().getEntityModels()
                        .bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR));
            }
            Model resolved = ForgeHooksClient.getArmorModel(entity, stack, EquipmentSlot.CHEST, fallback);
            return resolved == fallback;
        } catch (Throwable failure) {
            return false;
        }
    }

    private static String defaultTexture(ArmorItem item, String layer) {
        String material = item.getMaterial().getName();
        String namespace = "minecraft";
        String path = material;
        int separator = material.indexOf(':');
        if (separator >= 0) {
            namespace = material.substring(0, separator);
            path = material.substring(separator + 1);
        }
        return namespace + ":textures/models/armor/" + path + "_layer_1" + (layer == null ? "" : "_" + layer) + ".png";
    }
}
