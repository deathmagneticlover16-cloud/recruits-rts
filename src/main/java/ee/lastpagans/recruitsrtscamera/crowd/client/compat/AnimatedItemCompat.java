package ee.lastpagans.recruitsrtscamera.crowd.client.compat;

import ee.lastpagans.recruitsrtscamera.crowd.config.CrowdRendererConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Hands recruits back to the normal renderer while they hold items the crowd path cannot animate.
 *
 * <p>The crowd renderer bakes a held item once, fixed to the arm bone. Mods such as Immersive Melodies
 * animate the arms and reposition the instrument from their own renderer hooks while it is played, which
 * the baked copy ignored ("playing animations overridden, item positions moved"). Recruits holding an
 * item from a configured mod, or using an item with Forge's custom use animation, keep vanilla rendering
 * for as long as that lasts. The decision is made every frame and is not cached.
 */
public final class AnimatedItemCompat {
    private static List<? extends String> cachedSource;
    private static Set<String> cachedNamespaces = Set.of();

    private AnimatedItemCompat() {}

    public static boolean requiresVanilla(LivingEntity entity) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = entity.getItemInHand(hand);
            if (stack.isEmpty()) continue;
            if (namespaces().contains(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace())) return true;
            if (entity.isUsingItem() && entity.getUsedItemHand() == hand
                    && stack.getUseAnimation() == UseAnim.CUSTOM) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> namespaces() {
        List<? extends String> source = CrowdRendererConfig.vanillaItemNamespaces.get();
        if (source != cachedSource) {
            cachedNamespaces = source.stream()
                    .map(value -> value.trim().toLowerCase(Locale.ROOT))
                    .filter(value -> !value.isEmpty())
                    .collect(Collectors.toUnmodifiableSet());
            cachedSource = source;
        }
        return cachedNamespaces;
    }
}
