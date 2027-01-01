package ee.lastpagans.recruitsrtscamera.female.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.DyeableLeatherItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.ForgeHooksClient;

import java.util.concurrent.ConcurrentHashMap;

/**
 * What to draw the chest shape with over a chestplate: the armor's own texture (as Forge resolves it,
 * so modded textures apply) and the chest face of the model the armor actually renders with. Custom
 * models (Epic Knights, uniform packs) are read from their real geometry, so the shape takes the
 * plate's own look instead of being skipped.
 */
public final class RecruitArmorLook {
    public record Look(ResourceLocation texture, int tint, ResourceLocation overlay, ChestFace face) { }

    private static final ConcurrentHashMap<String, ChestFace> FACES = new ConcurrentHashMap<>();
    private static HumanoidModel<LivingEntity> fallback;
    private static ChestFace fallbackFace;

    private RecruitArmorLook() { }

    public static Look look(LivingEntity entity, ItemStack stack) {
        if (!(stack.getItem() instanceof ArmorItem armor)) return null;
        ChestFace face = face(entity, stack);
        if (face == null) return null;
        String base = defaultTexture(armor, null);
        ResourceLocation texture = new ResourceLocation(
                ForgeHooksClient.getArmorTexture(entity, stack, base, EquipmentSlot.CHEST, null));
        if (stack.getItem() instanceof DyeableLeatherItem dyeable) {
            String overlayBase = defaultTexture(armor, "overlay");
            ResourceLocation overlay = new ResourceLocation(
                    ForgeHooksClient.getArmorTexture(entity, stack, overlayBase, EquipmentSlot.CHEST, "overlay"));
            return new Look(texture, 0xFF000000 | dyeable.getColor(stack), overlay, face);
        }
        return new Look(texture, 0xFFFFFFFF, null, face);
    }

    public static void clear() {
        FACES.clear();
        fallback = null;
        fallbackFace = null;
    }

    private static ChestFace face(LivingEntity entity, ItemStack stack) {
        // Keyed like the crowd armor cache: generated armor hooks may bake a new model on every query.
        String key = BuiltInRegistries.ITEM.getKey(stack.getItem()) + ":" + entity.getType() + ":"
                + (stack.hasTag() ? stack.getTag().hashCode() : 0);
        ChestFace cached = FACES.get(key);
        if (cached != null) return cached;
        ChestFace face = null;
        try {
            HumanoidModel<LivingEntity> standard = fallback();
            Model resolved = ForgeHooksClient.getArmorModel(entity, stack, EquipmentSlot.CHEST, standard);
            if (resolved instanceof HumanoidModel<?> humanoid) face = ChestFace.extract(humanoid);
        } catch (Throwable ignored) {
            // fall through to the standard plate layout below
        }
        if (face == null) face = fallbackFace();
        if (face != null) FACES.put(key, face);
        return face;
    }

    private static HumanoidModel<LivingEntity> fallback() {
        if (fallback == null) {
            fallback = new HumanoidModel<>(Minecraft.getInstance().getEntityModels()
                    .bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR));
        }
        return fallback;
    }

    private static ChestFace fallbackFace() {
        if (fallbackFace == null) fallbackFace = ChestFace.extract(fallback());
        return fallbackFace;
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
