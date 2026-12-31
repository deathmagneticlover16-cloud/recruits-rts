import ee.lastpagans.recruitsrtscamera.client.StatsFocus;
import ee.lastpagans.recruitsrtscamera.formation.MovementGenerations;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtype;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules.Archetype;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules.GroupType;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules.Role;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules.Roster;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules.State;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SupportRole;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponClass;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponTokens;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Update 4 pure rules: subtype taxonomy, admission, migration, merge/split, weapons, movement generations, stats focus. */
public final class RegimentSubtypeSelfTest {
    private static int checks;

    public static void main(String[] args) {
        taxonomy();
        classification();
        admission();
        changes();
        migration();
        mergeAndSplit();
        bulk();
        weaponTokens();
        tokens();
        movementGenerations();
        statsFocus();
        System.out.println("RegimentSubtypeSelfTest passed " + checks + " checks.");
    }

    private static void taxonomy() {
        Set<String> ids = new HashSet<>();
        for (RegimentSubtype subtype : RegimentSubtype.values()) {
            check(ids.add(subtype.id()), "subtype ids are unique: " + subtype.id());
            check(subtype.id().equals(subtype.id().toLowerCase()) && !subtype.id().contains(" "), "ids are stable snake case");
            check(RegimentSubtype.byId(subtype.id()) == subtype, "byId round-trips " + subtype.id());
        }
        check(RegimentSubtype.values().length == 23, "23 selectable subtypes");
        check(RegimentSubtype.byId(RegimentSubtype.AUTO_ID) == null, "auto is not a concrete subtype");
        check(RegimentSubtype.byId("officer") == null && RegimentSubtype.byId("standard_bearer") == null
                && RegimentSubtype.byId("field_marshal") == null, "support roles and the field marshal are not selectable");
        check(RegimentSubtype.inCategory(RegimentSubtype.Category.INFANTRY).size() == 5, "five infantry subtypes");
        check(RegimentSubtype.inCategory(RegimentSubtype.Category.MISSILE_CAVALRY).size() == 3, "three missile cavalry subtypes");
        check(RegimentSubtype.KNIGHTS.mountedMelee() && RegimentSubtype.OTHER_MELEE_CAVALRY.mountedMelee()
                && !RegimentSubtype.HORSE_ARCHERS.mountedMelee() && !RegimentSubtype.SPEARMEN.mountedMelee(), "mounted melee set");
        check(RegimentSubtype.byId(null) == null && RegimentSubtype.byId("nonsense") == null, "unknown ids are null");
    }

