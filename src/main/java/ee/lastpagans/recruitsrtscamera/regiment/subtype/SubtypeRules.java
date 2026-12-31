package ee.lastpagans.recruitsrtscamera.regiment.subtype;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Dependency-free rules for regiment subtypes: role classification from a verified archetype
 * and weapon class, the single-subtype admission policy, subtype changes, merge, split and
 * legacy migration. Server code calls these from the authoritative mutation boundaries; the
 * self-test exercises them directly. No Minecraft types.
 */
public final class SubtypeRules {
    private SubtypeRules() { }

    /** Native Recruits archetype of a recruit, as verified by its entity class on the server. */
    public enum Archetype {
        /** Generic Recruit (the native "recruit" type): role follows his primary weapon. */
        FOOT,
        SHIELDMAN,
        BOWMAN,
        CROSSBOWMAN,
        HORSEMAN,
        NOMAD,
        SIEGE_ENGINEER,
        /** Native leaders (Commander, Captain) and companions: officers. */
        LEADER,
        MESSENGER,
        /** Any other entity class (assassins, nobles, unknown addons). */
        OTHER
    }

    /** A recruit's assigned role: one fighting subtype, or one support role, or unresolved. */
    public record Role(RegimentSubtype subtype, SupportRole support, String reason) {
        public Role {
            if (support == null) support = SupportRole.NONE;
            if (reason == null) reason = "";
        }

        public static Role fighting(RegimentSubtype subtype) { return new Role(subtype, SupportRole.NONE, ""); }

        public static Role support(SupportRole role) { return new Role(null, role, ""); }

        public static Role unresolved(String reason) { return new Role(null, SupportRole.NONE, reason); }

        public boolean isSupport() { return support != SupportRole.NONE; }

        public boolean isFighting() { return subtype != null; }

        public boolean unresolved() { return subtype == null && support == SupportRole.NONE; }

        /** Stable persisted token: subtype id, "support:<role>", or "unresolved". */
        public String token() {
            if (subtype != null) return subtype.id();
            if (support != SupportRole.NONE) return "support:" + support.id();
            return "unresolved";
        }

        public static Role fromToken(String token) {
            if (token == null) return null;
            RegimentSubtype subtype = RegimentSubtype.byId(token);
            if (subtype != null) return fighting(subtype);
            if (token.startsWith("support:")) {
                SupportRole role = SupportRole.byId(token.substring(8));
                if (role != null && role != SupportRole.NONE) return support(role);
            }
            if (token.equals("unresolved")) return unresolved("Not classified");
            return null;
        }

        public String label() {
            if (subtype != null) return subtype.label();
            return switch (support) {
                case OFFICER -> "Officer";
                case SIGNALER -> "Signaler";
                case STANDARD_BEARER -> "Standard Bearer";
                case NONE -> "Unclassified soldier";
            };
        }
    }

    /**
     * Classify one recruit.
     *
     * @param authorized a subtype an authorized provider (Settlements, an admin, the server's
     *                   entity-type mapping) assigned explicitly; it wins over inference
     * @param weapon     the recruit's role weapon (for missile archetypes, his missile weapon)
     * @param mounted    whether he is mounted at the moment of assignment
     */
    public static Role classify(Archetype archetype, WeaponClass weapon, boolean mounted, RegimentSubtype authorized) {
        if (authorized != null) return Role.fighting(authorized);
        if (archetype == null) archetype = Archetype.OTHER;
        if (weapon == null) weapon = WeaponClass.NONE;
        switch (archetype) {
            case LEADER: return Role.support(SupportRole.OFFICER);
            case MESSENGER: return Role.support(SupportRole.SIGNALER);
            case SIEGE_ENGINEER: return Role.fighting(RegimentSubtype.ARTILLERY);
            case NOMAD: return mountedMissile(weapon, RegimentSubtype.HORSE_ARCHERS);
            case HORSEMAN: return mountedRole(weapon, true);
            case SHIELDMAN: return Role.fighting(RegimentSubtype.SHIELDMEN);
            case BOWMAN: return missileArchetype(weapon, RegimentSubtype.ARCHERS);
            case CROSSBOWMAN: return missileArchetype(weapon, RegimentSubtype.CROSSBOWMEN);
            case FOOT: return mounted ? mountedRole(weapon, false) : footRole(weapon);
            default: return Role.unresolved("Not a recognized Recruit type");
        }
    }

