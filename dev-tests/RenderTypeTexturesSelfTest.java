import ee.lastpagans.recruitsrtscamera.crowd.client.mesh.RenderTypeTextures;

/**
 * Held-item capture groups geometry by the texture each render type binds. The strings below follow
 * vanilla 1.20.1's RenderType / CompositeState / TextureStateShard toString() exactly.
 */
public final class RenderTypeTexturesSelfTest {
    private static int checks;

    public static void main(String[] args) {
        String shield = composite("entity_solid", "minecraft:textures/atlas/shield_patterns.png");
        same("minecraft:textures/atlas/shield_patterns.png", RenderTypeTextures.texture(shield));
        String pattern = composite("entity_no_outline", "minecraft:textures/atlas/shield_patterns.png");
        same("minecraft:textures/atlas/shield_patterns.png", RenderTypeTextures.texture(pattern));
        String blocks = composite("item_entity_translucent_cull", "minecraft:textures/atlas/blocks.png");
        same("minecraft:textures/atlas/blocks.png", RenderTypeTextures.texture(blocks));
        String banner = composite("entity_no_outline", "minecraft:textures/atlas/banner_patterns.png");
        same("minecraft:textures/atlas/banner_patterns.png", RenderTypeTextures.texture(banner));
        String dynamic = composite("entity_cutout", "minecraft:dynamic/immersive_painting/abc_1");
        same("minecraft:dynamic/immersive_painting/abc_1", RenderTypeTextures.texture(dynamic));
        String modded = composite("entity_cutout_no_cull", "magistuarmory:textures/entity/heatershield/cross.png");
        same("magistuarmory:textures/entity/heatershield/cross.png", RenderTypeTextures.texture(modded));

        // No texture, a multi-texture shard (prints no Optional) and a custom render type all resolve
        // to nothing, so the caller keeps the vanilla renderer instead of guessing a sheet.
        same(null, RenderTypeTextures.texture("RenderType[lines:CompositeState[[texture, transparency[translucent_transparency], shader[...]], outlineProperty=NONE]]"));
        same(null, RenderTypeTextures.texture("RenderType[custom:CompositeState[[no_texture], outlineProperty=NONE]]"));
        same(null, RenderTypeTextures.texture("SomeModRenderType@1a2b3c"));
        same(null, RenderTypeTextures.texture(null));
        same(null, RenderTypeTextures.texture("texture[Optional[a:one.png](blur=false, mipmap=false)] texture[Optional[b:two.png](blur=false, mipmap=false)]"));
        same("a:one.png", RenderTypeTextures.texture("texture[Optional[a:one.png](blur=false, mipmap=false)] texture[Optional[a:one.png](blur=true, mipmap=false)]"));
        System.out.println("RenderTypeTexturesSelfTest passed (" + checks + " checks)");
    }

    private static String composite(String name, String texture) {
        return "RenderType[" + name + ":CompositeState[[texture[Optional[" + texture
                + "](blur=false, mipmap=false)], transparency[no_transparency], shader[...], lightmap[lightmap],"
                + " overlay[overlay]], outlineProperty=AFFECTS_OUTLINE]]";
    }

    private static void same(String expected, String actual) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but was " + actual);
        }
    }
}
