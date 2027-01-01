package ee.lastpagans.recruitsrtscamera.crowd.client.mesh;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the single texture a render type binds, from its description string.
 *
 * <p>Item capture used to draw everything a held item rendered with one guessed texture (the
 * shield sheet for shields, the block atlas otherwise). Any item whose renderer also drew from
 * another texture, such as a modded shield's pattern layer or a dynamic painting, then sampled the
 * wrong sheet and showed the whole atlas smeared across it. Capture now groups geometry by the
 * texture each draw call really binds. A render type that binds no single resolvable texture makes
 * the caller keep vanilla rendering for that recruit rather than guess.
 *
 * <p>Vanilla's {@code TextureStateShard.toString()} is {@code texture[Optional[ns:path](blur=..,
 * mipmap=..)]}; render types without a texture print {@code no_texture[]}, and multi-texture
 * shards print several entries, which this rejects as ambiguous.
 */
public final class RenderTypeTextures {
    private static final Pattern TEXTURE = Pattern.compile(
            "texture\\[Optional\\[([a-z0-9_.\\-]+:[a-z0-9_./\\-]+)\\]");

    private RenderTypeTextures() {}

    /** The one texture named in {@code description}, or {@code null} when there is none or more than one. */
    public static String texture(String description) {
        if (description == null) return null;
        Matcher matcher = TEXTURE.matcher(description);
        if (!matcher.find()) return null;
        String found = matcher.group(1);
        while (matcher.find()) {
            if (!matcher.group(1).equals(found)) return null;
        }
        return found;
    }
}