    private static Role footRole(WeaponClass weapon) {
        return switch (weapon) {
            case SWORD -> Role.fighting(RegimentSubtype.SWORDSMEN);
            case AXE -> Role.fighting(RegimentSubtype.AXEMEN);
            case SPEAR -> Role.fighting(RegimentSubtype.SPEARMEN);
            case PIKE -> Role.fighting(RegimentSubtype.PIKEMEN);
            case HALBERD -> Role.fighting(RegimentSubtype.HALBERDIERS);
            case BOW -> Role.fighting(RegimentSubtype.ARCHERS);
            case CROSSBOW -> Role.fighting(RegimentSubtype.CROSSBOWMEN);
            case SLING -> Role.fighting(RegimentSubtype.SLINGERS);
            case JAVELIN -> Role.fighting(RegimentSubtype.JAVELINMEN);
            case HANDGONNE, ARQUEBUS, MUSKET, RIFLE -> Role.fighting(gun(weapon));
            case LANCE -> Role.unresolved("A lance needs a mounted soldier");
            case FIREARM_UNMAPPED -> Role.unresolved("Firearm type is not mapped (handgonne, arquebus, musket or rifle)");
            case NONE -> Role.unresolved("No primary weapon");
            default -> Role.unresolved("Primary weapon is not classified");
        };
    }

    private static Role missileArchetype(WeaponClass weapon, RegimentSubtype fallback) {
        return switch (weapon) {
            case BOW -> Role.fighting(RegimentSubtype.ARCHERS);
            case CROSSBOW -> Role.fighting(RegimentSubtype.CROSSBOWMEN);
            case SLING -> Role.fighting(RegimentSubtype.SLINGERS);
            case JAVELIN -> Role.fighting(RegimentSubtype.JAVELINMEN);
            case HANDGONNE, ARQUEBUS, MUSKET, RIFLE -> Role.fighting(gun(weapon));
            case FIREARM_UNMAPPED -> Role.unresolved("Firearm type is not mapped (handgonne, arquebus, musket or rifle)");
            // The archetype is the assigned role: a bowman holding his backup sword is an archer.
            default -> Role.fighting(fallback);
        };
    }

    private static Role mountedMissile(WeaponClass weapon, RegimentSubtype fallback) {
        if (weapon.firearm()) return Role.fighting(RegimentSubtype.MOUNTED_FIREARM_TROOPS);
        if (weapon == WeaponClass.JAVELIN) return Role.fighting(RegimentSubtype.MOUNTED_JAVELINEERS);
        return Role.fighting(fallback);
    }

    private static Role mountedRole(WeaponClass weapon, boolean nativeCavalry) {
        return switch (weapon) {
            case LANCE -> Role.fighting(RegimentSubtype.LANCERS);
            case BOW, CROSSBOW, SLING -> Role.fighting(RegimentSubtype.HORSE_ARCHERS);
            case JAVELIN -> Role.fighting(RegimentSubtype.MOUNTED_JAVELINEERS);
            case HANDGONNE, ARQUEBUS, MUSKET, RIFLE, FIREARM_UNMAPPED -> Role.fighting(RegimentSubtype.MOUNTED_FIREARM_TROOPS);
            case SWORD, AXE, SPEAR, PIKE, HALBERD -> Role.fighting(RegimentSubtype.OTHER_MELEE_CAVALRY);
            // Knights and Melee Dragoons need an authorized assignment: heavy armour alone,
            // or a horse with any spear, does not establish them.
            case NONE -> nativeCavalry ? Role.fighting(RegimentSubtype.OTHER_MELEE_CAVALRY)
                    : Role.unresolved("No primary weapon");
            default -> Role.unresolved("Mounted weapon is not classified");
        };
    }

    public static RegimentSubtype gun(WeaponClass weapon) {
        return switch (weapon) {
            case HANDGONNE -> RegimentSubtype.HANDGONNERS;
            case ARQUEBUS -> RegimentSubtype.ARQUEBUSIERS;
            case MUSKET -> RegimentSubtype.MUSKETEERS;
            case RIFLE -> RegimentSubtype.RIFLEMEN;
            default -> null;
        };
    }

