package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;

import java.util.Locale;

/** Short overhead label text per inspection field. Pure, so it is unit tested. */
public final class InspectionLabels {
    private InspectionLabels() { }

    public static String text(InspectionPolicy.Field field, InspectionPolicy.Status status, float value, int flags) {
        if (status == InspectionPolicy.Status.UNAVAILABLE || field == null) return "n/a";
        return switch (field) {
            case FOOD, PROTECTION, EXPERIENCE -> whole(value);
            case ENCUMBRANCE, EXHAUSTION -> Float.isFinite(value) ? Math.round(value) + "%" : "n/a";
            case AMMUNITION -> whole(value) + ((flags & InspectionPolicy.FLAG_LOADED) != 0 ? " +1 loaded" : "");
            case MORALE -> (flags & InspectionPolicy.FLAG_ROUTING) != 0 ? "Routing" : whole(value);
            case COHESION -> {
                if ((flags & InspectionPolicy.FLAG_ISOLATED) != 0) yield "Isolated";
                if (!Float.isFinite(value)) yield "In body";
                yield String.format(Locale.ROOT, "%.1f bl", value);
            }
            case OFFICER -> "";
        };
    }

    private static String whole(float value) {
        return Float.isFinite(value) ? Integer.toString(Math.round(value)) : "n/a";
    }
}
