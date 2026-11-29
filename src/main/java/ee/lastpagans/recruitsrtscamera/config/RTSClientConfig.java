package ee.lastpagans.recruitsrtscamera.config;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/** Client-only visual preferences. These never change server-side Fog of War authority. */
public final class RTSClientConfig {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    public static final ForgeConfigSpec.BooleanValue DEBUG_COMMAND_MENU;
    public static final ForgeConfigSpec.BooleanValue ADVISOR_VOICES_ENABLED;
    public static final ForgeConfigSpec.BooleanValue ADVISOR_SUBTITLES;
    public static final ForgeConfigSpec.BooleanValue ENEMY_BANNERS_DEFAULT;
    public static final ForgeConfigSpec.BooleanValue UNIT_STATISTICS_DEFAULT;
    public static final ForgeConfigSpec.EnumValue<SelectionHighlightMode> SELECTION_HIGHLIGHT_MODE;
    public static final ForgeConfigSpec.EnumValue<GroundMarkerShape> GROUND_MARKER_SHAPE;
    public static final ForgeConfigSpec.BooleanValue CAVALRY_CAMERA_SHAKE;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_CAMERA_SHAKE_INTENSITY;
    public static final ForgeConfigSpec.EnumValue<SmokeResolution> BLACK_POWDER_SMOKE_RESOLUTION;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> UNIT_CARD_ORDER;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_ELEVATION;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_BACK_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_DOWN_ANGLE;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_ASCENT_SECONDS;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_DESCENT_SECONDS;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_PREDICTIVE_LEAD_SECONDS;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_MAX_PREDICTION;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_POSITION_DAMPING;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_ROTATION_DAMPING;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_FOV_ADJUSTMENT;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_COLLISION_SMOOTHING;
    public static final ForgeConfigSpec.BooleanValue FIELD_CAMERA_LIVING_WIND_ENABLED;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_LIVING_WIND_MAX_MULTIPLIER;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_WIND_TRANSITION_SECONDS;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_WIND_SAFETY_LIMIT;
    public static final ForgeConfigSpec CLIENT;

