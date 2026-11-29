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
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_CURVE_LIFT;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_CURVE_BACK;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_DISPLACEMENT_SCALE;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_PREDICTION_BOOST;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_ELEVATION_TIMING;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_HORIZONTAL_TIMING;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_ROTATION_TIMING;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_FOV_TIMING;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_PREDICTION_SETTLE;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_FOLIAGE_CLEAR_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue FIELD_CAMERA_FOLIAGE_FADE_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue BATTLEFIELD_SMOKE_LIFETIME_SECONDS;
    public static final ForgeConfigSpec.DoubleValue BATTLEFIELD_SMOKE_DENSITY;
    public static final ForgeConfigSpec.DoubleValue BATTLEFIELD_SMOKE_OPACITY;
    public static final ForgeConfigSpec.DoubleValue BATTLEFIELD_SMOKE_DRIFT_SPEED;
    public static final ForgeConfigSpec.DoubleValue BATTLEFIELD_SMOKE_ACCUMULATION;
    public static final ForgeConfigSpec.IntValue BATTLEFIELD_SMOKE_PARTICLE_LIMIT;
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
                .defineInRange("elevation", 26.0D, 2.0D, 64.0D);
        FIELD_CAMERA_BACK_DISTANCE = BUILDER
                .comment("Distance behind the live view direction at full elevation.")
                .defineInRange("backDistance", 18.0D, 0.0D, 48.0D);
        FIELD_CAMERA_DOWN_ANGLE = BUILDER
                .comment("Downward camera pitch in degrees at full elevation.")
                .defineInRange("downAngle", 55.0D, 10.0D, 89.0D);
        FIELD_CAMERA_ASCENT_SECONDS = BUILDER
                .comment("Nominal rise time. Reversing the toggle transition preserves its current velocity.")
                .defineInRange("ascentSeconds", 0.85D, 0.10D, 5.0D);
        FIELD_CAMERA_DESCENT_SECONDS = BUILDER
                .comment("Nominal live-perspective return time.")
                .defineInRange("descentSeconds", 0.65D, 0.10D, 5.0D);
        FIELD_CAMERA_PREDICTIVE_LEAD_SECONDS = BUILDER
                .comment("How far the elevated camera anticipates horizontal player/mount velocity.")
                .defineInRange("predictiveLeadSeconds", 0.32D, 0.0D, 1.5D);
        FIELD_CAMERA_MAX_PREDICTION = BUILDER
                .comment("Maximum horizontal predictive lead in blocks.")
                .defineInRange("maxPrediction", 4.5D, 0.0D, 12.0D);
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
                .defineInRange("livingWindMaxMultiplier", 2.0D, 1.0D, 3.0D);
        FIELD_CAMERA_WIND_TRANSITION_SECONDS = BUILDER
                .comment("Independent smooth transition time for the LivingWind multiplier.")
                .defineInRange("windTransitionSeconds", 1.1D, 0.10D, 8.0D);
        FIELD_CAMERA_WIND_SAFETY_LIMIT = BUILDER
                .comment("Safety cap for added LivingWind gain before its own mixer cap. It never lowers LivingWind's original mix.")
                .defineInRange("windSafetyLimit", 3.25D, 0.1D, 3.25D);
        FIELD_CAMERA_CURVE_LIFT = BUILDER
                .comment("Extra vertical arc, in blocks, at the middle of the cinematic trajectory.")
                .defineInRange("curveLift", 6.0D, 0.0D, 20.0D);
        FIELD_CAMERA_CURVE_BACK = BUILDER
                .comment("Extra backward sweep, in blocks, at the middle of the cinematic trajectory.")
                .defineInRange("curveBack", 3.0D, 0.0D, 16.0D);
        FIELD_CAMERA_DISPLACEMENT_SCALE = BUILDER
                .comment("Global physical elevation/back displacement intensity, including existing config files.")
                .defineInRange("displacementScale", 1.20D, 0.50D, 2.0D);
        FIELD_CAMERA_PREDICTION_BOOST = BUILDER
                .comment("Multiplier for the velocity-derived glide lead before its configured hard limit.")
                .defineInRange("predictionBoost", 1.25D, 0.50D, 2.0D);
        FIELD_CAMERA_ELEVATION_TIMING = BUILDER
                .comment("Relative timing for the vertical transition channel.")
                .defineInRange("elevationTiming", 0.82D, 0.35D, 2.0D);
        FIELD_CAMERA_HORIZONTAL_TIMING = BUILDER
                .comment("Relative timing for backward horizontal displacement.")
                .defineInRange("horizontalTiming", 1.05D, 0.35D, 2.0D);
        FIELD_CAMERA_ROTATION_TIMING = BUILDER
                .comment("Relative timing for downward rotation.")
                .defineInRange("rotationTiming", 1.14D, 0.35D, 2.0D);
        FIELD_CAMERA_FOV_TIMING = BUILDER
                .comment("Relative timing for the cinematic FOV adjustment.")
                .defineInRange("fovTiming", 0.92D, 0.35D, 2.0D);
        FIELD_CAMERA_PREDICTION_SETTLE = BUILDER
                .comment("Fraction of predictive lead retained after the transition settles.")
                .defineInRange("predictionSettle", 0.28D, 0.0D, 1.0D);
        FIELD_CAMERA_FOLIAGE_CLEAR_DISTANCE = BUILDER
                .comment("Porous cutout foliage nearer than this camera distance is fully hidden.")
                .defineInRange("foliageClearDistance", 2.0D, 0.0D, 16.0D);
        FIELD_CAMERA_FOLIAGE_FADE_DISTANCE = BUILDER
                .comment("Foliage reaches normal opacity at this camera distance.")
                .defineInRange("foliageFadeDistance", 10.0D, 1.0D, 32.0D);
        BUILDER.pop();

        BUILDER.push("battlefieldSmoke");
        BATTLEFIELD_SMOKE_LIFETIME_SECONDS = BUILDER
                .comment("Lifetime of subtle accumulated battlefield haze after black-powder fire.")
                .defineInRange("lifetimeSeconds", 45.0D, 5.0D, 180.0D);
        BATTLEFIELD_SMOKE_DENSITY = BUILDER
                .comment("Emission density of shared battlefield-smoke regions.")
                .defineInRange("density", 1.0D, 0.0D, 3.0D);
        BATTLEFIELD_SMOKE_OPACITY = BUILDER
                .comment("Peak opacity of individual long-lived haze particles.")
                .defineInRange("opacity", 0.11D, 0.01D, 0.40D);
        BATTLEFIELD_SMOKE_DRIFT_SPEED = BUILDER
                .comment("LivingWind drift multiplier for persistent battlefield haze.")
                .defineInRange("driftSpeed", 0.35D, 0.0D, 2.0D);
        BATTLEFIELD_SMOKE_ACCUMULATION = BUILDER
                .comment("How strongly successive volleys add to a shared smoke region.")
                .defineInRange("accumulation", 1.0D, 0.0D, 4.0D);
        BATTLEFIELD_SMOKE_PARTICLE_LIMIT = BUILDER
                .comment("Hard client-side cap for active persistent battlefield haze particles.")
                .defineInRange("particleLimit", 512, 32, 2048);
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