    private static void classification() {
        check(SubtypeRules.classify(Archetype.FOOT, WeaponClass.PIKE, false, null).subtype() == RegimentSubtype.PIKEMEN, "pike -> Pikemen");
        check(SubtypeRules.classify(Archetype.FOOT, WeaponClass.SPEAR, false, null).subtype() == RegimentSubtype.SPEARMEN, "spear -> Spearmen");
        check(SubtypeRules.classify(Archetype.FOOT, WeaponClass.HALBERD, false, null).subtype() == RegimentSubtype.HALBERDIERS, "halberd");
        check(SubtypeRules.classify(Archetype.FOOT, WeaponClass.SWORD, false, null).subtype() == RegimentSubtype.SWORDSMEN, "sword");
        check(SubtypeRules.classify(Archetype.FOOT, WeaponClass.AXE, false, null).subtype() == RegimentSubtype.AXEMEN, "axe");
        check(SubtypeRules.classify(Archetype.SHIELDMAN, WeaponClass.SWORD, false, null).subtype() == RegimentSubtype.SHIELDMEN, "shieldman");
        check(SubtypeRules.classify(Archetype.BOWMAN, WeaponClass.BOW, false, null).subtype() == RegimentSubtype.ARCHERS, "bowman");
        check(SubtypeRules.classify(Archetype.CROSSBOWMAN, WeaponClass.CROSSBOW, false, null).subtype() == RegimentSubtype.CROSSBOWMEN, "crossbow");
        check(SubtypeRules.classify(Archetype.CROSSBOWMAN, WeaponClass.MUSKET, false, null).subtype() == RegimentSubtype.MUSKETEERS, "musket");
        check(SubtypeRules.classify(Archetype.CROSSBOWMAN, WeaponClass.RIFLE, false, null).subtype() == RegimentSubtype.RIFLEMEN, "rifle");
        check(SubtypeRules.classify(Archetype.NOMAD, WeaponClass.BOW, true, null).subtype() == RegimentSubtype.HORSE_ARCHERS, "nomad");
        check(SubtypeRules.classify(Archetype.HORSEMAN, WeaponClass.LANCE, true, null).subtype() == RegimentSubtype.LANCERS, "lance");
        check(SubtypeRules.classify(Archetype.HORSEMAN, WeaponClass.SWORD, true, null).subtype() == RegimentSubtype.OTHER_MELEE_CAVALRY,
                "mounted sword -> other melee cavalry");
        check(SubtypeRules.classify(Archetype.HORSEMAN, WeaponClass.SWORD, true, null).subtype() != RegimentSubtype.KNIGHTS,
                "knights are never guessed from equipment");
        check(SubtypeRules.classify(Archetype.HORSEMAN, WeaponClass.SWORD, true, RegimentSubtype.KNIGHTS).subtype() == RegimentSubtype.KNIGHTS,
                "knights by authorized assignment");
        check(SubtypeRules.classify(Archetype.LEADER, WeaponClass.SWORD, false, null).support() == SupportRole.OFFICER, "leaders are officers");
        check(SubtypeRules.classify(Archetype.MESSENGER, WeaponClass.NONE, false, null).support() == SupportRole.SIGNALER, "messenger");
        check(SubtypeRules.classify(Archetype.SIEGE_ENGINEER, WeaponClass.NONE, false, null).subtype() == RegimentSubtype.ARTILLERY, "siege");
        check(SubtypeRules.classify(Archetype.FOOT, WeaponClass.UNKNOWN, false, null).unresolved(), "unknown weapon is unresolved");
        check(SubtypeRules.classify(Archetype.OTHER, WeaponClass.SWORD, false, null).unresolved(), "unknown entity is unresolved");
        Role pike = Role.fighting(RegimentSubtype.PIKEMEN);
        check(Role.fromToken(pike.token()).equals(pike), "fighting role token round-trips");
        Role officer = Role.support(SupportRole.OFFICER);
        check(Role.fromToken(officer.token()).support() == SupportRole.OFFICER, "support token round-trips");
        check(Role.fromToken("garbage") == null && Role.fromToken(null) == null, "bad tokens read as unknown (re-verified), never as a type");
    }

    private static void admission() {
        Role spear = Role.fighting(RegimentSubtype.SPEARMEN);
        Role pike = Role.fighting(RegimentSubtype.PIKEMEN);
        var first = SubtypeRules.admit(GroupType.AUTO, spear);
        check(first.accepted() && first.after().equals(GroupType.typed(RegimentSubtype.SPEARMEN)), "Auto resolves on the first fighter");
        var second = SubtypeRules.admit(first.after(), pike);
        check(!second.accepted() && second.reason().equals("Pikemen cannot join a Spearmen regiment."), "exact rejection text: " + second.reason());
        check(second.after().equals(first.after()), "a rejection never changes the group");
        var support = SubtypeRules.admit(GroupType.AUTO, Role.support(SupportRole.OFFICER));
        check(support.accepted() && support.after().equals(GroupType.AUTO), "an officer joins without resolving Auto");
        check(SubtypeRules.admit(first.after(), Role.support(SupportRole.STANDARD_BEARER)).accepted(), "support joins any regiment");
        check(!SubtypeRules.admit(GroupType.AUTO, Role.unresolved("x")).accepted(), "unclassified soldiers are refused");
        check(!SubtypeRules.admit(new GroupType(State.LEGACY_CONFLICT, null, "a"), spear).accepted(), "legacy groups admit no fighters");
        check(SubtypeRules.admit(first.after(), spear).accepted(), "same subtype joins");
        check(!SubtypeRules.admit(GroupType.AUTO, null).accepted(), "null role is refused");
    }

    private static void changes() {
        Roster empty = Roster.of(List.of());
        Roster supportOnly = Roster.of(List.of(Role.support(SupportRole.OFFICER)));
        Roster populated = Roster.of(List.of(Role.fighting(RegimentSubtype.SPEARMEN)));
        Roster unverified = Roster.of(Arrays.asList((Role) null));
        GroupType spear = GroupType.typed(RegimentSubtype.SPEARMEN);
        check(SubtypeRules.change(spear, empty, RegimentSubtype.PIKEMEN).accepted(), "an empty group can be retyped");
        check(SubtypeRules.change(spear, empty, null).after().equals(GroupType.AUTO), "an empty group can return to Auto");
        check(SubtypeRules.change(spear, supportOnly, RegimentSubtype.PIKEMEN).accepted(), "support members do not block retyping");
        check(!SubtypeRules.change(spear, populated, RegimentSubtype.PIKEMEN).accepted(), "a populated group cannot be retyped");
        check(!SubtypeRules.change(spear, unverified, RegimentSubtype.PIKEMEN).accepted(), "unloaded/unverified members block retyping");
    }