    // ---------------------------------------------------------------------------------------
    // Group type state
    // ---------------------------------------------------------------------------------------

    public enum State {
        /** Empty group whose type is set by its first valid fighting recruit. */
        AUTO("auto"),
        /** Explicitly selected or automatically resolved concrete subtype. */
        TYPED("typed"),
        /** Migration only: some members cannot be verified yet. */
        LEGACY_UNRESOLVED("legacy_unresolved"),
        /** Migration only: members of several concrete subtypes. */
        LEGACY_CONFLICT("legacy_conflict");

        private final String id;

        State(String id) { this.id = id; }

        public String id() { return id; }

        public boolean legacy() { return this == LEGACY_UNRESOLVED || this == LEGACY_CONFLICT; }

        public static State byId(String id) {
            for (State state : values()) if (state.id.equals(id)) return state;
            return null;
        }
    }

    /** A group's type. {@code subtype} is set exactly when {@code state == TYPED}. */
    public record GroupType(State state, RegimentSubtype subtype, String detail) {
        public static final GroupType AUTO = new GroupType(State.AUTO, null, "");

        public GroupType {
            if (state == null) state = State.AUTO;
            if (state == State.TYPED && subtype == null) state = State.AUTO;
            if (state != State.TYPED) subtype = null;
            if (detail == null) detail = "";
        }

        public static GroupType typed(RegimentSubtype subtype) { return new GroupType(State.TYPED, subtype, ""); }

        public String label() {
            return switch (state) {
                case AUTO -> "Auto";
                case TYPED -> subtype.label();
                case LEGACY_UNRESOLVED -> "Unverified";
                case LEGACY_CONFLICT -> "Mixed";
            };
        }
    }

    /** Result of an admission, change, merge or split check. */
    public record Verdict(boolean accepted, GroupType after, String reason) {
        static Verdict accept(GroupType after) { return new Verdict(true, after, ""); }

        static Verdict reject(GroupType unchanged, String reason) { return new Verdict(false, unchanged, reason); }
    }

    /** The single admission policy, used by every native membership path. */
    public static Verdict admit(GroupType group, Role role) {
        if (group == null) group = GroupType.AUTO;
        if (role == null) return Verdict.reject(group, "Soldier cannot be classified");
        if (role.isSupport()) return Verdict.accept(group);
        if (role.unresolved()) return Verdict.reject(group, "Unclassified soldier: " + role.reason());
        switch (group.state()) {
            case AUTO:
                return Verdict.accept(GroupType.typed(role.subtype()));
            case TYPED:
                if (group.subtype() == role.subtype()) return Verdict.accept(group);
                return Verdict.reject(group, role.subtype().label() + " cannot join a " + group.subtype().label() + " regiment.");
            default:
                return Verdict.reject(group, "Mixed regiment: split it into single-type regiments first");
        }
    }

    /** Roster facts: counts by assigned role. Unknown = member whose role is not verified yet. */
    public record Roster(int members, int support, int unknown, Set<RegimentSubtype> fighting, int unresolved) {
        public int fightingOrUnknown() { return members - support; }

        /** Roster from every member's assigned role; {@code null} = not verified yet. */
        public static Roster of(Collection<Role> roles) {
            Set<RegimentSubtype> set = EnumSet.noneOf(RegimentSubtype.class);
            int support = 0;
            int unknown = 0;
            int unresolved = 0;
            for (Role role : roles) {
                if (role == null) unknown++;
                else if (role.isSupport()) support++;
                else if (role.isFighting()) set.add(role.subtype());
                else unresolved++;
            }
            return new Roster(roles.size(), support, unknown, set, unresolved);
        }
    }

    /**
     * May the owner change this group's subtype? Only when no fighting (or unverified) member
     * remains in the authoritative roster. Unloaded members still count.
     *
     * @param target the requested subtype, or null for Auto
     */
    public static Verdict change(GroupType group, Roster roster, RegimentSubtype target) {
        if (group == null) group = GroupType.AUTO;
        if (roster == null) return Verdict.reject(group, "Roster not available");
        if (roster.fightingOrUnknown() > 0) {
            return Verdict.reject(group, "The regiment must be empty to change its subtype");
        }
        return Verdict.accept(target == null ? GroupType.AUTO : GroupType.typed(target));
    }

