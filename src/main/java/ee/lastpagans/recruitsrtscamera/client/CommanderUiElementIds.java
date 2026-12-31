package ee.lastpagans.recruitsrtscamera.client;

/** Stable semantic handles for Commander UI layout, styling and future editor bindings. */
public final class CommanderUiElementIds {
    public static final String MAIN_PANEL = "main.panel";
    public static final String MAIN_COMMAND_BAR = "main.command_bar";
    public static final String MAIN_UNIT_CARDS = "main.unit_cards";
    public static final String UNIT_CARD = "unit.card";
    public static final String HOVER_STATS_PANEL = "hover.stats_panel";
    /** Prefix of one icon in the modifier row; the modifier id follows. */
    public static final String HOVER_MODIFIER_PREFIX = "hover.modifier.";
    public static final String HOVER_GROUP_TITLE = "hover.group_title";
    public static final String STAT_ENCUMBRANCE = "stat.encumbrance";
    public static final String STAT_FOOD_SUPPLY = "stat.food_supply";
    public static final String STAT_EXPERIENCE = "stat.experience";
    // Conditions (battlefield state, not ratings).
    public static final String COND_MORALE = "cond.morale";
    public static final String COND_COHESION = "cond.cohesion";
    public static final String COND_EXHAUSTION = "cond.exhaustion";
    public static final String COND_AMMUNITION = "cond.ammunition";
    // The nine capabilities ("stat." + Capability.id()).
    public static final String STAT_MELEE_SKILL = "stat.melee_skill";
    public static final String STAT_MELEE_DEFENCE = "stat.melee_defence";
    public static final String STAT_PROTECTION = "stat.protection";
    public static final String STAT_CHARGE_BONUS = "stat.charge_bonus";
    public static final String STAT_MISSILE_SKILL = "stat.missile_skill";
    public static final String STAT_DISCIPLINE = "stat.discipline";
    public static final String STAT_RESOLVE = "stat.resolve";
    public static final String STAT_ENDURANCE = "stat.endurance";
    public static final String STAT_MOBILITY = "stat.mobility";
    public static final String HOVER_OFFICER = "hover.officer";
    public static final String HOVER_REASONS = "hover.reasons";
    public static final String COMMAND_PACE = "command.pace";
    public static final String COMMAND_FORMATION = "command.formation";
    public static final String COMMAND_SELECTION_GROUP = "command.selection_group";
    public static final String COMMAND_HALT = "command.halt";
    public static final String COMMAND_MOUNT = "command.mount";
    public static final String COMMAND_SPACING = "command.spacing";
    public static final String COMMAND_FIRE_CONTROL = "command.fire_control";
    public static final String COMMAND_SKIRMISH = "command.skirmish";
    public static final String COMMAND_BODYGUARD = "command.bodyguard";
    public static final String COMMAND_BODYGUARD_FOLLOW = "command.bodyguard_follow";
    public static final String COMMAND_CAVALRY_WEDGE = "command.cavalry_wedge";
    public static final String COMMAND_SPEAR_HEDGE = "command.spear_hedge";
    public static final String COMMAND_PIKE_BLOCK = "command.pike_block";
    public static final String SETTINGS_BUTTON = "settings.button";
    public static final String SETTINGS_PANEL = "settings.panel";
    public static final String SETTINGS_UNIT_STATISTICS = "settings.unit_statistics";
    public static final String SETTINGS_SMOKE_RESOLUTION = "settings.smoke_resolution";

    private CommanderUiElementIds() {
    }
}