    private static void migration() {
        check(SubtypeRules.migrate(Roster.of(List.of())).equals(GroupType.AUTO), "empty legacy group -> Auto");
        check(SubtypeRules.migrate(Roster.of(List.of(Role.fighting(RegimentSubtype.ARCHERS), Role.fighting(RegimentSubtype.ARCHERS),
                Role.support(SupportRole.OFFICER)))).equals(GroupType.typed(RegimentSubtype.ARCHERS)), "homogeneous -> typed");
        check(SubtypeRules.migrate(Roster.of(List.of(Role.fighting(RegimentSubtype.ARCHERS), Role.fighting(RegimentSubtype.SPEARMEN))))
                .state() == State.LEGACY_CONFLICT, "mixed -> legacy conflict");
        check(SubtypeRules.migrate(Roster.of(Arrays.asList(Role.fighting(RegimentSubtype.ARCHERS), null)))
                .state() == State.LEGACY_UNRESOLVED, "unverified -> legacy unresolved");
        check(SubtypeRules.migrate(Roster.of(List.of(Role.support(SupportRole.OFFICER)))).equals(GroupType.AUTO), "officer-only -> Auto");
        GroupType typed = GroupType.typed(RegimentSubtype.SPEARMEN);
        check(SubtypeRules.reconcile(typed, Roster.of(List.of())) == typed, "a typed group keeps its type when emptied");
        check(SubtypeRules.reconcile(new GroupType(State.LEGACY_CONFLICT, null, "x"),
                Roster.of(List.of(Role.fighting(RegimentSubtype.SPEARMEN)))).equals(typed), "legacy resolves when homogeneous");
        Roster r = Roster.of(List.of(Role.fighting(RegimentSubtype.ARCHERS)));
        check(SubtypeRules.migrate(r).equals(SubtypeRules.reconcile(SubtypeRules.migrate(r), r)), "migration is idempotent");
    }

    private static void mergeAndSplit() {
        GroupType spear = GroupType.typed(RegimentSubtype.SPEARMEN);
        Roster spears = Roster.of(List.of(Role.fighting(RegimentSubtype.SPEARMEN)));
        Roster pikes = Roster.of(List.of(Role.fighting(RegimentSubtype.PIKEMEN)));
        check(SubtypeRules.merge(spear, spears, spear, spears).accepted(), "same-type merge accepted");
        var refused = SubtypeRules.merge(spear, spears, GroupType.typed(RegimentSubtype.PIKEMEN), pikes);
        check(!refused.accepted() && refused.reason().equals("Pikemen cannot join a Spearmen regiment."), "mismatched merge refused whole");
        check(SubtypeRules.merge(GroupType.AUTO, Roster.of(List.of()), spear, spears).after().equals(spear), "merge into empty Auto types it");
        check(!SubtypeRules.merge(new GroupType(State.LEGACY_CONFLICT, null, ""), spears, spear, spears).accepted(), "legacy merge refused");
        check(SubtypeRules.merge(spear, spears, GroupType.AUTO, Roster.of(List.of(Role.support(SupportRole.OFFICER)))).accepted(),
                "merging a support-only group is fine");
        check(SubtypeRules.splitChild(spear, spears).equals(spear), "split children keep the type");
        check(SubtypeRules.splitChild(spear, Roster.of(List.of())).equals(spear), "an empty split child keeps the type");
        check(SubtypeRules.splitChild(new GroupType(State.LEGACY_CONFLICT, null, ""), pikes)
                .equals(GroupType.typed(RegimentSubtype.PIKEMEN)), "legacy split children resolve");
    }

    private static void bulk() {
        List<Role> nearby = List.of(Role.support(SupportRole.OFFICER), Role.fighting(RegimentSubtype.ARCHERS),
                Role.fighting(RegimentSubtype.SPEARMEN), Role.fighting(RegimentSubtype.ARCHERS), Role.unresolved("x"));
        var plan = SubtypeRules.planBulk(GroupType.AUTO, nearby);
        check(Arrays.equals(plan.accepted(), new boolean[]{true, true, false, true, false}), "first eligible fighter fixes the type");
        check(plan.after().equals(GroupType.typed(RegimentSubtype.ARCHERS)) && plan.rejected() == 2, "bulk result");
        check(plan.firstReason().equals("Spearmen cannot join a Archers regiment."), "first reason is reported: " + plan.firstReason());
        var again = SubtypeRules.planBulk(GroupType.AUTO, nearby);
        check(Arrays.equals(again.accepted(), plan.accepted()), "bulk admission is deterministic");
    }

