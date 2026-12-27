package ee.lastpagans.recruitsrtscamera.regiment.modifier;

import java.util.Locale;

/**
 * One server-calculated effect of an active modifier source.
 *
 * @param value      signed amount: percentage points for {@link ModifierKind#PERCENT}, rating
 *                   points for {@link ModifierKind#FLAT}
 * @param beneficial whether the effect helps the regiment. Explicit, because the sign alone does
 *                   not say it: -15% incoming morale shock is a benefit.
 */
public record ModifierEffect(ModifierStat stat, ModifierKind kind, double value, boolean beneficial) {
    /** Effects smaller than this are not shown (and do not keep a source active). */
    public static final double DISPLAY_EPSILON = 0.05D;

    public ModifierEffect {
        if (stat == null) throw new IllegalArgumentException("stat");
        kind = kind == null ? ModifierKind.FLAT : kind;
        value = Double.isFinite(value) ? value : 0.0D;
    }

    public static ModifierEffect flat(ModifierStat stat, double points) {
        return new ModifierEffect(stat, ModifierKind.FLAT, points, points >= 0.0D);
    }

    public static ModifierEffect percent(ModifierStat stat, double percent, boolean beneficial) {
        return new ModifierEffect(stat, ModifierKind.PERCENT, percent, beneficial);
    }

    public boolean visible() { return Math.abs(value) >= DISPLAY_EPSILON; }

    /** "+12 Melee Skill", "+7.5 Resolve", "-15% Incoming Morale Shock". */
    public String describe() {
        double rounded = Math.round(value * 10.0D) / 10.0D;
        String number = rounded == Math.rint(rounded)
                ? String.format(Locale.ROOT, "%+.0f", rounded)
                : String.format(Locale.ROOT, "%+.1f", rounded);
        return number + (kind == ModifierKind.PERCENT ? "% " : " ") + stat.displayName();
    }
}
