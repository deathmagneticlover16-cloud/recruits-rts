package ee.lastpagans.recruitsrtscamera.network;

import ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierCatalog;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierKind;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat;
import java.util.ArrayList;
import java.util.List;

import ee.lastpagans.recruitsrtscamera.battle.GroupBattleSnapshot;
import ee.lastpagans.recruitsrtscamera.client.ClientBattleState;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityValue;
import ee.lastpagans.recruitsrtscamera.regiment.Encumbrance;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Owner-only regiment snapshot (protocol rts-camera-171). Sent by BattleMechanicsManager only to
 * the owning player; enemy players never receive another player's capabilities, training or
 * officer data.
 */
public record BattleStateSyncPacket(Map<UUID, GroupBattleSnapshot> groups) {
    public static final int MAX_GROUPS = 128;
    private static final int MAX_NAME = 64;
    private static final int MAX_MODIFIER_ID = 32;

    public BattleStateSyncPacket {
        groups = Map.copyOf(groups);
    }

    public static void encode(BattleStateSyncPacket packet, FriendlyByteBuf buffer) {
        int count = Math.min(MAX_GROUPS, packet.groups.size());
        buffer.writeVarInt(count);
        int written = 0;
        for (Map.Entry<UUID, GroupBattleSnapshot> entry : packet.groups.entrySet()) {
            if (written++ >= count) break;
            GroupBattleSnapshot s = entry.getValue();
            buffer.writeUUID(entry.getKey());
            buffer.writeVarInt(Math.max(0, s.currentCount()));
            buffer.writeVarInt(Math.max(0, s.combatBaseline()));
            buffer.writeBoolean(s.routedThisBattle());
            buffer.writeFloat(s.morale());
            buffer.writeByte(s.moraleState());
            buffer.writeFloat(s.cohesion());
            buffer.writeFloat(s.exhaustion());
            buffer.writeFloat(s.ammunitionPerShooter());
            buffer.writeFloat(s.missileShare());
            for (Capability capability : Capability.values()) {
                CapabilityValue v = s.capabilities().get(capability);
                buffer.writeBoolean(v.available());
                if (!v.available()) continue;
                buffer.writeFloat((float) v.base());
                buffer.writeFloat((float) v.training());
                buffer.writeFloat((float) v.equipment());
                buffer.writeFloat((float) v.command());
                buffer.writeFloat((float) v.condition());
                buffer.writeFloat((float) v.value());
            }
            buffer.writeFloat(s.carriedWeight());
            buffer.writeFloat(s.carryCapacity());
            buffer.writeFloat(s.pooledLoadRatio());
            buffer.writeByte(s.encumbrance().ordinal());
            buffer.writeFloat(s.foodPerMan());
            buffer.writeFloat(s.experience());
            buffer.writeByte(s.order());
            buffer.writeByte(s.chargePhase());
            buffer.writeVarInt(s.reasons());
            buffer.writeByte(s.modifiers().size());
            for (ActiveModifier modifier : s.modifiers()) {
                buffer.writeUtf(modifier.id(), MAX_MODIFIER_ID);
                buffer.writeVarInt(modifier.covered());
                buffer.writeVarInt(modifier.strength());
                buffer.writeByte(modifier.effects().size());
                for (ModifierEffect effect : modifier.effects()) {
                    buffer.writeByte(effect.stat().ordinal());
                    buffer.writeByte(effect.kind().ordinal());
                    buffer.writeFloat((float) effect.value());
                    buffer.writeBoolean(effect.beneficial());
                }
            }
            GroupBattleSnapshot.OfficerView officer = s.officer();
            buffer.writeBoolean(officer != null);
            if (officer != null) {
                buffer.writeUUID(officer.officerId());
                buffer.writeBoolean(officer.name() != null);
                if (officer.name() != null) buffer.writeUtf(clip(officer.name()), MAX_NAME);
                buffer.writeBoolean(officer.loaded());
            }
            buffer.writeByte(s.formationEligibility() & 0xFF);
        }
    }

    private static double finite(float value) { return Float.isFinite(value) ? value : 0.0D; }