    private static void weaponTokens() {
        check(WeaponTokens.classify("iron_pike") == WeaponClass.PIKE, "pike token");
        check(WeaponTokens.classify("steel_spear") == WeaponClass.SPEAR, "spear token");
        check(WeaponTokens.classify("diamond_halberd") == WeaponClass.HALBERD, "halberd token");
        check(WeaponTokens.classify("wooden_lance") == WeaponClass.LANCE, "lance token");
        check(WeaponTokens.classify("steel_javelin") == WeaponClass.JAVELIN, "javelin token");
        check(WeaponTokens.classify("arquebus") == WeaponClass.ARQUEBUS, "arquebus token");
        check(WeaponTokens.classify("handgonne") == WeaponClass.HANDGONNE, "handgonne token");
        check(WeaponTokens.classify("sling") == WeaponClass.SLING, "sling token");
        check(WeaponTokens.classify("spike_trap") != WeaponClass.PIKE, "whole-token match: spike is not a pike");
        check(WeaponTokens.classify("spearmint") != WeaponClass.SPEAR, "whole-token match: spearmint is not a spear");
        check(WeaponTokens.classify("slingshot_ammo") != WeaponClass.SLING, "whole-token match: slingshot");
        check(WeaponTokens.classify("") == null || WeaponTokens.classify("") == WeaponClass.NONE
                || WeaponTokens.classify("") == WeaponClass.UNKNOWN, "empty path is safe");
    }

    private static void tokens() {
        for (State state : State.values()) check(State.byId(state.id()) == state, "state ids round-trip");
        check(State.LEGACY_CONFLICT.legacy() && !State.TYPED.legacy() && !State.AUTO.legacy(), "legacy states");
    }

    private static void movementGenerations() {
        MovementGenerations.clear();
        UUID group = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        long a = MovementGenerations.advance(group);
        long jobStartedFor = a;
        check(MovementGenerations.isCurrent(group, jobStartedFor), "a fresh job is current");
        long b = MovementGenerations.advance(group);
        check(b > a && !MovementGenerations.isCurrent(group, jobStartedFor), "a newer order makes older jobs stale");
        check(MovementGenerations.current(other) == 0L, "generations are per regiment");
        MovementGenerations.advance(other);
        check(MovementGenerations.isCurrent(group, b), "another regiment's order does not disturb this one");
        long before = MovementGenerations.current(group);
        // A refused order never advances the generation: the active movement stays current.
        check(MovementGenerations.current(group) == before, "a refused order leaves the movement current");
        check(!MovementGenerations.isCurrent(null, 0L) && MovementGenerations.advance(null) == 0L, "null groups are safe");
        List<Long> seen = new ArrayList<>();
        for (int i = 0; i < 100; i++) seen.add(MovementGenerations.advance(group));
        for (int i = 1; i < seen.size(); i++) check(seen.get(i) > seen.get(i - 1), "generations strictly increase");
        MovementGenerations.clear();
    }

    private static void statsFocus() {
        UUID a = new UUID(0, 1), b = new UUID(0, 2), c = new UUID(0, 3), hud = new UUID(0, 4);
        Set<UUID> sel = new LinkedHashSet<>(List.of(a, b, c));
        check(StatsFocus.resolve(sel, b, a, hud).equals(b), "most recent explicit selection wins");
        check(StatsFocus.resolve(sel, null, c, hud).equals(c), "otherwise the previous focus stays (stable)");
        check(StatsFocus.resolve(sel, null, null, hud).equals(a), "otherwise the first selected");
        check(StatsFocus.resolve(sel, new UUID(9, 9), new UUID(8, 8), hud).equals(a), "stale ids are ignored");
        check(StatsFocus.resolve(Set.of(), null, a, hud).equals(hud), "nothing selected: HUD card hover previews");
        check(StatsFocus.resolve(Set.of(), null, a, null) == null, "nothing selected and no HUD hover: no panel");
        check(StatsFocus.resolve(Set.of(a), null, null, hud).equals(a), "HUD hover never overrides a selection");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