    /** Legacy migration of a pre-existing group from its verified roster. Idempotent. */
    public static GroupType migrate(Roster roster) {
        if (roster == null || roster.members() == 0) return GroupType.AUTO;
        if (roster.fighting().size() > 1) {
            return new GroupType(State.LEGACY_CONFLICT, null, describe(roster.fighting()));
        }
        if (roster.unknown() > 0 || roster.unresolved() > 0) {
            String detail = roster.unknown() > 0 ? roster.unknown() + " soldier(s) not verified yet"
                    : roster.unresolved() + " unclassified soldier(s)";
            return new GroupType(State.LEGACY_UNRESOLVED, null, detail);
        }
        if (roster.fighting().isEmpty()) return GroupType.AUTO;
        return GroupType.typed(roster.fighting().iterator().next());
    }

    /**
     * Re-evaluate a group after a roster change. A concrete type never changes by itself
     * (losing the last fighter keeps it); a legacy group resolves as soon as its verified
     * remaining roster is homogeneous or empty.
     */
    public static GroupType reconcile(GroupType group, Roster roster) {
        if (group == null) return migrate(roster);
        if (!group.state().legacy()) return group;
        return migrate(roster);
    }

    /**
     * Merge {@code source} into {@code target}: all-or-nothing.
     */
    public static Verdict merge(GroupType target, Roster targetRoster, GroupType source, Roster sourceRoster) {
        if (target == null) target = GroupType.AUTO;
        if (source == null) source = GroupType.AUTO;
        if (target.state().legacy() || source.state().legacy()) {
            return Verdict.reject(target, "Mixed regiments cannot be merged: split them first");
        }
        if (sourceRoster.unknown() > 0 || sourceRoster.unresolved() > 0) {
            return Verdict.reject(target, "Some soldiers of the merged regiment are not verified yet");
        }
        Set<RegimentSubtype> incoming = sourceRoster.fighting();
        if (incoming.isEmpty()) return Verdict.accept(target);
        if (incoming.size() > 1) return Verdict.reject(target, "The merged regiment is mixed");
        RegimentSubtype type = incoming.iterator().next();
        if (target.state() == State.AUTO) {
            if (targetRoster.unknown() > 0 || !targetRoster.fighting().isEmpty()) {
                return Verdict.reject(target, "The destination regiment is not verified yet");
            }
            return Verdict.accept(GroupType.typed(type));
        }
        if (target.subtype() != type) {
            return Verdict.reject(target, type.label() + " cannot join a " + target.subtype().label() + " regiment.");
        }
        return Verdict.accept(target);
    }

    /** Type of a child produced by a split of a valid regiment: the parent's type. */
    public static GroupType splitChild(GroupType parent, Roster childRoster) {
        if (parent == null) return migrate(childRoster);
        if (parent.state().legacy()) return migrate(childRoster);
        return parent;
    }

    /**
     * Deterministic bulk admission into one group (e.g. Assign Nearby Recruits). Candidates
     * must already be in the caller's deterministic order. Returns the accepted indices; for an
     * Auto group the first eligible fighter fixes the type and the rest are checked against it.
     */
    public static BulkPlan planBulk(GroupType group, List<Role> candidates) {
        GroupType current = group == null ? GroupType.AUTO : group;
        boolean[] accepted = new boolean[candidates.size()];
        int rejected = 0;
        String firstReason = "";
        for (int i = 0; i < candidates.size(); i++) {
            Verdict verdict = admit(current, candidates.get(i));
            if (verdict.accepted()) {
                accepted[i] = true;
                current = verdict.after();
            } else {
                rejected++;
                if (firstReason.isEmpty()) firstReason = verdict.reason();
            }
        }
        return new BulkPlan(accepted, current, rejected, firstReason);
    }

    public record BulkPlan(boolean[] accepted, GroupType after, int rejected, String firstReason) { }

    private static String describe(Set<RegimentSubtype> set) {
        StringBuilder text = new StringBuilder();
        for (RegimentSubtype subtype : set) {
            if (text.length() > 0) text.append(", ");
            text.append(subtype.label());
        }
        return text.toString();
    }
}