    static {
        BUILDER.push("interface");
        DEBUG_COMMAND_MENU = BUILDER
                .comment(
                        "Show the verbose RTS command/debug panel with the complete control reference and extra diagnostics.",
                        "Default false for normal play. Ask players to enable this when collecting bug reports or troubleshooting controls."
                )
                .define("debugCommandMenu", false);
        ADVISOR_VOICES_ENABLED = BUILDER
                .comment("Play the bundled battle-advisor voice pack for important Commander events.")
                .define("advisorVoices", true);
        ADVISOR_SUBTITLES = BUILDER
                .comment("Show a short text subtitle while a battle-advisor line is playing.")
                .define("advisorSubtitles", true);
        ENEMY_BANNERS_DEFAULT = BUILDER
                .comment("Default visibility of hostile floating unit banners when RTS mode opens. Can be toggled in-game.")
                .define("enemyBanners", true);
        UNIT_STATISTICS_DEFAULT = BUILDER
                .comment("Show the middle-right live Unit Statistics panel. Can be toggled in Commander settings.")
                .define("unitStatistics", true);
        SELECTION_HIGHLIGHT_MODE = BUILDER
                .comment(
                        "How owned RTS selections are shown.",
                        "GROUND_MARKERS is the new Rome-II-style default. ENTITY_GLOW preserves the old full-body yellow glow.",
                        "BOTH draws both systems; OFF disables selection highlighting entirely."
                )
                .defineEnum("selectionHighlightMode", SelectionHighlightMode.GROUND_MARKERS);
        GROUND_MARKER_SHAPE = BUILDER
                .comment("Shape used by the ground marker selection renderer.")
                .defineEnum("groundMarkerShape", GroundMarkerShape.CIRCLE);
        CAVALRY_CAMERA_SHAKE = BUILDER
                .comment("Shake the camera when a moving cavalry formation passes nearby.")
                .define("cavalryCameraShake", true);
        CAVALRY_CAMERA_SHAKE_INTENSITY = BUILDER
                .comment("Strength of cavalry camera shake. 1.0 makes a nearby 17-rider formation clearly visible.")
                .defineInRange("cavalryCameraShakeIntensity", 1.0D, 0.0D, 3.0D);
        BLACK_POWDER_SMOKE_RESOLUTION = BUILDER
                .comment(
                        "Maximum black-powder smoke texture resolution and particle density.",
                        "Distant smoke automatically uses lower LODs. ULTRA retains the original 256px sprite tier."
                )
                .defineEnum("blackPowderSmokeResolution", SmokeResolution.MEDIUM);
        UNIT_CARD_ORDER = BUILDER
                .comment("Persistent Commander unit-card order. Managed by dragging cards in the command bar.")
                .defineList("unitCardOrder", List.of(), value -> value instanceof String);
        BUILDER.pop();

        BUILDER.push("experimentalFieldCamera");
        FIELD_CAMERA_ELEVATION = BUILDER
                .comment("Vertical distance above the live player/mount anchor at full elevation.")
                .defineInRange("elevation", 20.0D, 2.0D, 64.0D);
        FIELD_CAMERA_BACK_DISTANCE = BUILDER
                .comment("Distance behind the live view direction at full elevation.")
                .defineInRange("backDistance", 12.0D, 0.0D, 48.0D);
        FIELD_CAMERA_DOWN_ANGLE = BUILDER
                .comment("Downward camera pitch in degrees at full elevation.")
                .defineInRange("downAngle", 55.0D, 10.0D, 89.0D);
        FIELD_CAMERA_ASCENT_SECONDS = BUILDER
                .comment("Nominal rise time. Reversing the hold transition preserves its current velocity.")
                .defineInRange("ascentSeconds", 0.85D, 0.10D, 5.0D);
        FIELD_CAMERA_DESCENT_SECONDS = BUILDER
                .comment("Nominal live-perspective return time.")
                .defineInRange("descentSeconds", 0.65D, 0.10D, 5.0D);
        FIELD_CAMERA_PREDICTIVE_LEAD_SECONDS = BUILDER
                .comment("How far the elevated camera anticipates horizontal player/mount velocity.")
                .defineInRange("predictiveLeadSeconds", 0.25D, 0.0D, 1.5D);
        FIELD_CAMERA_MAX_PREDICTION = BUILDER
                .comment("Maximum horizontal predictive lead in blocks.")
                .defineInRange("maxPrediction", 3.0D, 0.0D, 12.0D);
        FIELD_CAMERA_POSITION_DAMPING = BUILDER
                .comment("Frame-rate-independent anchor/position damping. Higher values react faster.")
                .defineInRange("positionDamping", 10.0D, 1.0D, 40.0D);
        FIELD_CAMERA_ROTATION_DAMPING = BUILDER
                .comment("Frame-rate-independent yaw damping. Higher values react faster.")
                .defineInRange("rotationDamping", 12.0D, 1.0D, 40.0D);
        FIELD_CAMERA_FOV_ADJUSTMENT = BUILDER
                .comment("FOV degrees added at full elevation. Negative values produce a tighter cinematic view.")
                .defineInRange("fovAdjustment", -4.0D, -30.0D, 30.0D);
        FIELD_CAMERA_COLLISION_SMOOTHING = BUILDER
                .comment("How quickly the camera extends again after nearby terrain stops obstructing it.")
                .defineInRange("collisionSmoothing", 14.0D, 1.0D, 40.0D);
        FIELD_CAMERA_LIVING_WIND_ENABLED = BUILDER
                .comment("Amplify LivingWind's existing live wind mix while the field camera rises. No extra sound is created.")
                .define("livingWindEnabled", true);
        FIELD_CAMERA_LIVING_WIND_MAX_MULTIPLIER = BUILDER
                .comment("Maximum multiplier applied to LivingWind-owned wind beds and accents.")
                .defineInRange("livingWindMaxMultiplier", 1.6D, 1.0D, 3.0D);
        FIELD_CAMERA_WIND_TRANSITION_SECONDS = BUILDER
                .comment("Independent smooth transition time for the LivingWind multiplier.")
                .defineInRange("windTransitionSeconds", 1.1D, 0.10D, 8.0D);
        FIELD_CAMERA_WIND_SAFETY_LIMIT = BUILDER
                .comment("Safety cap for added LivingWind gain before its own mixer cap. It never lowers LivingWind's original mix.")
                .defineInRange("windSafetyLimit", 3.25D, 0.1D, 3.25D);
        BUILDER.pop();

        CLIENT = BUILDER.build();
    }

    public static boolean usesGroundMarkers() {
        SelectionHighlightMode mode = SELECTION_HIGHLIGHT_MODE.get();
        return mode == SelectionHighlightMode.GROUND_MARKERS || mode == SelectionHighlightMode.BOTH;
    }

    public static boolean usesEntityGlow() {
        SelectionHighlightMode mode = SELECTION_HIGHLIGHT_MODE.get();
        return mode == SelectionHighlightMode.ENTITY_GLOW || mode == SelectionHighlightMode.BOTH;
    }

    public enum SelectionHighlightMode {
        GROUND_MARKERS,
        ENTITY_GLOW,
        BOTH,
        OFF
    }

    public enum GroundMarkerShape {
        CIRCLE,
        SQUARE
    }

    public enum SmokeResolution {
        LOW(0, 0.40F),
        MEDIUM(1, 0.62F),
        HIGH(2, 0.82F),
        ULTRA(3, 1.0F);

        private final int spriteTier;
        private final float density;

        SmokeResolution(int spriteTier, float density) {
            this.spriteTier = spriteTier;
            this.density = density;
        }

        public int spriteTier() { return spriteTier; }
        public float density() { return density; }

        public SmokeResolution next() {
            SmokeResolution[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    private RTSClientConfig() {
    }
}