    private static String clip(String value) {
        if (value == null) return "";
        return value.length() > MAX_NAME ? value.substring(0, MAX_NAME) : value;
    }

    public static BattleStateSyncPacket decode(FriendlyByteBuf buffer) {
        int size = Math.max(0, Math.min(MAX_GROUPS, buffer.readVarInt()));
        Map<UUID, GroupBattleSnapshot> groups = new LinkedHashMap<>();
        for (int i = 0; i < size; i++) {
            UUID id = buffer.readUUID();
            int current = buffer.readVarInt();
            int baseline = buffer.readVarInt();
            boolean routed = buffer.readBoolean();
            float morale = buffer.readFloat();
            int moraleState = buffer.readByte();
            float cohesion = buffer.readFloat();
            float exhaustion = buffer.readFloat();
            float ammo = buffer.readFloat();
            float missileShare = buffer.readFloat();
            EnumMap<Capability, CapabilityValue> capabilities = new EnumMap<>(Capability.class);
            for (Capability capability : Capability.values()) {
                if (!buffer.readBoolean()) {
                    capabilities.put(capability, CapabilityValue.unavailable(capability));
                    continue;
                }
                capabilities.put(capability, new CapabilityValue(capability, true, finite(buffer.readFloat()),
                        finite(buffer.readFloat()), finite(buffer.readFloat()), finite(buffer.readFloat()),
                        finite(buffer.readFloat()), finite(buffer.readFloat())));
            }
            float weight = buffer.readFloat();
            float capacity = buffer.readFloat();
            float ratio = buffer.readFloat();
            Encumbrance encumbrance = Encumbrance.fromWire(buffer.readByte());
            float food = buffer.readFloat();
            float experience = buffer.readFloat();
            int order = buffer.readByte();
            int chargePhase = buffer.readByte();
            int reasons = buffer.readVarInt();
            int modifierCount = Math.max(0, Math.min(ModifierCatalog.MAX_ACTIVE, buffer.readUnsignedByte()));
            List<ActiveModifier> modifiers = new ArrayList<>(modifierCount);
            for (int m = 0; m < modifierCount; m++) {
                String modifierId = buffer.readUtf(MAX_MODIFIER_ID);
                int covered = buffer.readVarInt();
                int strength = buffer.readVarInt();
                int effectCount = Math.max(0, Math.min(ActiveModifier.MAX_EFFECTS, buffer.readUnsignedByte()));
                List<ModifierEffect> effects = new ArrayList<>(effectCount);
                for (int e = 0; e < effectCount; e++) {
                    ModifierStat stat = ModifierStat.fromWire(buffer.readUnsignedByte());
                    ModifierKind kind = ModifierKind.fromWire(buffer.readUnsignedByte());
                    float value = buffer.readFloat();
                    boolean beneficial = buffer.readBoolean();
                    if (stat != null) effects.add(new ModifierEffect(stat, kind, finite(value), beneficial));
                }
                // Unknown sources (newer server) are dropped rather than drawn as blank icons.
                if (ModifierCatalog.get(modifierId) != null) modifiers.add(new ActiveModifier(modifierId, effects, covered, strength));
            }
            GroupBattleSnapshot.OfficerView officer = null;
            if (buffer.readBoolean()) {
                UUID officerId = buffer.readUUID();
                String name = buffer.readBoolean() ? buffer.readUtf(MAX_NAME) : null;
                officer = new GroupBattleSnapshot.OfficerView(officerId, name, buffer.readBoolean());
            }
            int eligibility = buffer.readUnsignedByte();
            groups.put(id, new GroupBattleSnapshot(current, baseline, routed, morale, moraleState, cohesion,
                    exhaustion, ammo, missileShare, capabilities, weight, capacity, ratio, encumbrance, food,
                    experience, order, chargePhase, reasons, modifiers, officer, eligibility));
        }
        return new BattleStateSyncPacket(groups);
    }

    public static void handle(BattleStateSyncPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> ClientBattleState.replace(packet.groups));
        context.setPacketHandled(true);
    }
}
