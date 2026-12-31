package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityValue;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierCatalog;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierDefinition;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side evaluation of the regiment modifier sources shown in the inspector's modifier row.
 * Each source only <em>reports</em> a calculation that already happens in gameplay (it never adds
 * an effect of its own), so the panel can never disagree with the mechanics. A source that
 * reports nothing is inactive and gets no icon. Evaluated for every owner snapshot, so an icon
 * disappears with the next snapshot after its effect ends.
 *
 * <p>To add a source (for example weather): define it in {@link ModifierCatalog}, then add a
 * {@link Source} here that reads the real mechanic it describes.</p>
 */
public final class RegimentModifierService {
    /** Everything a source may read about one regiment for this snapshot. */
    public record Context(ServerLevel level, UUID groupId, UUID ownerId, List<AbstractRecruitEntity> members,
                          Map<Capability, CapabilityValue> capabilities) { }

    /** One modifier source: its definition and its activation and effect calculation. */
    public interface Source {
        ModifierDefinition definition();

        /** @return the active modifier, or null when the source does not apply right now */
        ActiveModifier evaluate(Context context);
    }

    /** The officer command term (CommandMath), as already applied to each man's capabilities. */
    static final Source OFFICER_PRESENCE = new Source() {
        @Override public ModifierDefinition definition() { return ModifierCatalog.OFFICER_PRESENCE; }

        @Override public ActiveModifier evaluate(Context context) {
            if (!OfficerService.commandPresent(context.groupId())) return null;
            List<ModifierEffect> effects = new ArrayList<>();
            for (Capability capability : Capability.values()) {
                CapabilityValue value = context.capabilities().get(capability);
                if (value == null || !value.available()) continue;
                effects.add(ModifierEffect.flat(ModifierStat.of(capability), value.command()));
            }
            return ActiveModifier.whole(definition().id(), effects);
        }
    };

    /** The single bounded standard resistance applied in the morale shock execution step. */
    static final Source STANDARD_BEARER = new Source() {
        @Override public ModifierDefinition definition() { return ModifierCatalog.STANDARD_BEARER; }

        @Override public ActiveModifier evaluate(Context context) {
            int covered = BattleMechanicsManager.standardCoverage(context.members(), context.groupId());
            if (covered <= 0) return null;
            double percent = -(1.0D - BattleMechanicsManager.STANDARD_RESISTANCE) * 100.0D;
            return new ActiveModifier(definition().id(),
                    List.of(ModifierEffect.percent(ModifierStat.INCOMING_MORALE_SHOCK, percent, true)),
                    covered, context.members().size());
        }
    };

    /**
     * The player general currently has no positive gameplay effect (his death is only a local
     * shock), so this source stays inactive until such an effect exists.
     */
    static final Source FIELD_MARSHAL_PRESENCE = new Source() {
        @Override public ModifierDefinition definition() { return ModifierCatalog.FIELD_MARSHAL_PRESENCE; }

        @Override public ActiveModifier evaluate(Context context) { return null; }
    };

    /** The Spear Hedge pace factor exactly as RTSMovementBoostManager applies it. */
    static final Source SPEAR_HEDGE_PACE = new Source() {
        @Override public ModifierDefinition definition() { return ModifierCatalog.SPEAR_HEDGE_PACE; }

        @Override public ActiveModifier evaluate(Context context) {
            double factor = ee.lastpagans.recruitsrtscamera.movement.RTSMovementBoostManager.formationPaceFactor(context.groupId());
            if (factor >= 0.999D) return null;
            return ActiveModifier.whole(definition().id(),
                    List.of(ModifierEffect.percent(ModifierStat.MOBILITY, (factor - 1.0D) * 100.0D, false)));
        }
    };

    private static final List<Source> SOURCES = List.of(OFFICER_PRESENCE, STANDARD_BEARER, FIELD_MARSHAL_PRESENCE,
            SPEAR_HEDGE_PACE);

    private RegimentModifierService() { }

    public static List<ActiveModifier> evaluate(Context context) {
        if (context == null || context.members().isEmpty()) return List.of();
        List<ActiveModifier> active = new ArrayList<>();
        for (Source source : SOURCES) {
            if (active.size() >= ModifierCatalog.MAX_ACTIVE) break;
            ActiveModifier modifier;
            try {
                modifier = source.evaluate(context);
            } catch (RuntimeException failure) {
                modifier = null; // a broken source shows nothing rather than breaking the snapshot
            }
            if (modifier != null && modifier.active()) active.add(modifier);
        }
        return List.copyOf(active);
    }
}
