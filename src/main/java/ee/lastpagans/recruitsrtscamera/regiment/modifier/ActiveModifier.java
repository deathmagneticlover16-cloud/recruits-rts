package ee.lastpagans.recruitsrtscamera.regiment.modifier;

import java.util.ArrayList;
import java.util.List;

/**
 * One active modifier source on a regiment, as calculated by the server for this snapshot.
 *
 * @param covered  men the source currently reaches, or 0 when it applies to the whole regiment
 * @param strength present strength the coverage is measured against (0 when not applicable)
 */
public record ActiveModifier(String id, List<ModifierEffect> effects, int covered, int strength) {
    public static final int MAX_EFFECTS = 12;

    public ActiveModifier {
        List<ModifierEffect> shown = new ArrayList<>();
        if (effects != null) {
            for (ModifierEffect effect : effects) {
                if (effect != null && effect.visible() && shown.size() < MAX_EFFECTS) shown.add(effect);
            }
        }
        effects = List.copyOf(shown);
        covered = Math.max(0, covered);
        strength = Math.max(0, strength);
    }

    public static ActiveModifier whole(String id, List<ModifierEffect> effects) {
        return new ActiveModifier(id, effects, 0, 0);
    }

    /** A source with nothing visible to show is not active: it must not occupy an icon. */
    public boolean active() { return !effects.isEmpty(); }

    public Polarity polarity() {
        boolean good = false, bad = false;
        for (ModifierEffect effect : effects) {
            if (effect.beneficial()) good = true; else bad = true;
        }
        return good && bad ? Polarity.MIXED : bad ? Polarity.NEGATIVE : Polarity.POSITIVE;
    }

    public boolean partial() { return covered > 0 && strength > 0 && covered < strength; }

    public enum Polarity { POSITIVE, NEGATIVE, MIXED }
}
