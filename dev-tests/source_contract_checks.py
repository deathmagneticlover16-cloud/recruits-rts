#!/usr/bin/env python3
"""Targeted source contracts for Commander 0.17.0 behavior."""

from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]


def source(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")


def require(text: str, token: str, description: str) -> None:
    if token not in text:
        raise AssertionError(description)


def forbid(text: str, token: str, description: str) -> None:
    if token in text:
        raise AssertionError(description)


formation = source("src/main/java/ee/lastpagans/recruitsrtscamera/formation/NativeFormationController.java")
pathfinder = source("src/main/java/ee/lastpagans/recruitsrtscamera/navigation/TacticalPathfinder.java")
steering = source("src/main/java/ee/lastpagans/recruitsrtscamera/navigation/LocalFormationSteering.java")
mounted_motion = source("src/main/java/ee/lastpagans/recruitsrtscamera/navigation/MountedFormationMotion.java")
keys = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/RTSCameraKeyMappings.java")
controller = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/RTSCameraController.java")
overlay = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CommanderOverlay.java")
facade = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/RTSCommandFacade.java")
client_battle = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/ClientBattleState.java")
gate = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/InputGate.java")
network = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/RTSCameraNetwork.java")
rotate_packet = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/RotateFormationPacket.java")
translate_packet = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/TranslateGroupsPacket.java")
ui_ids = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CommanderUiElementIds.java")
ui_registry = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CommanderUiRegistry.java")
cavalry = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/CavalryTacticalController.java")
ballistic_arc = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/BallisticArc.java")
ranged_arc = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/RangedProjectileArc.java")
selection_groups = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/SelectionGroupManager.java")
face_mixin = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/NativeFaceCommandMixin.java")
movement = source("src/main/java/ee/lastpagans/recruitsrtscamera/movement/RTSMovementBoostManager.java")
attack = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/RTSGroupAttackManager.java")
tactical = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/TacticalCombatManager.java")
strategic_fire = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/StrategicFireManager.java")
strategic_packet = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/StrategicFirePacket.java")
fire_packet = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/FireControlPacket.java")
cavalry_combat = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/CavalryCombatManager.java")
mode_packet = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/RTSModeStatePacket.java")
attack_packet = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/AttackGroupsPacket.java")
formation_packet = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/SetFormationPacket.java")
animation_hints = source("src/main/java/ee/lastpagans/recruitsrtscamera/animation/CommanderAnimationHints.java")
slots = source("src/main/java/ee/lastpagans/recruitsrtscamera/formation/FormationSlotMath.java")
formation_service = source("src/main/java/ee/lastpagans/recruitsrtscamera/formation/FormationService.java")
rumble = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/CavalryRumbleManager.java")
triumph = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/MountedTriumphManager.java")
spa = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/SeriousAnimationsCompat.java")
lance_compat = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/EpicKnightsLanceCompat.java")
lance_sync = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/LancePoseSyncPacket.java")
rumble_client = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CavalryRumbleClient.java")
group_flag_client = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/GroupFlagClientState.java")
group_flag_screen = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/ImmersivePaintingsFlagScreen.java")
group_flag_data = source("src/main/java/ee/lastpagans/recruitsrtscamera/persistence/RTSGroupFlagSavedData.java")
group_flag_command = source("src/main/java/ee/lastpagans/recruitsrtscamera/server/GroupFlagCommand.java")
group_flag_set = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/SetGroupFlagPacket.java")
group_flag_sync = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/GroupFlagStateSyncPacket.java")
mounted_facing_client = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/MountedFacingClient.java")
icy_horse_sounds = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/IcyHorseSoundsCompat.java")
mount_push = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/RTSMountEntityPushMixin.java")
mount_control = source("src/main/java/ee/lastpagans/recruitsrtscamera/movement/RTSMountControlRegistry.java")
scheduler = source("src/main/java/ee/lastpagans/recruitsrtscamera/runtime/RecruitAIScheduler.java")
stats = source("src/main/java/ee/lastpagans/recruitsrtscamera/regiment/Capability.java")
capability_math = source("src/main/java/ee/lastpagans/recruitsrtscamera/regiment/CapabilityMath.java")
stat_service = source("src/main/java/ee/lastpagans/recruitsrtscamera/troops/TroopStatService.java")
food_carry = source("src/main/java/ee/lastpagans/recruitsrtscamera/troops/RecruitFoodCarryManager.java")
equipment_compat = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/TroopEquipmentCompat.java")
battle = source("src/main/java/ee/lastpagans/recruitsrtscamera/battle/BattleMechanicsManager.java")
routing = source("src/main/java/ee/lastpagans/recruitsrtscamera/battle/RoutedGroupManager.java")
world_renderer = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/TacticalWorldRenderer.java")
render_scene = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/TacticalRenderScene.java")
runtime_registry = source("src/main/java/ee/lastpagans/recruitsrtscamera/runtime/RecruitRuntimeRegistry.java")
spatial_index = source("src/main/java/ee/lastpagans/recruitsrtscamera/runtime/RecruitSpatialIndex.java")
mass = source("src/main/java/ee/lastpagans/recruitsrtscamera/battle/BattlefieldMassManager.java")
terrain_cache = source("src/main/java/ee/lastpagans/recruitsrtscamera/navigation/TacticalTerrainCache.java")
server_config = source("src/main/java/ee/lastpagans/recruitsrtscamera/config/RTSServerConfig.java")
language = source("src/main/resources/assets/recruits_rts_camera/lang/en_us.json")
thrown_weapon = source("src/main/java/ee/lastpagans/recruitsrtscamera/projectile/ThrownRecruitWeaponEntity.java")
throw_manager = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/ThrowableWeaponManager.java")
shield_tactics = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/ShieldTactics.java")
shield_mixin = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/RecruitShieldMixin.java")
projectile_awareness = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/ProjectileAwarenessManager.java")
sounds = source("src/main/resources/assets/recruits_rts_camera/sounds.json")
death_sounds = source("src/main/java/ee/lastpagans/recruitsrtscamera/audio/RecruitDeathSoundManager.java")
observer_packet = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/CameraObserverPacket.java")
observer_manager = source("src/main/java/ee/lastpagans/recruitsrtscamera/server/RTSObserverManager.java")
observer_mixin = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/ServerLevelObserverMixin.java")
smoke_manager = source("src/main/java/ee/lastpagans/recruitsrtscamera/effects/BlackPowderSmokeManager.java")
client_events = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/RTSCameraClientEvents.java")
routing_data = source("src/main/java/ee/lastpagans/recruitsrtscamera/persistence/RTSRoutingSavedData.java")
death_sound_mixin = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/RecruitDeathSoundMixin.java")
trotting_compat = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/TrottingWagonsCompat.java")
trotting_combat = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/TrottingWagonsCombatManager.java")
trotting_client = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/TrottingWagonsClientCompat.java")
trotting_driving = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/TrottingWagonsDrivingManager.java")
chariot_math = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/ChariotFormationMath.java")
trotting_driver_mixin = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/TrottingWagonRecruitDriverMixin.java")
trotting_invoker = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/TrottingVehicleInvoker.java")
trotting_pick = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/TrottingArmoredWagonMixin.java")
trotting_math = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/ScythedWagonMath.java")
mods_toml = source("src/main/resources/META-INF/mods.toml")
cinematic_camera = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CinematicFieldCamera.java")
cinematic_math = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CinematicCameraMath.java")
cinematic_wind = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CinematicLivingWindAudio.java")
living_wind_mixin = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/LivingWindGainMixin.java")
camera_mixins = source("src/main/resources/recruits_rts_camera.mixins.json")
camera_type_mixin = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/CinematicCameraTypeMixin.java")
foliage_mixin = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/CinematicFoliageShaderMixin.java")
battlefield_smoke = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/BattlefieldSmokeClient.java")
battlefield_haze = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/BattlefieldHazeParticle.java")
client_config = source("src/main/java/ee/lastpagans/recruitsrtscamera/config/RTSClientConfig.java")

require(keys, "event.register(FIELD_COMMAND_CAMERA)",
        "the experimental field camera needs its own configurable mapping")
require(cinematic_camera, "FIELD_COMMAND_CAMERA.consumeClick()",
        "field-camera elevation must use edge-triggered toggle input")
require(cinematic_camera, "requestedElevated = !requestedElevated",
        "a second toggle press must reverse the live transition")
require(cinematic_camera, "|| RTSCameraController.isActive()",
        "the field camera must not replace or interfere with detached RTS Freecam")
require(cinematic_camera, "camera.getEntity() != player",
        "the field camera must stay anchored to the live player camera entity")
require(cinematic_camera, "FIELD_CAMERA_MAX_PREDICTION",
        "horizontal predictive lead must remain bounded")
require(cinematic_camera, "CinematicCameraMath.trajectoryArc",
        "vertical and horizontal displacement need a pronounced curved trajectory")
require(cinematic_camera, "FIELD_CAMERA_ELEVATION_TIMING",
        "camera elevation needs its own configurable transition timing")
require(cinematic_camera, "FIELD_CAMERA_HORIZONTAL_TIMING",
        "camera horizontal displacement needs its own configurable timing")
require(cinematic_camera, "FIELD_CAMERA_DISPLACEMENT_SCALE",
        "existing client configs need a new physical displacement intensity")
require(cinematic_camera, "FIELD_CAMERA_PREDICTION_BOOST",
        "existing client configs need a stronger predictive glide multiplier")
require(cinematic_camera, "ClipContext.Block.COLLIDER",
        "field-camera travel needs terrain collision")
for token in ("setPos(", "setYRot(", "setXRot(", "setDeltaMovement(", "stopRiding("):
    forbid(cinematic_camera, token,
           "field-camera rendering must never mutate player or mount transforms")
require(cinematic_math, "-(Math.cos(Math.PI * clamped) - 1.0D) * 0.5D",
        "camera and wind transitions must use the specified ease-in-out sine")
require(cinematic_wind, "1.0D + (maximum - 1.0D)",
        "LivingWind amplification must scale its existing gain from unity")
require(cinematic_camera, "CinematicLivingWindAudio.update(WIND.eased())",
        "LivingWind gain must follow its own sine-shaped reversible channel")
require(cinematic_wind, "Math.max(originalGain, safetyLimit)",
        "the safety ceiling must not make LivingWind quieter than its original mix")
require(living_wind_mixin, "@Pseudo",
        "LivingWind must remain an optional client integration")
require(living_wind_mixin, 'method = "setGain(F)V"',
        "RTS must amplify LivingWind's freshly mixed gain instead of creating audio")
require(living_wind_mixin, "requestedGain = CinematicLivingWindAudio.amplify(requestedGain)",
        "LivingWind 1.4 must receive amplification at its active requested-gain field")
require(living_wind_mixin, "if (ageTicks == 0) smoothedGain = requestedGain",
        "new LivingWind crossfade clips must inherit the current cinematic gain")
require(living_wind_mixin, "require = 0",
        "an absent or incompatible LivingWind must not prevent RTS from loading")
require(camera_type_mixin, 'method = "isFirstPerson"',
        "cinematic rendering must use Minecraft's established third-person perspective path")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/CinematicFovMixin.java"),
        'method = "renderItemInHand"', "cinematic mode must suppress first-person hands")
require(cinematic_camera, "BlockTags.LEAVES",
        "camera collision may bypass leaves but not solid terrain")
require(foliage_mixin, 'getUniform("RtsFoliageStrength")',
        "cutout foliage fading must be render-time and camera-relative")
for shader in ("rendertype_cutout", "rendertype_cutout_mipped"):
    shader_source = source(f"src/main/resources/assets/minecraft/shaders/core/{shader}.fsh")
    require(shader_source, "smoothstep(RtsFoliageClear, RtsFoliageFade, vertexDistance)",
            f"{shader} must smoothly fade porous foliage by camera distance")
    require(shader_source, "if (opacity <= dither(gl_FragCoord.xy)) discard;",
            f"{shader} needs depth-safe cutout transparency without chunk rebuilds")
for mixin_name in ("CameraAccess", "CinematicCameraMixin", "CinematicCameraTypeMixin",
                   "CinematicFoliageShaderMixin", "CinematicFovMixin", "LivingWindGainMixin"):
    require(camera_mixins, mixin_name, f"{mixin_name} must be registered as a client mixin")
require(steering, "double requestedY = Math.max(-0.035D, Math.min(0.035D",
        "swimming must use signed bounded vertical correction")
forbid(steering, "double requestedY = Math.max(0.035D",
       "swimming must never force a positive vertical impulse every tick")
require(battlefield_smoke, "MAX_REGIONS = 96",
        "battlefield smoke aggregation needs a hard shared-region bound")
require(battlefield_smoke, "BATTLEFIELD_SMOKE_PARTICLE_LIMIT",
        "persistent haze must obey its client-side active-particle limit")
require(battlefield_haze, "BATTLEFIELD_SMOKE_LIFETIME_SECONDS",
        "persistent haze lifetime must remain configurable")
for smoke_setting in ("BATTLEFIELD_SMOKE_DENSITY", "BATTLEFIELD_SMOKE_OPACITY",
                      "BATTLEFIELD_SMOKE_DRIFT_SPEED", "BATTLEFIELD_SMOKE_ACCUMULATION"):
    require(client_config, smoke_setting, f"missing client smoke setting {smoke_setting}")

require(formation, "applyFormationFacing(recruit, mover,", "formation movement needs one facing owner")
require(formation, "? memberHeading : headingTo(mover.position(), desired, memberHeading)",
        "stationary members must face their slot while rotating, then restore final facing")
require(formation, "state.travelHeading", "travelling members must retain the shared route tangent")
require(formation, "addGoal(-10, lease.goal)", "mounted formations need exclusive horse goal ownership")
require(formation, "Flag.MOVE, Flag.LOOK, Flag.JUMP, Flag.TARGET",
        "horse puppet goal must suppress every competing control channel")
forbid(formation, "SLOT_JITTER", "authored formation slots must not receive random movement offsets")
forbid(formation, "signedUnit(", "slot destinations must remain exact and deterministic")
require(cavalry, "Flag.MOVE, Flag.LOOK, Flag.JUMP, Flag.TARGET",
        "mounted tactical combat must keep the horse under rider control")
forbid(cavalry, "s.mount.getNavigation().stop();\n                if (s.maneuver.blocked",
       "combat stall recovery must not inject an animation-breaking stop")
require(cavalry, "lastNavigationGoal.distanceToSqr(navigationGoal) > 2.5D * 2.5D",
        "combat navigation must avoid redundant path resets")
require(cavalry, "approachHeading(state.appliedHeading, desiredYaw, 4.5F)",
        "combat cavalry must ease rider and mount yaw through the broad turn")
require(cavalry, "CommanderAnimationHints.updateMovement(s.rider, true, galloping)",
        "only charge and pass phases should publish the cavalry running animation")
require(cavalry, "case TURN -> 0.78D", "cycling cavalry must turn at an ordinary controlled pace")
forbid(cavalry, "now - s.lastNavigationAt >= 30L",
       "accepted combat paths must not be periodically restarted")
require(cavalry, "!s.navigationAccepted && now - s.lastNavigationAt >= 5L",
        "rejected combat paths need a bounded retry interval")
require(cavalry, "s.lastNavigationAt = now;",
        "a rejected path must not falsify its timestamp and retry every tick")
require(cavalry, "TacticalPathfinder.canSteerDirect(",
        "cavalry must terrain-check a direct pass through an occupied frontage")
require(cavalry, "s.mount.getMoveControl().setWantedPosition(",
        "a safe committed pass must not stop when navigation reaches the enemy line")
require(cavalry, "s.mount.setDeltaMovement(momentum);",
        "navigation-to-pass control must preserve animation momentum")
maneuver = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/CavalryManeuver.java")
require(maneuver, "TURN_RADIUS = 3.0D", "cavalry attack loops must use the quarter-radius hairpin")
require(maneuver, "TURN_STEPS = 12", "cavalry hairpins need small stable steering changes")
require(maneuver, "PASS_DISTANCE = 5.5D", "cavalry attack loops must use the quarter-length pass")
require(maneuver, "return turnWaypoint(turnStep);", "pass-to-turn handoff must not insert a stopped tick")
require(maneuver, "turnPoint.add(direction.scale(-1.5D))", "short hairpin exit must carry motion into replanning")
forbid(cavalry, "if (++s.repath < 10) return;",
       "combat maneuvers must not wait after reaching an intermediate waypoint")
forbid(formation[formation.index("private static void claim("):formation.index("private static void releaseMembers(")],
       "ownerRot", "claim must not compete for rotation")
require(formation, "new Vec3(goal.x, resolved.y, goal.z)",
        "completed routes must preserve the exact horizontal destination")
require(formation, "state.slotHeading = state.heading;",
        "authored formation geometry must remain fixed while bodies face the route tangent")
require(formation, "worldSlotPoints(start, heading, offsets)",
        "new orders must assign slots against live geometry instead of the distant destination")
forbid(formation, "stabilizeMountedSlots", "movement must never reassign occupied formation slots")
require(formation, "cohesionTarget = Math.max(0.68D",
        "the virtual centre must slow while physical members assemble")
require(formation, "cohesionTarget - state.cohesionScale, -0.04D, 0.04D",
        "cohesion pace changes must be eased instead of pulsing")
require(formation, "mover.setDeltaMovement(momentum)",
        "manual-control handoffs must preserve momentum for continuous animation")
require(formation, "ordinarySupportedRise = fallenBehind && direct",
        "verified one-block rises must stay under the continuous slot controller")
require(formation, "desired.y - mover.getY() <= 1.25D",
        "continuous rise handling must remain bounded to an ordinary supported step")
require(pathfinder, "FORMATION_SLOT_MAX_DROP = 1.25D",
        "final formation slots must accept an ordinary supported one-block descent")
require(pathfinder, "allowOrdinaryDescent || destination.y < start.y - 0.60D",
        "direct descent must require a lower destination or an explicitly verified continuation")
require(formation, "TacticalPathfinder.standableAt(level, mover, mover.position())",
        "an unsafe outer slot must hold its current supported column instead of targeting air")
require(formation, "travelling && state.route.complete()",
        "route synchronization must not append an unverified tail to an incomplete route")
require(formation, "state.routeGeneration != routeGeneration",
        "obsolete queued formation routes must not overwrite a replacement order")
require(formation, "agent.pathGeneration != pathGeneration",
        "obsolete queued member paths must not restore a discarded steering goal")
require(formation, "desiredTravelHeading = movementHeading(state)",
        "formation travel yaw must come from the shared route tangent")
require(formation, "angleDifference(state.travelHeading, desiredTravelHeading)",
        "shared travel yaw needs a deadband that rejects tiny route noise")
require(formation, "approachHeading(state.travelHeading, desiredTravelHeading, 10.0F)",
        "the group-owned travel yaw must turn smoothly through angled orders")
require(formation, "turningPaceScale(state)",
        "hard route turns must slow smoothly without injecting a stopped tick")
forbid(formation, "mountedTravelHeading(",
       "per-member mounted yaw smoothing must not split rider/mount pairs across the formation")
require(formation, "controlledHeading = state.travelHeading;",
        "moving riders and mounts must receive the exact shared formation yaw")
require(formation, "float previousYaw = mover.getYRot();",
        "rider and mount interpolation must start from the same previous yaw")
require(mounted_facing_client, "recruit.getShouldHoldPos()",
        "client render alignment must be limited to formation-held recruits")
require(mounted_facing_client, "float yaw = mount.getYRot();",
        "client render alignment must use the mount as the shared yaw source")
require(mounted_facing_client, "recruit.yBodyRotO = previousYaw;",
        "rider render interpolation must exactly match its mount")
require(formation, "RecruitAIScheduler.submitIncremental(",
        "formation and member routes must continue through bounded scheduler slices")
require(formation, "state.routeGoal = requestedDestination",
        "partial safe routes must retain their continuation goal")
require(formation, "MAX_PENDING_ROUTE_CONTINUITY = 6.0D",
        "running formations need enough verified continuity to span a multi-slice route handoff")
require(formation, "travelling && state.routePending && state.pendingRouteContinuity",
        "a pending replacement route must not zero the shared formation velocity")
require(formation, "TacticalPathfinder.standableAt(level, representative",
        "pending-route continuity must prove collision-backed terrain on every step")
require(formation, "elevation > 1.25D || elevation < -0.60D",
        "pending-route continuity must reject unsafe rises and drops")
require(formation, "state.routeIndex = routeResumeIndex(state.route.points(), state.center)",
        "a replacement route must resume ahead of a formation that kept moving")

require(pathfinder, "mover instanceof AbstractHorse", "cavalry rises need a dedicated route cost")
require(steering, "if (mover.onGround())",
        "mounted local steering must actively jump a safe rise")
require(steering, "if (recruit.getVehicle() == mover)",
        "mounted steering must branch before foot separation is applied")
require(mounted_motion, "formationX / formationSpeed",
        "mounted velocity must follow the continuous shared formation vector")
require(mounted_motion, "lateralCurrentX * 0.32D",
        "mounted slot correction must damp lateral overshoot")
require(mounted_motion, "Math.min(0.09D, 0.026D + 0.016D * (slotDistance - 1.5D))",
        "mounted lateral authority must stay bounded yet let a far rider rejoin")
require(mounted_motion, "clamp(catchUpScale, 1.0D, 1.25D)",
        "mounted catch-up must remain a bounded allowance, never a launch")
require(formation, "coherentExternalOrder(members)",
        "one transient Recruit flag must not cancel a whole formation")
require(formation, "Math.ceil(members.size() * 0.60D)",
        "native order handoff must require a coherent group majority")
require(formation, "Math.atan2(-motion.x, motion.z)",
        "mounted facing must follow the body's real travel vector")
require(formation, "recruit.getVehicle() == mover && mover.onGround()",
        "mounted tactical waypoints must actively jump a safe rise")
require(pathfinder, "if (!dryAt(level, mover, feet)) return null;", "fluid rejection must remain")
require(pathfinder, "MAX_SWIM_CELLS = 8", "small-river swimming must have a hard range bound")
require(pathfinder, "if (!current.swimming && remaining < closestDistance)",
        "an incomplete route must never terminate in open water")
require(pathfinder, "state.canBeReplaced()", "replaceable brush must not become a tactical wall")
require(steering, "steerSwimming", "RTS recruits need active forward swimming and buoyancy")
require(terrain_cache, "shape.isEmpty() ? List.of()", "unsupported terrain rejection must remain")
require(pathfinder, "new SegmentProbe(", "safe open routes must be straightened incrementally")
require(pathfinder, "requiredAnchors.contains", "route smoothing must preserve constrained terrain anchors")
require(pathfinder, "SEARCH_TIME_BUDGET_NANOS = 20_000_000L",
        "each tactical search must yield a safe partial route before a multi-second tick spike")
require(pathfinder, "RouteBuildSession", "route reconstruction and smoothing must also be resumable")
require(pathfinder, "neighborBuffer", "A-star must reuse its expansion buffer")
require(scheduler, "TASK_SLICE_NANOS = 1_500_000L", "individual AI jobs need a hard scheduler slice")
require(scheduler, "SERVER_TICK_WORK_BUDGET_NANOS = 8_000_000L", "queued AI needs a global tick budget")
require(terrain_cache, "cache.surfaces", "terrain collision shapes must be shared within a server tick")
require(terrain_cache, "cache.fluids", "fluid safety samples must be shared within a server tick")
terrain_revisions = source("src/main/java/ee/lastpagans/recruitsrtscamera/navigation/TacticalTerrainRevisions.java")
require(terrain_revisions, "MAX_TRACKED_REGIONS_PER_DIMENSION = 65_536",
        "long-running servers need a hard bound on remembered terrain-change regions")
require(pathfinder, "cancelForTerrainChange", "resumed searches must reject terrain edited between slices")
require(controller, "ClientBattlefieldSnapshot", "hover, vision and card systems need one client snapshot")
require(mounted_facing_client, "commanderLoadedLivingEntities()",
        "mounted render alignment must reuse the client battlefield snapshot")
require(controller, "retainedTacticalScene", "tactical scene data must be retained between render frames")
require(world_renderer, "retainedRoutes", "route geometry must be retained until scene data changes")
require(world_renderer, "shape.max(Direction.Axis.Y)",
        "planned formation slots must follow snow and shallow collision surfaces")
require(world_renderer, "getShape(MC.level, pos)",
        "planned slots must use snow's visible outline rather than its empty first-layer collision")
forbid(world_renderer, "getCollisionShape(MC.level, pos)",
       "planned slots must not sink beneath non-colliding snow layers")
ground_markers = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/GroundSelectionMarkerRenderer.java")
require(ground_markers, "shape.max(Direction.Axis.Y)",
        "hover and selection circles must follow snow and shallow collision surfaces")
require(ground_markers, "getShape(MC.level, pos)",
        "selection circles must use the visible snow surface")
forbid(ground_markers, "getCollisionShape(MC.level, pos)",
       "selection circles must not remain under one-layer snow")

require(keys, "GLFW.GLFW_KEY_E", "E must move the camera up")
require(keys, "GLFW.GLFW_KEY_Q", "Q must move the camera down")
require(keys, "GLFW.GLFW_KEY_SPACE", "Space must be the planned-order hold action")
forbid(gate, '"key.jump"', "Space must not pass through as Freecam vertical input")
forbid(gate, '"key.sneak"', "Ctrl/sneak must not pass through as Freecam vertical input")
require(controller, "visible.addAll(CURRENT_ORDER_PREVIEWS.keySet())",
        "Space preview must include unselected planned orders")
require(controller, "deliberately has no moving crosshair/attack artwork",
        "the visible moving cursor must stay removed")
require(controller, "translationRotationDegrees", "Alt translation needs retained Ctrl rotation")
require(controller, "GLFW.GLFW_KEY_LEFT_CONTROL", "Ctrl must rotate during Alt translation")
require(controller, "freeCamera.setPos(anchor.x, anchor.y + 14.0D, anchor.z)",
        "RTS camera must begin fourteen blocks above the player")
require(controller, "-scrollDelta * step", "the wheel's vertical direction must be inverted")
require(controller, "scene.arrow(armyCenter.add(delta)",
        "Alt+Ctrl must render the world-space facing arrow")
require(controller, "InputConstants.isKeyDown", "vertical movement must use physical key state")
require(controller, "RTSCameraKeyMappings.CAMERA_UP.setDown(false)",
        "released vertical keys must clear stale mapping state")
require(translate_packet, "RotateFormationPacket.markTranslated", "combined transforms must compose in packet order")
require(rotate_packet, "FormationRuntime.formationDestination", "combined rotation must use translated destinations")

require(overlay, "GLFW.GLFW_MOD_SHIFT", "unit cards need Shift range selection")
require(overlay, "cardSelectionAnchor", "unit cards need a stable plain-click anchor")
require(facade, "Select the inclusive interval in the full ordered card list, across pages.",
        "range selection must use the full ordered card list")
require(ui_ids, 'MAIN_COMMAND_BAR = "main.command_bar"', "command bar needs a stable semantic ID")
require(ui_ids, 'COND_EXHAUSTION = "cond.exhaustion"', "exhaustion bar needs a stable semantic ID")
require(ui_registry, "public static List<Element> snapshot()", "UI editor needs a public element snapshot")
require(overlay, "renderHoveredUnitStats(graphics, groups)", "hovered units need the regiment inspector")
require(overlay, "for (Capability capability : Capability.values())",
        "hover inspector must render all nine capabilities")
require(overlay, "CommanderUiRegistry.record(capability.uiId(), groupId",
        "capability bars must expose their semantic stat IDs")
require(overlay, "RTSCameraController.commanderMostRecentSelectedGroup()",
        "the stat inspector must remain on the most recently selected group after hover ends")
require(controller, "repairMostRecentSelection(groupId)",
        "selection paths must remember the most recently selected group")
require(facade, "commanderPreferSelectedGroup(clicked)",
        "Shift range selection must give the clicked group inspector precedence")
require(ui_ids, 'HOVER_STATS_PANEL = "hover.stats_panel"', "hover inspector needs a stable panel ID")
require(runtime_registry, "record LoadedSnapshot", "runtime managers need a shared per-tick recruit snapshot")
require(runtime_registry, "cached.gameTime == gameTime && cached.rosterRevision == revision",
        "same-tick recruit scans must reuse their immutable snapshot")
require(formation, "final Vec3RingBuffer trail", "formation trails need constant-time eviction")
require(formation, "for (UUID id : state.orderedMemberIds)", "formation member order must be cached")
resolve_members = formation[formation.index("private static List<AbstractRecruitEntity> resolveMembers"):
                            formation.index("private static AbstractRecruitEntity resolve(")]
forbid(resolve_members, ".sort(", "formation members must not be sorted every tick")
require(battle, "Math.abs(existing.getAmount() - speedPenalty) <= 1.0E-6D",
        "fatigue modifiers must remain untouched when their effective value is unchanged")
require(mass, "Math.abs(existing.getAmount() - amount) < 1.0E-6D",
        "battlefield mass must remain untouched when its value is unchanged")
require(mass, "RTSModifierIds.LEGACY", "retired doctrine/fatigue-damage modifiers must be stripped on load")
require(battle, "LAST_POSITIONS.clear();", "battle runtime positions must clear at server stop")
require(rumble, "LAST_MOUNT_SAMPLE.keySet().removeIf", "stale mount samples must be pruned while running")
require(selection_groups, "key == GLFW.GLFW_KEY_BACKSPACE", "Backspace must unbind a direct group hotkey")
require(selection_groups, "BUNDLES.containsKey(bundleSlot)",
        "number hotkeys must only be blocked by an occupied bundle slot")
require(selection_groups, "!DIRECT_HOTKEYS.containsKey(keyForBundleSlot(candidate))",
        "bundle creation must skip numbers occupied by direct hotkeys")
require(face_mixin, "FormationService.rememberFacing", "native Face must persist its facing lock")
require(face_mixin, "@Shadow(remap = false) private UUID group;",
        "native Face packet fields must not use Minecraft remapping")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/NativeOrderFormationReleaseMixin.java"),
        "@Shadow(remap = false) private UUID group;",
        "native upkeep packet fields must not use Minecraft remapping")
require(formation, "CENTER_SPEED = 0.21D", "foot formation travel must be 1.5x faster")
require(formation, "FOOT_NAV_SPEED = 1.17D", "foot slot movement and rotation must be 1.5x faster")
require(movement, "REGULAR_INFANTRY_NAV_SPEED = 1.17D", "regular foot navigation must be 1.5x faster")
require(movement, "PLAYER_SPRINT_BLOCKS_PER_TICK = 0.2806D",
        "the formation anchor must match vanilla player sprint ground speed")
require(movement, "PLAYER_SPRINT_BLOCKS_PER_TICK / movement.getBaseValue()",
        "foot movement attributes must target measured player sprint displacement")
require(movement, "TroopStatService.encumbranceSpeedScale",
        "armor and inventory weight must still reduce the player sprint baseline")
require(steering, "isHastyActive(recruit.getGroup()) ? 1.0D : 0.78D",
        "hasty foot MoveControl must use the calibrated player-sprint pace")
require(movement, "SLOW_MARCH_CAVALRY_NAV_SPEED = 0.68D", "cavalry slow pace must remain unchanged")
require(movement, "REGULAR_CAVALRY_MOUNT_MULTIPLIER = 0.25D",
        "ordinary formation cavalry must cap its temporary attribute boost at 1.25x")
require(movement, "MAX_CAVALRY_MOUNT_ATTRIBUTE_BONUS = 0.25D",
        "run and charge composition must not turn a recruited horse into a permanent super-horse")
require(movement, "living.getFirstPassenger() == recruit",
        "formation cavalry speed modifiers must require the recruit to be the active mounted rider")
require(movement, "GROUP_ACCELERATION_PER_TICK = 0.015D",
        "formation pace changes need a bounded shared acceleration")
require(movement, "replacement.currentStep = previous.currentStep",
        "Walk-to-Run must carry the current anchor speed across mode replacement")
require(movement, "ChargeManager.speedFactor(recruit)",
        "mounted charges accelerate only from measured charge momentum")
charge_manager = source("src/main/java/ee/lastpagans/recruitsrtscamera/battle/ChargeManager.java")
require(tactical, "ChargeManager.applyFootSpeed(recruit)",
        "foot charge acceleration must come from the charge owner")
require(charge_manager, "runtime.session.phase() != ChargeSession.Phase.ACCELERATING) return 1.0D",
        "charge speed must apply only while accelerating, never after contact")
require(charge_manager, "TacticalCombatManager.rearImpact(attacker, victim) || sideImpact(attacker, victim)",
        "flank and rear contacts must count as unbraced for every charge")
require(charge_manager, "ChargeContactEpisode",
        "charge shock must aggregate one bounded contact episode per defending regiment")
forbid(charge_manager, "claimShock", "first-contact charge shock claims were replaced by contact episodes")
require(attack, "FormationRuntime.retargetFormationImmediately",
        "attack approaches must replace an obsolete route while preserving formation slots")
require(attack, "frontageEligible(state.sourceGroupId, attackers)",
        "infantry contact must use combat frontage instead of a blanket formation release")
require(mode_packet, "FormationStateSyncPacket.forPlayer(sender)",
        "entering RTS mode must restore saved loose-spacing state")
require(attack_packet, "ChargeManager.start(", "charge orders must open a charge session")
require(attack_packet, "RegimentOrderRegistry.request(", "attack orders must pass the single order authority")
require(animation_hints, 'MOVEMENT_KEY = "RecruitsRTSMovementState"',
        "animation integrations need a stable semantic movement-state key")
require(animation_hints, "public enum MovementState { IDLE, WALKING, RUNNING }",
        "animation integrations need explicit walking and running states")
require(animation_hints, "IDLE_HYSTERESIS_TICKS = 6",
        "one-tick movement handoffs must not reset locomotion animations")
require(animation_hints, "synchronizeSprintState(recruit, next)",
        "RTS run intent must reach sprint-based SPA animation controllers")
require(slots, "case CAVALRY_WEDGE -> addCavalryWedge", "wedge needs dedicated filled geometry")
require(slots, "1.7D * (spacing <= 1.10D ? 1.30D : 1.0D)",
        "normal mounted geometry must be 1.3x wider without widening loose spacing twice")
require(formation_service, "previous.spacing() > 1.10D", "frontage dragging must preserve loose spacing")
require(overlay, "RTSCommandFacade.setFormation(current == special", "the specialized command must toggle its active state")
require(overlay, "? FormationKind.SQUARE", "a second wedge click must restore the default square")
require(formation_service, "if (active != null && active.specialized())",
        "frontage dragging must recognize an active specialized formation (wedge, spear hedge)")
require(formation_service, "groupId, destination, active,",
        "frontage dragging must position a specialized formation without replacing its geometry")
require(controller, "current != null && current.specialized() ? current : FormationKind.LINE",
        "frontage positioning must retain the specialized highlight after Commander menus close")
require(overlay, "RTSCommandFacade.commonSelectedFormationKind() == special",
        "the specialized button must derive its highlight from persistent selected-formation state")
require(formation_service, "FormationSlotMath.bestRanksForWidth(",
        "server frontage must fit ranks using production mounted spacing")
require(controller, "FormationSlotMath.create(",
        "frontage preview must use the same production slot generator as the server")
require(controller, "boolean wedge = localKind != null && localKind.specialized();",
        "frontage preview must retain active specialized geometry")
require(controller, "FormationSlotMath.bestRanksForWidth(",
        "frontage preview must mirror mounted production rank fitting")
require(spa, 'Class.forName("com.lastpagans.recruitsspa.RecruitsAnimationsApi")',
        "SPA mounted triumph must resolve the published API package")
for method in ("playMountedTriumph", "canPlayMountedTriumph", "isMountedTriumphActive",
               "mountedTriumphDurationTicks"):
    require(spa, method, "SPA mounted triumph bridge is incomplete: " + method)
require(triumph, "averageMorale <= MIN_MORALE_EXCLUSIVE", "mounted triumph requires morale above 35")
require(triumph, "OPPORTUNITY_CHANCE = 0.50F", "mounted triumph needs the further increased occasional rate")
require(triumph, "recruit.getMainHandItem().isEmpty()", "mounted triumph must preflight its hand item")
require(rumble, "sample.riders * 2 <= sample.totalMembers", "triumph must only sample cavalry formations")
require(rumble, "charging || running || wedge", "triumph eligibility must include charge, run and wedge")
require(steering, "private static boolean steerMounted(",
        "mounted open-ground movement needs one continuous velocity controller")
require(steering, "setWantedPosition(mover.getX(), mover.getY(), mover.getZ(), 0.0D)",
        "mounted steering must neutralize MoveControl's competing yaw target")
require(mounted_motion, "currentX * 0.30D + requestedX * 0.70D",
        "mounted velocity changes must be damped across ticks")
require(steering, "TacticalPathfinder.canSteerDirect(level, mover, probe, supportedDescent)",
        "direct mounted velocity must retain terrain and hole safety checks")
forbid(formation_packet, "OrderRelayCompat",
        "wedge, square and every other formation use the one RTS formation controller")
require(formation, "mover != recruit && (travelling || !arrived)",
        "mounted bodies must retain the route tangent through slow arrival cohesion")
require(formation, "return 1.0D + 0.22D * Math.min(1.0D, (slotDistance - 1.25D) / 6.0D);",
        "mounted laggards need bounded catch-up instead of teleport-like surges")
require(formation, "cohesionDistance = mountedMember ? 1.25D : 1.55D",
        "mounted cohesion must tolerate ordinary horse jitter")
require(formation, "double localRadius = mountedMember ? 14.0D : 2.75D;",
        "a mounted laggard rejoins directly over a proven-clear line instead of chasing stale paths")
require(formation, "if (slotError > cohesionDistance * cohesionDistance) laggards++",
        "terrain elevation differences must not count as formation insubordination")
require(formation, "elevations.get((elevations.size() - 1) / 2)",
        "new routes must start on an occupied median elevation rather than averaged air")
require(formation, "(frontage || !TacticalCombatManager.ownsControlledTarget(recruit))",
        "formation members must reject unmanaged targets while retaining leased Fire At Will targets")
require(cavalry_combat, "MOUNT_HEALTH_BONUS = 0.75D", "managed recruited mounts need extra health")
require(rumble, "riders * speed * emphasis / 15.0D", "rumble gain must use the reduced riders x speed scale")
require(rumble, "(wedge ? 1.15D : 1.0D) * (charging ? 1.15D : 1.0D)",
        "wedge and charge sound emphasis must stack")
require(rumble, "SAMPLE_TICKS = 5", "rumble sampling must avoid an every-tick server scan")
require(rumble, "new CavalryRumblePacket(groupId, false", "stopped groups need an explicit client stop")
require(rumble_client, "FADE_IN_STEP = 1.0F / 120.0F", "rumble needs a very slow fade in")
require(rumble_client, "FADE_OUT_STEP = 1.0F / 120.0F", "rumble needs a very slow fade out")
require(rumble_client, "looping = true", "rumble must be a controllable loop, not fire-and-forget audio")
require(rumble_client, "public boolean canStartSilent()", "a zero-gain fade-in must not be culled at startup")
require(rumble_client, "CAVALRY_RUMBLE_DISTANT", "distance filtering needs a separately filtered audio layer")
require(rumble_client, "smoothStep(FILTER_START, FILTER_END, distance)",
        "the low-pass layer must crossfade gradually with listener distance")
require(rumble_client, "FILTER_START = 8.0D", "close rumble must retain its bright positional layer")
require(rumble_client, "FILTER_END = 34.0D", "thirty-to-forty block rumble must be almost entirely bass")
require(rumble_client, "CLOSE_GAIN = 1.50F", "close cavalry rumble needs the requested gain boost")
require(rumble_client, "gain * CLOSE_GAIN * (1.0F - filterMix)",
        "the gain boost must apply only to the close clear layer")
require(rumble_client, "distant.update(targetPosition, gain * filterMix, targetPitch)",
        "the distant low-pass layer must retain its existing gain curve")
require(icy_horse_sounds, "NEIGH_CHANCE = 0.075F", "running horse neighs must remain rare")
require(icy_horse_sounds, "SNORT_CHANCE = 0.35F", "running horse snorts must be more frequent")
require(icy_horse_sounds, "info.getModId() + \" \" + info.getDisplayName()",
        "Icy integration must discover optional mod namespaces without a hard dependency")
require(icy_horse_sounds, "path.contains(\"neigh\") || path.contains(\"whinny\")",
        "Icy integration must discover both common neigh registry names")
require(icy_horse_sounds, "level.playSound(null, horse.getX(), horse.getY(), horse.getZ()",
        "horse vocalizations must be positional at an individual mount")
require(rumble, "IcyHorseSoundsCompat.maybePlay", "moving cavalry sampling must drive optional vocals")
require(mount_push, "RTSMountControlRegistry.controls(self) || RTSMountControlRegistry.controls(other)",
        "controlled mounts must not receive alternating entity shove impulses")
require(mount_push, "callback.cancel();", "RTS mount entity pushes must be cancelled at their source")
require(mount_control, "CLAIMS.merge(mount.getUUID(), 1, Integer::sum)",
        "formation-to-combat mount handoffs need reference-counted collision ownership")
require(formation, "RTSMountControlRegistry.claim(mount)", "formation movement must claim mount collision control")
require(cavalry, "RTSMountControlRegistry.claim(mount)", "combat passes must claim mount collision control")
require(scheduler, "SERVER_TICK_WORK_BUDGET_NANOS = 8_000_000L",
        "recovery paths need an aggregate tick-time guard during initial cohesion")
require(overlay, "COMMAND_CAVALRY_WEDGE", "cavalry wedge needs a stable command-bar element")
require(overlay, "bodyguardFollow, cavalryWedge", "cavalry wedge must be the right-most command")
for stat_id in ("melee_skill", "melee_defence", "protection", "charge_bonus", "missile_skill",
                "discipline", "resolve", "endurance", "mobility"):
    require(stats, '"' + stat_id + '"', "all nine capabilities must have stable IDs")
require(stats, "public String description()", "capabilities must expose their documented meaning")
require(stats, "public static Capability fromId", "future editors need stable capability lookup by semantic ID")
for removed in ("DAMAGE(", "RATE_OF_FIRE", "AMMUNITION(", "SPEED(", "MORALE(", "FATIGUE("):
    forbid(stats, removed, "removed stat " + removed + " must not return as a capability")
require(overlay, "capabilityTooltip", "the inspector must explain capability contributions")
require(overlay, "capability.maximum()", "capability bars must respect per-capability display ranges")
require(capability_math, "public static Map<Capability, CapabilityValue> evaluate",
        "one capability pipeline must produce every soldier rating")
require(stat_service, "for (int slot = 0; slot < inventory.getContainerSize(); slot++)",
        "encumbrance must include equipped items and every recruit cargo slot")
require(stat_service, "count * 0.04D", "ordinary ammunition must remain light per projectile")
require(stat_service, "getSaturationModifier() * 2.0D",
        "food encumbrance must include actual saturation as well as nutrition")
require(stat_service, "ENCUMBRANCE_RANGED_CAPACITY", "ranged troops need their lower carrying capacity")
require(stat_service, '"RTS inventory encumbrance"', "overload must apply a dedicated movement modifier")
require(stat_service, "fatigueGainMultiplier", "carried load must increase fatigue growth")
require(stat_service, "fatigueRecoveryMultiplier", "carried load must slow fatigue recovery")
require(food_carry, "MAX_FOOD_PIECES = 38", "recruits must have the requested 38-piece food ceiling")
require(food_carry, "recruit.spawnAtLocation(dropped",
        "food beyond the carry ceiling must be returned to the world rather than deleted")
require(stat_service, "LivingAttackEvent", "melee skill and defence must resolve real melee hit chances")
require(stat_service, "projectile.setDeltaMovement", "accuracy must affect real recruit projectiles")
require(stat_service, "FOOT_REFERENCE_SPEED = 0.30D", "Mobility 100 must equal native recruit foot speed")
require(stat_service, "CapabilityMath.evaluate(", "soldier capabilities must come from the single pipeline")
forbid(stat_service, "getXpLevel()", "XP must not feed capabilities directly after migration")
require(stat_service, "TroopEquipmentCompat.equippedCombatWeapon(recruit)",
        "live stats must follow weapons parked in a recruit's offhand")
require(equipment_compat, '"musketmod"', "Musket Mod must have direct optional integration")
require(equipment_compat, '"magistuarmory", "slavicarmory", "darkagesarmory", "magistuarmoryaddon", "antiquelegacy"',
        "all supplied Epic Knights modules must share direct equipment integration")
for method in ("bayonetDamage", "bulletStdDev", "getLoadingDuration", "getWeight"):
    require(equipment_compat, '"' + method + '"', "equipment integration must read live " + method)
require(equipment_compat, "MethodHandles.privateLookupIn(type, MethodHandles.lookup())",
        "equipment weight discovery must avoid reflection that resolves client-only renderer signatures")
require(equipment_compat, 'findVirtual(type, "getWeight", MethodType.methodType(float.class))',
        "Epic Knights weight integration must link only its exact server-safe primitive signature")
require(equipment_compat, "catch (Throwable ignored)",
        "optional equipment invocation failures must fall back instead of crashing the server")
require(equipment_compat, "RuntimeException | LinkageError ignored",
        "foreign reflection and linkage failures must be contained during discovery")
require(stat_service, "if (Double.isFinite(integratedWeight)) return count * integratedWeight;",
        "failed optional weight lookup must retain the normal equipment-weight fallback")
require(equipment_compat, "isMusketGun(off)", "Musket Rest offhand parking must remain visible to stats")
for mod_id in ("musketmod", "magistuarmory", "slavicarmory", "darkagesarmory",
               "magistuarmoryaddon", "antiquelegacy"):
    require(source("src/main/resources/META-INF/mods.toml"), 'modId="' + mod_id + '"',
            "supplied equipment integration needs optional load ordering for " + mod_id)
require(cavalry_combat, "ChargeManager.resolveContact(", "cavalry contacts must resolve through the charge owner")
forbid(cavalry_combat, "* 1.35F", "the flat cavalry melee edge was removed")
forbid(tactical, "onChargeDamage", "the duplicate foot charge damage path was removed")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/network/BattleStateSyncPacket.java"),
        "for (Capability capability : Capability.values())",
        "all nine capabilities must synchronize to Commander")
require(overlay, "battle.capabilities().get(capability)", "the inspector must use synchronized real capabilities")
require(overlay, "battle.carriedWeight()", "the inspector must expose carried weight and capacity")
require(overlay, "battle.foodPerMan()", "the inspector must expose food per man")
require(overlay, "encumbrance.label()", "the inspector must show the encumbrance state")
require(spatial_index, "RecruitRuntimeRegistry.loaded(level)",
        "stage four needs one shared position-correct spatial snapshot per level tick")
require(spatial_index, "public static List<AbstractRecruitEntity> within",
        "stage four needs bounded recruit queries for impact and projectile corridors")
require(cavalry_combat, "RecruitSpatialIndex.within", "cavalry impact scans must use the shared grid")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/ProjectileAwarenessManager.java"),
        "RecruitSpatialIndex.within", "projectile corridors must use the shared grid")
require(battle, "FATIGUE_GAIN_SCALE = 1.0D / 2.3D", "battle fatigue growth must be 2.3x slower")
morale_math = source("src/main/java/ee/lastpagans/recruitsrtscamera/regiment/MoraleMath.java")
require(morale_math, "WAVER_ENTER = 45.0F", "wavering begins below 45")
require(morale_math, "WAVER_EXIT = 55.0F", "wavering ends above 55 (hysteresis)")
require(morale_math, "ROUT = 20.0F", "ordinary rout threshold is 20")
require(morale_math, "ROUT_TRAPPED_MISSILE = 30.0F", "missile troops trapped in melee rout below 30")
require(morale_math, "RALLY_FLOOR = ROUT + 5.0F", "the rally floor is rout + 5; the old 36 floor is gone")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/regiment/MoraleShockService.java"), ".admit(key, rawShock, now)", "every morale shock must pass the shared ledger")
require(battle, "SHOCKS.submit(", "applyShock must go through the shock service")
require(battle, "TacticalCombatManager.ranged(recruit)",
        "archer melee vulnerability must use the actual tactical ranged classification")
require(battle, "import ee.lastpagans.recruitsrtscamera.combat.TacticalCombatManager;",
        "battle mechanics must import the tactical ranged classifier")
require(world_renderer, "RenderLevelStageEvent.Stage.AFTER_PARTICLES",
        "battlefield previews must render in world space")
require(world_renderer, "1.0D - Math.exp(-seconds * 7.5D)",
        "group marker anchors need frame-rate-independent smoothing")
require(world_renderer, "Math.sin(time + u0 * Math.PI * 2.2D)",
        "temporary cloth markers need smooth sine-wave animation")
require(world_renderer, '"textures/misc/betsy_ross_group_marker.png"',
        "the temporary 3D group marker must use the Betsy Ross texture")
require(render_scene, "List<RouteRibbon> routes", "the unified scene must own route ribbons")
forbid(render_scene, "FormationFootprint", "transparent formation polygon estimation must remain removed")
forbid(controller, "scene.footprint", "formation previews must render slots without a transparent polygon")
forbid(controller, "scene.route(List.of(start, end)", "frontage planning must not render the long centre bar")
require(controller, "TACTICAL_ROUTE_COLOR = 0xD8FFD36A", "tactical previews must use original yellow")
require(world_renderer, "view.anchorY() + 6.4D", "the cloth flag must be raised four blocks")
require(overlay, "worldY + 6.4D", "raised flag selection must follow the rendered cloth")
forbid(world_renderer, "drawFlagPole", "temporary Betsy Ross markers must render as cloth only")
forbid(world_renderer, "verticalBox", "temporary markers must not synthesize a pole model")
require(render_scene, "float flowSpeed", "animated route ribbons must carry movement speed")
require(world_renderer, "0.075D * route.flowSpeed()",
        "route chevron animation must scale with formation movement pace")
require(controller, "previewFlowSpeed(groupId)", "planned routes must use their group's walk/run state")
require(mounted_motion, "currentSpeed > retainedLimit",
        "mounted damping must reject exceptional incoming fling impulses")
require(mounted_motion, "Math.max(1.25D, formationSpeed + 0.75D)",
        "impulse protection must not clamp legitimate gallop momentum")
require(steering, "Math.min(distanceToSlot, Math.max(0.35D, requested.length() * 5.0D))",
        "mounted ledge probes must never overshoot the final slot")
require(steering, "position.y + (desired.y - position.y) * slotFraction",
        "mounted ledge probes must retain the grounded slot elevation")
require(steering, "canSteerDirect(level, mover, probe, supportedDescent)",
        "a verified one-block descent must survive the mounted inner safety probe")
require(pathfinder, "boolean allowOrdinaryDescent",
        "direct terrain checks need an explicit supported-descent continuation")
require(formation, "supportedRouteSeed(sender.serverLevel(), units, old.center)",
        "replacement orders must ground the live anchor instead of combining unrelated XYZ averages")
require(formation, "TacticalPathfinder.nearestFormationStandable(level, representative, candidate)",
        "replacement route seeds must not fall through an averaged centre into a cave")
require(formation, "state.cohesionScale = old.cohesionScale",
        "replacement orders must preserve their current eased formation pace")
require(formation_service, "FormationRuntime.retargetFormation(groupId, destination)",
        "ordinary replacement moves must keep live slots and member controllers")
require(formation, "invalidateRoutes(state, true);",
        "replacement routes must retain safe momentum while planning")
require(formation, "faceNearbyTarget = !travelling && TacticalCombatManager.ownsControlledTarget(recruit)",
        "stationary formations must turn into explicit melee and leased ranged targets")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/network/TranslateGroupsPacket.java"),
        "RTSMovementBoostManager.registerHastyMove", "Alt-drag translation must default to run")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/network/FrontageGroupsPacket.java"),
        "RTSMovementBoostManager.registerHastyMove", "frontage movement must default to run")
forbid(controller, "drawWorldPathSegment(", "battlefield routes must not fall back to pixel-stamped HUD lines")
forbid(controller, "drawYellowWorldPoint(", "formation slots must not fall back to fixed HUD squares")
require(controller, "ORDER_RADIUS = 288.0D", "temporary client order reach must be tripled")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/network/MoveGroupsPacket.java"),
        "MAX_TARGET_DISTANCE = 336.0D", "server move-order reach must be tripled")

forbid(client_battle, "commanderDropRoutedGroups",
        "routing must not collapse Commander selection or close its command UI")
forbid(facade, "battle.moraleState() >= 2",
        "routed formations must remain visible as status-bearing Commander cards")
forbid(battle, "REAR_SHOCK_COOLDOWN",
        "ordinary rear contact must not repeatedly drain the entire group's morale")
forbid(battle, "ARCHER_MELEE_MORALE_LOSS_PER_SAMPLE",
        "merely having a nearby melee target must not passively drain archer morale")
require(routing, "removeNativeGroupIfRoutFinished",
        "native group deletion must wait until the visible rout has actually finished")
forbid(client_battle, "routed.forEach(GROUPS::putIfAbsent)",
       "authoritative routing snapshots must not leave stale cards after despawn")

require(group_flag_command, 'Commands.literal("setflag")', "group flags need the requested setflag command")
require(group_flag_command, "StringArgumentType.greedyString()",
        "setflag must accept readable group names, including names containing spaces")
require(group_flag_command, "map(RecruitsGroup::getName)",
        "setflag completion must suggest visible group names instead of UUIDs")
require(group_flag_command, "player.getUUID().equals(group.getPlayerUUID())",
        "setflag must only open for a group owned by the command sender")
require(group_flag_screen, "ClientPaintingManager.getPaintings()",
        "the group flag browser must use Immersive Paintings' synchronized library")
require(group_flag_screen, "new SetGroupFlagPacket(",
        "choosing a painting must send the group selection to server authority")
require(group_flag_screen, "extends ImmersivePaintingScreen",
        "group flags must use Immersive Paintings' real editor rather than a substitute grid")
require(group_flag_screen, 'getDeclaredField("entity")',
        "the real editor proxy must use the verified 0.6.13 entity field")
require(group_flag_screen, "ENTITY_FIELD.set(this, proxy)",
        "the private proxy must be installed without transforming Immersive Paintings")
forbid(source("src/main/resources/recruits_rts_camera.mixins.json"), "ImmersivePaintingScreenMixin",
       "optional Immersive Paintings must never be transformed during client startup")
forbid(group_flag_screen, "COLUMNS", "the removed homemade painting grid must not return")
require(group_flag_data, 'DATA_NAME = "recruits_rts_camera_group_flags"',
        "group painting selections must persist across world reloads")
require(group_flag_sync, "RTSGroupFlagSavedData.get(player.serverLevel()).snapshot()",
        "clients must receive persisted group flags when RTS mode starts")
require(group_flag_set, "sender.getUUID().equals(group.getPlayerUUID())",
        "the server must reject painting changes for foreign groups")
require(world_renderer, "GroupFlagClientState.texture(view.groupId())",
        "the waving group flag must resolve its selected painting texture")
require(group_flag_client, '!ModList.get().isLoaded("immersive_paintings")',
        "Immersive Paintings must remain an optional integration")
require(cavalry_combat, "MAX_MOUNTED_SPEED_MULTIPLIER = 1.25D",
        "native cavalry combat must cap the horse speed modifier at 1.25x")
require(cavalry_combat, "mount.getFirstPassenger() == recruit",
        "mount bonuses must only exist while the recruit actually occupies the horse")
visibility = source("src/main/java/ee/lastpagans/recruitsrtscamera/server/RTSVision.java")
visibility_sync = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/EnemyVisibilitySyncPacket.java")
client_visibility = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/ClientEnemyVisibilityState.java")
require(visibility, "ClipContext.Block.COLLIDER", "terrain must occlude hostile formation sight")
require(visibility, "BlockTags.LEAVES", "dense brush must conceal hostile formations")
require(visibility, "BRUSH_REVEAL_RADIUS", "brush concealment must break at close identification range")
require(visibility, "MAX_VISIBILITY_CACHE_ENTRIES = 8_192",
        "visibility pair caching must remain hard-bounded on large servers")
forbid(source("src/main/java/ee/lastpagans/recruitsrtscamera/network/StrategicFirePacket.java"),
        "RTSVision.", "concealment must never refuse a bombardment order")
forbid(attack_packet, "RTSVision.", "concealment must never refuse an attack order")
forbid(source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/RTSGroupAttackManager.java"),
        "RTSVision.", "concealment must never cancel or filter an attack")
forbid(visibility, "withinVision(", "distance radii must not hide formations on an open plain")
forbid(server_config, "FOG_PLAYER_VISION_RADIUS", "distance-based player vision must remain removed")
forbid(server_config, "FOG_RECRUIT_VISION_RADIUS", "distance-based formation vision must remain removed")
pathfinder = source("src/main/java/ee/lastpagans/recruitsrtscamera/navigation/TacticalPathfinder.java")
require(pathfinder, "finishDirect()", "a clear straight line must be returned as the route on open ground")
require(pathfinder, "STEP_SLICE", "wide mounts must not be blocked by a one-block riser beside them")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/RecruitEatGoalMixin.java"),
        "BattleMechanicsManager.inDanger(recruit)", "recruits must not stop to eat in battle")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/RecruitDeathPoofMixin.java"),
        "DEATH_POOF_EVENT = 60", "recruit deaths must not emit the vanilla white poof")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/effects/BlackPowderSmokeManager.java"), "com.deathmagneticlover16.boomstick.MusketBall", "Ye Olde Boomstick shots must receive RTS smoke")
forbid(server_config, "HIDDENNESS_BLOCK_TARGETING",
        "the concealed-target order restriction was removed; visibility only fades enemies")
require(visibility_sync, "Map<UUID, Boolean>", "the server must synchronize per-formation visibility")
require(client_visibility, "FADE_OUT_PER_TICK", "lost contacts must fade instead of popping out")
forbid(overlay, "ClientEnemyVisibilityState.targetable", "concealment must not make an enemy banner unclickable")
require(controller, "commanderAttackEntity(pressedTarget.getId());",
        "battlefield attacks must commit on mouse press")
require(controller, "draggingFrontage = false;\n                        frontageStartGround = null;",
        "a combat press must terminate its terrain gesture before release")
require(controller, "ATTACK_SCREEN_ASSIST_PX = 18.0D",
        "projected attack targets need a forgiving RTS-sized screen hit area")
require(controller, "ScreenProjection.assistedBodyDistanceSquared(",
        "projected attack assistance must not expand into a screen-wide terrain-click blocker")
require(controller, "draggingFrontage = true;\n                    frontageStartX",
        "every ordinary right press must retain terrain movement/frontage gesture state")
require(attack_packet, "clickedTarget.isAttackable() && !recruit.isAlliedTo(clickedTarget)",
        "explicit attack packets must not depend on passive recruit target acquisition")
require(attack_packet, "RTSGroupAttackManager.prepareAttackOrder(entry.getKey(), entry.getValue())",
        "attack orders must clear every previous formation movement owner")
forbid(attack, "attacker.canAttack(target)",
       "persistent Commander attacks must not expire because passive AI is formation-locked")
require(attack, "explicitRanged(recruit)",
        "explicit ranged orders must classify archers before attack approach planning")
require(attack, "rangedFormationAssignments",
        "archers must distribute targets through enemy formation depth")
require(ballistic_arc, "0.5D * Math.max(0.0D, gravity) * flightTicks",
        "formation arrows must receive a gravity-aware ballistic arc")
require(ranged_arc, "target.getY(0.68D)",
        "each arrow must solve against its assigned target's body")
require(tactical, "RangedProjectileArc.apply(arrow, shooter, assignedTarget(shooter))",
        "spawned formation arrows must consume the distributed target lock")
require(attack, "MOVE_REPLACEMENT_GUARD_TICKS = 16",
        "combat orders need an 0.8-second server-side movement replacement guard")
for packet_path in ("MoveGroupsPacket.java", "SlowMoveGroupsPacket.java", "HastyMoveGroupsPacket.java",
                    "FrontageGroupsPacket.java", "CustomFormationPacket.java", "RouteGroupsPacket.java",
                    "TranslateGroupsPacket.java"):
    require(source("src/main/java/ee/lastpagans/recruitsrtscamera/network/" + packet_path),
            "rejectMoveDuringCombatGrace", "movement packet must honor combat grace: " + packet_path)
require(cavalry, "MELEE_REPOSITION_SPEED = 0.68D",
        "engaged cavalry may reposition only at a restrained melee pace")
require(cavalry, "nextMeleeReposition = now + 16L",
        "engaged cavalry must not recompute a frantic orbit every tick")
forbid(cavalry, "rider.canAttack(target)",
       "formation target-acquisition gates must not deactivate engaged cavalry")
require(controller, "public static List<FogVisionSource> fogVisionSources() {\n        return List.of();",
        "visual distance-fog boundaries must remain removed")
forbid(ui_ids, "COMMAND_AGGRESSION", "the neutral/aggressive troop-state button must remain removed")
forbid(overlay, "layout.aggressionButton()", "the troop-state button must not retain a hidden hitbox")
require(ui_ids, 'SETTINGS_UNIT_STATISTICS = "settings.unit_statistics"',
        "the Unit Statistics setting needs a stable editor-facing semantic id")
require(overlay, "if (!unitStatisticsVisible()) return;",
        "the Unit Statistics setting must control the live statistics panel")
require(cavalry_combat, "equippedMeleeDamage", "cavalry impact must include its equipped weapon")
require(cavalry_combat, "state.lastSpeed", "cavalry impact must scale from measured travel speed")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/regiment/ChargeSession.java"), "genuineAdvance", "charge momentum must come only from a measured genuine advance")
require(stat_service, "movementPenalty /= 1.75D", "mounted carried weight impact must be 1.75x lower")
require(network, 'PROTOCOL = "rts-camera-173"', "regiment subtypes and their sync packets require protocol 173")
require(pathfinder, "supportedRiseAhead", "mounted movement needs an early collision-backed rise probe")
require(steering, "Math.max(current.y, 0.52D)",
        "local mounted steering must actively lift over a verified one-block rise")
require(formation, "Math.max(motion.y, 0.52D)",
        "obstacle-aware member routes must actively lift mounts over verified rises")
require(lance_compat, 'getMethod("setRaised", LivingEntity.class, boolean.class)',
        "Epic Knights lance integration must use the real public pose API")
require(cavalry, "distanceSq <= 6.0D * 6.0D",
        "lances must lower only on the final charge approach")
require(lance_sync, "EpicKnightsLanceCompat.setRaised", "lance poses must synchronize to clients")
smoke = source("src/main/java/ee/lastpagans/recruitsrtscamera/effects/BlackPowderSmokeManager.java")
musket_rest = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/MusketRestManager.java")
client_events = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/RTSCameraClientEvents.java")
require(pathfinder, "canyonDepth * canyonDepth * 12.0D",
        "level-endpoint routes must strongly prefer a safe rim detour over a canyon descent")
require(formation, "Math.max(0.68D, 1.0D - laggardShare * 0.55D)",
        "laggards must not reduce the main formation to a crawl")
require(formation, "return 1.0D + 0.25D * Math.min(1.0D, (slotDistance - 1.55D) / 6.5D);",
        "foot laggards need a bounded human catch-up pace")
require(formation, "agent.steeringTarget", "laggards must face their personal route tangent")
require(formation, "Vec3 pathGoal = desired;",
        "distant members must route to their actual grounded slots instead of the formation centre")
forbid(formation, "Vec3 recoveryGoal",
       "a persistent centre recovery target must not collapse outer ranks into a moshpit")
require(steering, "error.x * 0.22D", "final slot correction must be damped instead of magnetic")
require(stat_service, "nutrition * 0.055D + saturation * 0.045D",
        "food weight must scale from nutrition and actual saturation")
forbid(client_events, "FogOfWarWorldRenderer.render(event)",
       "the visual fog bank must be removed without disabling server visibility")
require(smoke, "SCALE = 0.85D", "absorbed black-powder smoke must use the requested smaller spread")
forbid(smoke, "BurntModParticleTypes", "removed third-party particle integration must not return")
require(smoke, "com.camdenscottc.colonialcannons.projectile.CannonballEntity",
        "absorbed smoke must retain Colonial Cannons projectile compatibility")
require(smoke, 'invokeBoolean(projectile, "isExplosive")',
        "Colonial Cannons explosive and solid impacts must remain distinct")
require(smoke, "MAX_CLOUDS = 256", "absorbed smoke must bound persistent cloud cost")
require(smoke, "MAX_PARTICLES_PER_SERVER_TICK = 480",
        "persistent smoke must have a global per-tick network budget")
require(smoke, "closest.density = Math.min(16, closest.density + 1)",
        "repeated musketry must accumulate battlefield-obscuring smoke density")
require(smoke, "cloud.particles + cloud.density / 4",
        "dense smoke must emit more fog than isolated shots")
require(smoke, "RTSParticles.BLACK_POWDER_FOG.get()",
        "absorbed firearm effects must use RTS-owned translucent fog")
require(smoke, "level.sendParticles(player, particle, true",
        "smoke must use long-distance delivery beyond simulation range")
require(smoke, "distanceSq <= 128.0D * 128.0D ? 0.46D",
        "long-distance smoke packets must use server-side count LOD")
require(smoke, "LivingWindCompat.windAt",
        "persistent smoke emitters must follow optional Living Wind readings")
require(smoke, "closest.age + life",
        "a refreshed discharge may emit only for one short incoming-puff window")
forbid(smoke, "20 * 75",
       "cannon muzzle emitters must not manufacture smoke for seventy-five seconds")
forbid(smoke, "20 * 30",
       "musket emitters must not manufacture smoke for thirty seconds")
require(smoke, "MUSKET_POWDER_FOG.get()",
        "musket puffs need an independently scalable particle type")
smoke_particle = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/BlackPowderFogParticle.java")
require(smoke_particle, "startingAlpha = 0.18F", "the first volleys must remain a partial haze")
require(smoke_particle, "shade = 0.86F", "black-powder smoke must use the requested white-grey color")
require(smoke_particle, "new Provider(sprites, 0.58F)",
        "musket smoke must be substantially smaller than cannon smoke")
require(smoke_particle, "Math.min(quality.spriteTier(), distanceTier)",
        "distant smoke must select a lower-resolution texture LOD")
client_config = source("src/main/java/ee/lastpagans/recruitsrtscamera/config/RTSClientConfig.java")
require(client_config, "BLACK_POWDER_SMOKE_RESOLUTION",
        "clients need configurable LOW through ULTRA smoke detail")
require(client_config, "ULTRA(3, 1.0F)", "ULTRA must retain the full original resolution tier")
require(overlay, "Smoke Detail: \" + RTSClientConfig.BLACK_POWDER_SMOKE_RESOLUTION",
        "Commander settings must expose the smoke detail selector")
require(ui_ids, 'SETTINGS_SMOKE_RESOLUTION = "settings.smoke_resolution"',
        "the smoke setting needs a stable UI-editor identifier")
living_wind = source("src/main/java/ee/lastpagans/recruitsrtscamera/compat/LivingWindCompat.java")
require(living_wind, 'getMethod("getAt", ServerLevel.class, BlockPos.class)',
        "Living Wind integration must use its public position-aware server API")
require(living_wind, "Class.forName", "Living Wind must remain an optional runtime integration")
require(source("src/main/resources/META-INF/mods.toml"), 'modId="livingwind"',
        "Living Wind must receive optional load ordering without becoming mandatory")
forbid(smoke, "CAMPFIRE_COSY_SMOKE",
       "black-powder fog must not regress to vanilla campfire puffs")
require(source("src/main/resources/META-INF/mods.toml"), 'modId="colonialcannons"',
        "Colonial Cannons must retain optional load ordering")
forbid(source("src/main/resources/META-INF/mods.toml"), 'modId="burnt"',
       "removed third-party particles must not retain load-order metadata")
require(musket_rest, "IDLE_TICKS = 20 * 5", "absorbed musket rest must park long guns after five quiet seconds")
require(musket_rest, "recruit.getShouldStrategicFire()", "strategic fire must restore the long gun to main hand")
forbid(source("src/main/resources/META-INF/mods.toml"), 'modId="musketrestposition"',
       "RTS must no longer depend on the absorbed musket-rest addon")
camera_shake = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CavalryCameraShakeClient.java")
morale_command = source("src/main/java/ee/lastpagans/recruitsrtscamera/server/MoraleItemCommand.java")
morale_data = source("src/main/java/ee/lastpagans/recruitsrtscamera/persistence/RTSMoraleItemSavedData.java")
morale_registry = source("src/main/java/ee/lastpagans/recruitsrtscamera/server/MoraleItemRegistry.java")
aura_renderer = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/AuraRadiusRenderer.java")
morale_sync = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/MoraleItemsSyncPacket.java")
require(camera_shake, "Math.expm1(sample.riders / 17.0D)",
        "cavalry camera shake must scale exponentially from a visible seventeen-rider baseline")
require(camera_shake, "MAX_DISTANCE = 96.0D", "cavalry shake must have bounded distance falloff")
require(camera_shake, "0.025D, 1.20D", "walking cavalry shake must remain barely perceptible")
require(formation, "horizontalSpeed * 0.992D",
        "members must coast instead of braking to a stop during asynchronous path planning")
require(formation, "slotVelocity.z * slotVelocity.z > 1.0E-6D",
        "slow walking slots must never be misclassified as stationary")
require(formation, "routeResumeIndex(agent.path.points(), mover.position())",
        "coasting members must resume ahead on a completed route instead of backtracking")
require(formation, "horizontalDistanceSq(lastProgressPosition, position) > 0.03D * 0.03D",
        "slow cavalry progress must not trigger periodic path-controller resets")
require(formation, "now - lastProgressAt >= 30L",
        "genuine stuck recovery needs a stable observation window")
require(movement, "horizontalDistance(slot, state.lastRecoverySlot) > 0.005D",
        "the recovery watchdog must recognize a slowly moving formation slot")
require(movement, "state.lastSlotDistance - distance > 0.01D",
        "the recovery watchdog must recognize ordinary walking progress")
forbid(movement,
       "NativeFormationController.requestRecovery(state.groupId, recruit.getUUID());\n        if (controlled instanceof Mob mob) mob.getNavigation().stop();",
       "route recovery must never force a full cavalry navigation stop")
require(client_events, "CavalryCameraShakeClient.apply(event)", "camera angle events must apply hoofbeat shake")
require(overlay, "drawTooltipText", "Commander tooltips need colored key-segment rendering")
require(overlay, "graphics.drawString(MC.font, key, drawX, y, GOLD",
        "every angle-bracketed key segment must render yellow")
require(morale_command, 'Commands.literal("recruitsmoraleitem")', "operators need live morale-item commands")
require(morale_command, "source.hasPermission(2)", "live morale-item changes must be operator-only")
require(morale_command, "StringArgumentType.greedyString()",
        "morale-item commands must accept namespace:item resource locations")
require(morale_data, 'DATA_NAME = "recruits_rts_camera_morale_items"',
        "runtime morale items must persist with the world")
require(morale_registry, "stack.is(RTSTags.MORALE_ITEMS)",
        "runtime morale items must extend rather than replace datapack standards")
require(aura_renderer, "TRIANGLE_FAN", "hovered morale auras need a translucent filled blue circle")
require(aura_renderer, "MOTION_BLOCKING_NO_LEAVES", "morale auras must follow terrain instead of being buried")
require(controller, "hoveredAuraEntity instanceof CommanderEntity",
        "hovered officers must expose their command range")
require(controller, "MC.player.getUUID().equals(commander.getOwnerUUID())",
        "Commander hover ownership must use synchronized UUIDs, not client entity identity")
require(controller,
        "capturedShowOrdersDown || RTSCameraKeyMappings.SHOW_PLANNED_ORDERS.isDown()",
        "aura radii must only appear while Space is held")
require(morale_sync, "RTSMoraleItemSavedData", "runtime standards must synchronize for client aura detection")
require(client_events, "ClientMoraleItemState.clear()", "runtime morale-item client state must clear on logout")
volley = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/FormationVolleyManager.java")
bow_volley = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/BowVolleyMixin.java")
crossbow_volley = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/CrossbowVolleyMixin.java")
nomad_volley = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/NomadVolleyMixin.java")
card_order = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/UnitCardOrder.java")
if (ROOT / "src/main/java/ee/lastpagans/recruitsrtscamera/movement/TroopRoadErosionManager.java").exists():
    raise AssertionError("troop road erosion runtime must remain removed")
forbid(server_config, "TROOP_ROAD_EROSION", "troop road erosion config must remain removed")
forbid(server_config, "footfallsToPath", "troop road footfall config must remain removed")
require(volley, "nextBowRelease", "bow formations need one shared release and reload clock")
require(volley, "now > state.nextBowRelease",
        "one Bowman must not advance the release window before the rest of the formation reads it")
require(volley, "crossbowReady.size() >= expected", "loaded crossbows must wait for formation readiness")
require(volley, "javelinRelease", "javelin formations need one shared release tick")
require(volley, "MAX_GROUP_CLOCKS = 1_024", "long battles must hard-bound formation volley clocks")
require(volley, "lastCleanupAt != now",
        "volley clock expiry must not scan the whole cache once per soldier")
require(bow_volley, "attackTime = synchronizedTime", "native Bowman timers must consume the formation volley clock")
require(crossbow_volley, "CrossbowItem.isCharged", "loaded Crossbowmen must be held for their volley")
require(nomad_volley, "FormationVolleyManager.bowAttackTime(nomad)",
        "mounted missile units must share their formation volley clock")
require(stat_service, "recruit instanceof BowmanEntity ? 0.22D : 2.75D",
        "Bowmen must carry many javelins while ordinary recruits overload after a few")
require(source("src/main/resources/data/recruits_rts_camera/tags/items/throwable_weapons.json"),
        '"darkagesarmory:steel_javelin"', "Epic Knights Dark Ages javelins must enter RTS throwing logic")
forbid(source("src/main/resources/data/recruits_rts_camera/tags/items/throwable_weapons.json"),
       'antiquelegacy:', "ordinary Epic Knights spears must not enter RTS throwing logic")
throwable = source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/ThrowableWeaponManager.java")
require(throwable, 'STEEL_JAVELIN.equals',
        "throwing must enforce the exact supported javelin even if tags are extended")
require(throwable, "GROUND_ORDERS", "strategic javelin fire needs a persistent ground-order cycle")
require(throwable, "new ThrownRecruitWeaponEntity(",
        "javelin release animations must spawn a real projectile")
require(throwable, "held.shrink(1)", "each real javelin launch must consume ammunition")
require(throwable, "PENDING.isEmpty() && GROUND_ORDERS.isEmpty()",
        "ground orders must keep ticking between synchronized javelin release windows")
require(strategic_packet, "ThrowableWeaponManager.designateStrategicFire(recruit, aim)",
        "F strategic fire must route equipped javelins through the real throw system")
ranged_javelin_mixin = source(
    "src/main/java/ee/lastpagans/recruitsrtscamera/mixin/RangedJavelinEquipmentMixin.java")
require(ranged_javelin_mixin, "ThrowableWeaponManager.isSupportedThrowable(stack)",
        "Bowman and Crossbowman main-hand slots must accept the supported javelin")
require(source("src/main/resources/recruits_rts_camera.mixins.json"),
        '"RangedJavelinEquipmentMixin"', "the ranged javelin equipment mixin must be registered")
require(bow_volley, "ThrowableWeaponManager.ownsThrowCycle(recruit)",
        "native Bowman bow ticks must not replace a real RTS javelin throw")
require(crossbow_volley, "ThrowableWeaponManager.ownsThrowCycle(crossBowman)",
        "native Crossbowman ticks must not replace a real RTS javelin throw")
require(overlay, "view.moraleState() >= 2", "routing cards must reject interaction and retain a white overlay")
require(overlay, "Math.sin(phase)", "wavering cards need a flashing translucent overlay")
require(overlay, "graphics.pose().scale(1.04F", "dragged cards must lift with smooth visual parallax")
require(card_order, "RTSClientConfig.UNIT_CARD_ORDER.set", "rearranged card order must persist")
for mapping in ("TOGGLE", "CLEAR", "MOVEMENT_PACE", "SELECTION_GROUP", "ROTATE", "ARMY_PRESET",
                "STRATEGIC_FIRE", "HOLD_FIRE", "FIRE_AT_WILL", "CEASE_FIRE", "ROUTE_MODE", "COMMIT_ROUTE",
                "RESET_ROUTE", "HALT", "CAMERA_UP", "CAMERA_DOWN", "SHOW_PLANNED_ORDERS"):
    require(keys, "event.register(" + mapping + ")", "every RTS hotkey must remain configurable: " + mapping)
require(strategic_fire, "BOMBARDMENT_RADIUS = 3.25D", "strategic fire needs one compact authoritative area radius")
require(strategic_fire, "BallisticArc.verticalWithDrag(",
        "strategic arrows must use drag-aware vertical pitch correction")
require(strategic_fire, "arrow.setDeltaMovement(current.x, vertical, current.z)",
        "strategic correction must preserve native horizontal shot distribution")
require(strategic_fire, "index == 0 ? center : diskPoint", "one strategic arrow must retain the cursor centre")
require(strategic_fire, "unit(first) * BOMBARDMENT_RADIUS",
        "strategic fire must use a center-weighted disk instead of a rim")
require(strategic_packet, "buffer.writeDouble(packet.target.x)",
        "strategic fire must transmit the exact sub-block cursor intersection")
require(strategic_packet, "StrategicFireManager.assignArea(",
        "strategic fire must assign its compact circular bombardment area")
require(strategic_packet, "TacticalCombatManager.clearAutomaticTarget(recruit)",
        "strategic fire must replace passive Fire At Will targeting")
require(controller, "MC.getWindow().getScreenWidth()",
        "cursor rays must use GLFW logical window width instead of framebuffer width")
require(controller, "recruitsRts$invokeGetFov(camera, MC.getFrameTime(), true)",
        "cursor rays must use the renderer's effective FOV at every camera angle")
forbid(controller, "MC.gameRenderer.getFov(",
       "Minecraft 1.20.1 keeps GameRenderer.getFov private")
game_renderer_access = source(
    "src/main/java/ee/lastpagans/recruitsrtscamera/mixin/GameRendererAccess.java")
require(game_renderer_access, '@Invoker("getFov")',
        "Minecraft 1.20.1 exposes effective FOV to RTS through a client mixin invoker")
require(source("src/main/resources/recruits_rts_camera.mixins.json"), '"GameRendererAccess"',
        "the effective-FOV invoker must be registered as a client-only mixin")
for packet_path in ("MoveGroupsPacket.java", "SlowMoveGroupsPacket.java", "HastyMoveGroupsPacket.java"):
    packet_source = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/" + packet_path)
    require(packet_source, "buffer.writeDouble(packet.target.x)",
            "movement packets must preserve exact sub-block cursor X: " + packet_path)
    require(packet_source, "new Vec3(packet.target.x, armySurface.getY(), packet.target.z)",
            "movement execution must preserve exact cursor X/Z: " + packet_path)
require(controller, "new ArrayList<>(SELECTED_GROUPS), target, exactTarget",
        "strategic fire must send the same exact point shown by the cursor marker")
forbid(strategic_packet, "settings.holdFire() ||", "Fire At Will off must not reject explicit strategic fire")
require(tactical, "s.holdFire() && !explicitFireOrder(recruit)",
        "Fire At Will off must still allow explicit ranged orders")
require(tactical, "nearestAutomaticTarget", "Fire At Will must prefer the closest valid ranged target")
require(tactical, "AUTOMATIC_TARGETS", "Fire At Will targets need a persistent passive lease")
require(tactical, "recruit.tickCount % 20", "Fire At Will must refresh targets once per second")
require(tactical, "ThrowableWeaponManager.tryThrow(recruit, passiveTarget)",
        "Fire At Will javelin carriers must enter the real synchronized projectile path")
targeting_rules = source(
    "src/main/java/ee/lastpagans/recruitsrtscamera/combat/RecruitTargetingRules.java")
require(targeting_rules, "RecruitsServerConfig.TargetBlackList.get()",
        "RTS acquisition must consume Recruits' configured target blacklist")
require(targeting_rules, "RecruitEvents.canAttack(recruit, target)",
        "passive acquisition must retain Recruits' native hostility rules")
require(attack, "!RecruitTargetingRules.isBlacklisted(target)",
        "explicit RTS attacks must not bypass Recruits' target blacklist")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/TacticalSettings.java"),
        "ShieldMode.NATIVE, true", "new groups must begin with Fire At Will disabled")
require(attack, "TacticalCombatManager.clearAutomaticTarget(recruit)",
        "direct attack orders must replace passive Fire At Will targeting")
require(formation, "TacticalCombatManager.ownsControlledTarget(recruit)",
        "formation discipline must retain passive Fire At Will targets")
require(movement, "TacticalCombatManager.clearAutomaticTarget(recruit)",
        "movement orders must clear passive ranged targets")
require(fire_packet, "case CEASE_FIRE", "Cease Fire must be a distinct server-authoritative command")
require(fire_packet, "ThrowableWeaponManager.cancel(recruit)", "Cease Fire must cancel prepared throws")
require(controller, "System.currentTimeMillis() + 1500L", "the red bombardment disk must flash for 1.5 seconds")
require(controller, "0xE8E53935", "the strategic-fire area marker must be red")
require(render_scene, "Builder circle", "the unified renderer must expose scaled area circles")
require(world_renderer, "onSurface(center.subtract(right)",
        "ground circles must resolve each corner onto snow and shallow collision surfaces")
require(visibility, "lastPruneBucket != bucket",
        "visibility expiry must not scan thousands of LOS pairs on every query")
require(controller, "public static List<FogVisionSource> fogVisionSources() {\n        return List.of();",
        "distance fog must remain removed")
forbid(ui_ids, "COMMAND_AGGRESSION", "the neutral/aggressive button must remain removed")
require(thrown_weapon, "entityData.define(EMBEDDED, false)",
        "javelins need a synchronized embedded state")
require(thrown_weapon, "public void addAdditionalSaveData(CompoundTag tag)",
        "ThrowableItemProjectile save override must preserve its public access")
require(thrown_weapon, "public void readAdditionalSaveData(CompoundTag tag)",
        "ThrowableItemProjectile load override must preserve its public access")
require(thrown_weapon, "EMBEDDED_LIFETIME_TICKS = 20 * 60",
        "embedded javelins need a bounded server lifetime")
require(thrown_weapon, "RTSSounds.JAVELIN_GROUND_HIT.get()",
        "terrain impacts must play the supplied javelin sound event")
require(thrown_weapon, "0.84F + random.nextFloat() * 0.32F",
        "javelin ground impacts need bounded pitch variation")
require(throw_manager, "THROW_WINDUP_TICKS = 14",
        "javelin projectiles must wait for the visible throw animation")
require(throw_manager, "THROW_COOLDOWN_TICKS = 70",
        "javelin formations need several seconds between volleys")
require(throw_manager, "horizontal * 0.18D",
        "javelins need a visible ballistic arc instead of flat direct fire")
require(volley, "JAVELIN_JOIN_TICKS = 6",
        "staggered recruit ticks must be able to join the same javelin volley")
require(throw_manager, "relocateOffhandJavelin",
        "supported javelins must be removed safely from the defensive hand")
require(shield_tactics, "stack.getItem() instanceof ShieldItem",
        "tactical shield selection must accept actual shields only")
require(shield_mixin, "instanceof ShieldItem",
        "native blocking must reject block-capable non-shield weapons")
require(projectile_awareness, "owner != null && recruit.isAlliedTo(owner)",
        "allied projectile impacts must not trigger shield panic")
require(formation, "shieldThreat != null && !shieldThreat.overhead()",
        "settled shield ranks must face incoming horizontal projectiles")
require(sounds, '"javelin_ground_hit"',
        "the supplied impact variants must be declared in sounds.json")
require(trotting_compat, 'MOD_ID = "trotting_wagons"',
        "Trotting Wagons integration must remain explicitly optional")
require(trotting_compat, "if (registered || modBus == null || !ModList.get().isLoaded(MOD_ID)) return;",
        "optional wagon registration must be inert without Trotting Wagons")
require(trotting_compat, "Class.forName(",
        "Trotting Wagons runtime classes must be resolved reflectively")
forbid(trotting_compat + trotting_combat + trotting_client,
       "import net.favouriteless", "soft compatibility must not directly link Trotting Wagons classes")
require(trotting_compat, 'ENTITY_PATH = "scythed_combat_wagon"',
        "the restored wagon needs a stable RTS-owned registry id")
require(trotting_compat, "BASE_SPEED = 0.23D", "the upstream combat wagon speed must be retained")
require(trotting_compat, "MAX_HEALTH = 80", "the upstream combat wagon health must be retained")
require(trotting_combat, "ScythedWagonMath.contactDamage(",
        "scythe damage must scale with the chariot's current speed")
require(trotting_math, "Math.min(3.0D, Math.abs(currentSpeed) / speedPerGear)",
        "scythe damage must retain all three speed levels without exceeding them")
require(trotting_combat, "Deliberately no owner, team or alliance test",
        "scythe friendly fire must remain intentional")
require(trotting_combat, "wagon.damageSources().generic()",
        "scythe contact must bypass Recruits' allied attacker-source rejection")
forbid(trotting_combat, "isAlliedTo", "scythed chariots must not silently gain ally immunity")
require(trotting_combat, "previousContacts.retainAll(currentContacts)",
        "a target must leave scythe range before another contact strike")
require(trotting_driving, "driver.startRiding(wagon, true)",
        "a Horseman must occupy the chariot's controlling seat before its gunner")
require(trotting_driving, "gunner.startRiding(wagon, true)",
        "Bowmen and Crossbowmen must be admitted to the passenger seat")
require(trotting_driving, 'WHIP_ID = new ResourceLocation("trotting_wagons", "horse_whip")',
        "Recruit chariot control must use Trotting Wagons' real whip item")
require(trotting_driving, "ChariotFormationMath.lineSlots",
        "crewed chariots must receive collision-safe formation slots")
require(trotting_driving, "TacticalPathfinder.begin(",
        "driven chariot formations must use bounded obstacle-aware routes")
require(trotting_driving, "if (error > 28.0F && desired > 0) desired = 1;",
        "large wagon turns must keep enough throttle for native steering")
require(chariot_math, "MIN_SPACING = 11.0D",
        "chariot slots need a wide draft-team and scythe envelope")
require(trotting_driving, "protectedConvoyMember",
        "same-formation crews and draft teams need scythe protection")
require(trotting_driver_mixin, 'target = "Lnet/favouriteless/trotting_wagons/common/entities/base/AbstractWagon;handleSteering()V"',
        "Recruit control must enter at Trotting Wagons' native steering boundary")
require(trotting_driver_mixin, "if (!TrottingWagonsDrivingManager.controls(wagon)) return;",
        "RTS must not overwrite another addon's control of ordinary Recruit-driven wagons")
require(trotting_invoker, '@Invoker("setSteeringImpulse")',
        "Recruit driving must feed the native steering impulse")
forbid(trotting_driving + trotting_driver_mixin + trotting_invoker,
       "import net.favouriteless", "Recruit driving must retain soft linkage")
require(trotting_client, "WagonRenderer", "the restored entity must reuse native wagon rendering")
require(trotting_pick, "createItemStack(TrottingWagonsCompat.color(wagon))",
        "middle-click and destruction must preserve the restored wagon and its dye")
require(mods_toml, 'modId="trotting_wagons"', "mods.toml must declare the soft dependency")
require(source("src/main/resources/recruits_rts_camera.mixins.json"), '"TrottingArmoredWagonMixin"',
        "the optional pick/drop correction mixin must be registered")
require(language, '"entity.recruits_rts_camera.scythed_combat_wagon"',
        "the restored wagon needs a translated entity name")
for asset in (
        "src/main/resources/assets/recruits_rts_camera/geo/entity/rts_scythed_wagon.geo.json",
        "src/main/resources/assets/recruits_rts_camera/animations/entity/rts_scythed_wagon.animation.json",
        "src/main/resources/assets/recruits_rts_camera/models/item/scythed_combat_wagon.json",
        "src/main/resources/assets/trotting_wagons/textures/entity/rts_scythed_wagon/white.png"):
    if not (ROOT / asset).is_file():
        raise AssertionError("restored combat-wagon asset is missing: " + asset)
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/client/BlackPowderFogParticle.java"),
        "lifetime = 180 + random.nextInt(110)", "black-powder haze lifetime must be slightly extended")
require(sounds, '"recruit_death"', "all supplied voices need one randomized death sound event")
require(death_sound_mixin, "result.setReturnValue(null)",
        "the native Recruit death voice must be silenced to prevent doubled playback")
require(death_sounds, "MAX_DELAY_TICKS = 1", "cluster staggering must stay subtle and bounded to 50 ms")
require(death_sounds, "leastCrowdedDelay", "nearby simultaneous deaths need anti-chorus distribution")
require(death_sounds, "leastRecentlyUsed", "limited death samples must use LRU selection")
require(death_sounds, "0.92F + level.random.nextFloat() * 0.16F",
        "Recruit death voices need bounded pitch variation")
require(death_sounds, "priority = EventPriority.HIGHEST",
        "Corpsebound death voices must be sent before the ragdoll handoff")
require(death_sounds, 'ModList.get().isLoaded("corpsebound")',
        "pre-ragdoll timing must remain a soft mod-id compatibility path")
forbid(death_sounds, "dev.ragdollcorpses", "RTS must not link or absorb Corpsebound classes")
forbid(death_sounds, "com.raiiiden.cruor", "RTS must not link or absorb Cruor classes")
require(death_sounds, "getBoolean(DEATH_VOICE_FIRED)",
        "a single Recruit death must not fire its voice twice")
require(routing, "numbersSupportRally", "routed survivors need an independent numerical rally test")
require(routing, "finishRallyIfReady", "command must return only after the rally line assembles")
require(routing_data, "finishGroup", "finished routed groups must leave persistent card state")
forbid(client_battle, "routed.forEach(GROUPS::putIfAbsent)",
       "destroyed routed groups must not be retained forever by the client")
require(overlay, "view.moraleState() == 3", "rally assembly cards must flash independently")
require(controller, "if (!active || hoveredAuraEntity == null) return null;",
        "morale auras must remain hover-only")
require(client_events, "updateSource(mc.gameRenderer.getMainCamera())",
        "spatial audio must follow the detached RTS camera")
require(observer_packet, "CameraObserverPacket", "the server needs the detached camera position")
require(smoke_manager, "RTSObserverManager.position(player)",
        "black-powder smoke delivery must use the RTS observer position")
require(observer_manager, "1_024.0D * 1_024.0D", "camera observer reports need a server abuse bound")
require(observer_mixin, 'path.contains("smoke") || path.contains("fog") || path.contains("powder")',
        "detached cameras must receive smoke particles emitted by compatible external mods")
require(observer_mixin, "CameraSoundPacket", "detached cameras must receive positional server sounds")
require(source("src/main/resources/recruits_rts_camera.mixins.json"), '"ServerLevelObserverMixin"',
        "the generic camera observer relay must be registered")
for name in (
        "death_00", "death_01", "death_02", "death_03", "death_04", "death_05",
        "painful_death_00", "painful_death_01", "painful_death_02", "painful_death_03",
        "painful_death_04", "painful_death_05", "painful_death_06", "painful_death_07"):
    if not (ROOT / f"src/main/resources/assets/recruits_rts_camera/sounds/recruits/death/{name}.ogg").is_file():
        raise AssertionError("converted mono Recruit death sound is missing: " + name)
require(source("gradle.properties"), "mod_version=0.32.2-server.1", "semantic version must be updated")
require(controller, "0.32.2-server.1 · DEBUG COMMAND MENU", "debug UI version must be updated")
require(source("BUILD.bat"), "recruits-rts-camera-0.32.2-server.1.jar", "build helper version must be updated")

# Server-thread dispatch: ServerThreadGate.defer runs work inline on the server thread, so a
# deferred lambda that calls its own enclosing method recurses forever. Every dispatch must hand
# over the execution body, never re-enter the dispatching method.
import re as _re
_method = _re.compile(r"(?:public|private|protected|static)[^;{=()]*?\b(\w+)\s*\([^)]*\)\s*(?:throws [\w., ]+)?\{")
_dispatch = _re.compile(r"ServerThreadGate\.defer\([^;]*?->\s*\{?\s*(\w+)\(", _re.S)
for _path in sorted((ROOT / "src/main/java").rglob("*.java")):
    _text = _path.read_text(encoding="utf-8")
    for _call in _dispatch.finditer(_text):
        _enclosing = None
        for _decl in _method.finditer(_text, 0, _call.start()):
            _enclosing = _decl.group(1)
        if _enclosing is not None and _enclosing == _call.group(1):
            raise AssertionError(f"{_path.relative_to(ROOT)}: {_enclosing} re-dispatches itself through "
                                 "ServerThreadGate.defer (infinite recursion on the server thread)")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/runtime/ServerThreadGate.java"),
        "public static void defer(Level level, Runnable work)",
        "defer must not return a 'was deferred' flag that tempts callers to run the work twice")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/regiment/MoraleShockService.java"),
        "dispatch.dispatch(() -> process(", "shock dispatch must hand over the execution step only")

# Individual regiment inspection (0.26.0): one outline owner, vanilla outline pass only.
_java = ROOT / "src/main/java/ee/lastpagans/recruitsrtscamera"
if (_java / "client/RTSSelectionOutlineState.java").exists():
    raise AssertionError("the yellow-only outline registry must be replaced by RTSOutlineRegistry")
for _path in sorted(_java.rglob("*.java")):
    _text = _path.read_text(encoding="utf-8")
    if "setGlowingTag(" in _text:
        raise AssertionError(f"{_path.relative_to(ROOT)}: RTS must not write the glowing entity flag")
    if "MobEffects.GLOWING" in _text:
        raise AssertionError(f"{_path.relative_to(ROOT)}: RTS must not apply the Glowing effect")
_glow = source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/MinecraftSelectionGlowMixin.java")
require(_glow, "RTSOutlineRegistry.overrides(", "the outline decision must use the single registry")
forbid(_glow, "setReturnValue(false)", "RTS must never force a negative vanilla glow result")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/EntityTeamColorMixin.java"),
        "RTSOutlineRegistry.outlineColor(", "outline colour must come from the same registry answer")
_mixins = source("src/main/resources/recruits_rts_camera.mixins.json")
_client_part = _mixins[_mixins.index('"client"'):]
for _name in ("EntityTeamColorMixin", "MinecraftSelectionGlowMixin"):
    if _name not in _client_part:
        raise AssertionError(_name + " must stay a client-only mixin")
_net = source("src/main/java/ee/lastpagans/recruitsrtscamera/network/RTSCameraNetwork.java")
require(_net, "InspectionRequestPacket::handle,\n                java.util.Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER)",
        "inspection requests must be PLAY_TO_SERVER")
require(_net, "InspectionReportPacket::handle,\n                java.util.Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)",
        "inspection reports must be PLAY_TO_CLIENT")
_service = source("src/main/java/ee/lastpagans/recruitsrtscamera/server/RegimentInspectionService.java")
require(_service, "PacketDistributor.PLAYER.with(() -> player)", "inspection data goes only to the requester")
require(_service, "TroopStatService.cached(", "inspection reads cached samples, never resamples inventories")
forbid(_service, "ServerThreadGate", "inspection runs on the server thread already; no re-dispatch")
_overlay = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CommanderOverlay.java")
require(_overlay, "RegimentInspectionState.updateHover(frameInspectionGroup, frameInspectionField)",
        "the inspector resolves hover once per frame, including early returns")
require(_overlay, "CommanderUiRegistry.hit(", "inspection hover uses the recorded row bounds")
forbid(_overlay, "dynastyName", "the officer CV must not be shown in the inspector")
forbid(_overlay, '"Foot " + Math.round(officer.foot())', "officer expertise lines must be removed from the inspector")
require(_overlay, '"Officer: None"', "regiments without an officer show one compact line")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/client/InspectionLabelRenderer.java"),
        '"textures/item/bread.png"', "Food per man labels use the vanilla bread sprite")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/troops/TroopStatService.java"),
        "foodWeight += weight;", "food burden must reuse the load sampler's stackWeight")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/battle/BattleMechanicsManager.java"),
        "DEFAULT_SPACING, activity, geometry);", "per-member cohesion must come from the same sampling pass")

# Decisive battles and officer training (0.27.0).
battle_mgr = source("src/main/java/ee/lastpagans/recruitsrtscamera/battle/BattleMechanicsManager.java")
forbid(battle_mgr, "applyCommanderAura", "the commander morale aura is deleted")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/mixin/RecruitMoraleAuthorityMixin.java"),
        "MoraleAuthority.blocksNative", "native morale recovery must be gated by one authority")
require(battle_mgr, "MoraleRecovery.recovery(", "field and rest recovery must use the bounded recovery policy")
require(battle_mgr, "record.recordLoss(", "casualty shock only from verified deaths in the persisted ledger")
forbid(source("src/main/java/ee/lastpagans/recruitsrtscamera/combat/CavalryCombatManager.java"), "CAVALRY_PRESSURE",
       "cavalry pressure is folded into the one pressure sampler")
forbid(source("src/main/java/ee/lastpagans/recruitsrtscamera/regiment/ChargeImpact.java"), "0.5D * CapabilityMath.clamp01(a.exhaustion()",
       "charge power must not count exhaustion twice")
officer_service = source("src/main/java/ee/lastpagans/recruitsrtscamera/battle/OfficerService.java")
forbid(officer_service, "PASSIVE_TRAIN", "no passive officer training")
require(officer_service, "commandContribution(", "officer command term is computed live, never stored")
drill = source("src/main/java/ee/lastpagans/recruitsrtscamera/battle/DrillService.java")
require(drill, "TrainingGroundIntegration.validateForStart(", "provider leases are validated before a session starts")
forbid(drill, "ServerPlayer", "RTS never starts ordinary training on a player's request")
forbid(source("src/main/java/ee/lastpagans/recruitsrtscamera/config/RTSServerConfig.java"), "allowFieldDrill",
       "unrestricted field drill is removed")
require(source("src/main/java/ee/lastpagans/recruitsrtscamera/api/training/TrainingGroundIntegration.java"),
        "public static TrainingAuthority register(", "only the registered provider receives the training authority")
overlay_src = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/CommanderOverlay.java")
forbid(overlay_src, "DrillRequestPacket", "the RTS interface has no training controls")
forbid(overlay_src, "Cannot train", "the RTS interface shows no training authorization messages")
require(overlay_src, "renderModifierRow(", "the inspector has a modifier icon row")
require(overlay_src, "renderModifierTooltip(graphics, modifiers)", "every modifier icon opens one shared tooltip")
modifier_service = source("src/main/java/ee/lastpagans/recruitsrtscamera/battle/RegimentModifierService.java")
require(modifier_service, "value.command()", "officer presence reports the real applied command term")
require(modifier_service, "BattleMechanicsManager.STANDARD_RESISTANCE", "standard bearer reports the real shock resistance")
require(battle_mgr, "coveredByStandard(member, bearers)", "standard resistance and its display share one rule")
admin = source("src/main/java/ee/lastpagans/recruitsrtscamera/server/TrainingAdminCommand.java")
require(admin, "source.hasPermission(3)", "training admin commands require permission level 3")
require(admin, "LOGGER.info", "training admin commands are logged")
labels = source("src/main/java/ee/lastpagans/recruitsrtscamera/client/InspectionLabelRenderer.java")
forbid(labels, "textBackgroundSeeThrough", "overhead labels have no plates or backgrounds")
forbid(labels, "textures/gui/inspection", "overhead labels use vanilla icons only")
require(labels, "case MORALE -> null", "morale labels are text only")

# --- Update 3: Formations and Battlefield Command (0.30.0) ---------------------------------
J = "src/main/java/ee/lastpagans/recruitsrtscamera/"
if (ROOT / (J + "compat/OrderRelayCompat.java")).exists():
    raise AssertionError("the obsolete Order Relay bridge must be deleted")
if (ROOT / (J + "advisor")).exists() or (ROOT / (J + "network/AdvisorEventPacket.java")).exists():
    raise AssertionError("the static advisor must be removed (officer reports replace it)")
if (ROOT / "src/main/resources/assets/recruits_rts_camera/sounds/advisor").exists():
    raise AssertionError("unused advisor voice assets must be removed")
for packet in ("MoveGroupsPacket", "AttackGroupsPacket", "HaltGroupsPacket", "FrontageGroupsPacket",
               "TranslateGroupsPacket", "RouteGroupsPacket", "HastyMoveGroupsPacket", "SlowMoveGroupsPacket",
               "SetFormationPacket", "CustomFormationPacket", "RotateFormationPacket", "FormationSpacingPacket",
               "FireControlPacket", "MovementPacePacket", "TacticsControlPacket", "StrategicFirePacket",
               "ArmyPresetPacket", "AggroStancePacket"):
    text = source(J + "network/" + packet + ".java")
    require(text, "OrderIntake.submit(context.getSender(),", packet + " must be delivered through order transmission")
    forbid(text, "OrderRelayCompat", packet + " must not use the relay bridge")
facade = source(J + "client/RTSCommandFacade.java")
forbid(facade, "new MessageAggro(", "stance changes must not bypass order transmission through native MessageAggro")
transmission = source(J + "command/OrderTransmission.java")
require(transmission, "existing.intent.equals(intent)", "identical pending orders coalesce without restarting their timer")
require(transmission, "Pending old = channels.remove(intent.channel());", "a newer order supersedes only its own channel")
require(transmission, "revalidate(sender, pending.level, pending.intent)", "delivered orders are revalidated on the due tick")
require(transmission, "Commander out of contact", "orders are discarded when the commander changes dimension or leaves")
routing = source(J + "battle/RoutedGroupManager.java")
require(routing, "OrderTransmission.cancelGroup(groupId", "rout and withdrawal cancel pending orders")
require(routing, "OFFICER_INITIATIVE", "officer withdrawal uses the existing withdrawal pipeline with its own origin")
battle = source(J + "battle/BattleMechanicsManager.java")
forbid(battle, "notifyAdvisor", "the advisor path must be gone")
forbid(battle, "AdvisorEvent.UNIT_FALLEN", "unloaded regiments must never be reported destroyed")
require(battle, "confirmDestroyed(level, recruit, groupId)", "destruction is confirmed from verified deaths")
require(battle, "RoutedGroupManager.Origin.OFFICER_INITIATIVE", "officer withdrawal goes through RoutedGroupManager")
reports = source(J + "command/BattlefieldReports.java")
require(reports, "OfficerService.officer(level, groupId, ownerId)", "reports come only from the real, present, assigned officer")
require(reports, "MessageCourier.send(", "reports travel back with communication delay")
kind = source(J + "formation/FormationKind.java")
if not (kind.index("CAVALRY_WEDGE,") < kind.index("SPEAR_HEDGE,") < kind.index("PIKE_BLOCK;")):
    raise AssertionError("SPEAR_HEDGE then PIKE_BLOCK must be appended after CAVALRY_WEDGE (no ordinal shift)")
special = source(J + "formation/SpecializedFormations.java")
require(special, "WeaponClass.SPEAR", "spears are recognised by the subtype weapon classifier (halberds excluded)")
require(source(J + "network/SetFormationPacket.java"), "SpecializedFormations.refusal(packet.kind, sender.serverLevel(), groupId, allRecruits)",
        "specialized eligibility is rechecked on delivery")
require(source(J + "network/OrderIntake.java"), "SpecializedFormations.refusal(p.kind(), sender.serverLevel(), e.getKey(), e.getValue())",
        "invalid specialized requests are refused at issue")
require(source(J + "battle/ChargeManager.java"), "spearSupport(victim, attacker)",
        "spear support comes from real neighbouring spears")
controller_formation = source(J + "formation/NativeFormationController.java")
require(controller_formation, "irregular(state, recruit.getUUID(), offset)", "Discipline irregularity applies to desired positions")
require(controller_formation, "refillVacancy(", "rank refill still uses canonical slots")
config = source(J + "config/RTSServerConfig.java")
for key in ("minTransmissionSeconds", "blocksPerSecond", "maxTransmissionSeconds",
            "moraleBandAboveRout", "confirmSeconds", "minLossFraction", "spearHedgeMajority", "disciplineIrregularity"):
    require(config, '"' + key + '"', "Update 3 tunable missing: " + key)
overlay_u3 = source(J + "client/CommanderOverlay.java")
require(overlay_u3, "Items.CLOCK", "the pending order indicator uses the vanilla clock item")
forbid(overlay_u3, "AdvisorClient", "the advisor UI must be gone")

# --- Update 4: Regiment Subtypes and Playtest Fixes (0.31.0) ----------------------------------
mixins = source("src/main/resources/recruits_rts_camera.mixins.json")
for name in ("RecruitsGroupsManagerMixin", "MessageGroupSubtypeMixin", "MessageAssignNearbySubtypeMixin",
             "MessageUpdateGroupSubtypeMixin", "RecruitHireSubtypeMixin", "EditOrAddGroupScreenMixin", "ScreenChildrenAccess"):
    require(mixins, '"' + name + '"', "Update 4 mixin must be registered: " + name)
manager_mixin = source(J + "mixin/RecruitsGroupsManagerMixin.java")
for method in ('method = "addMember"', 'method = "mergeGroups"', 'method = "splitGroup"', "broadCastGroupsToPlayer"):
    require(manager_mixin, method, "native membership path must be gated: " + method)
require(source(J + "mixin/MessageGroupSubtypeMixin.java"), 'method = "setGroup", at = @At("HEAD")',
        "individual assignment is validated before the native removal from the old group")
nearby = source(J + "mixin/MessageAssignNearbySubtypeMixin.java")
require(nearby, "RegimentSubtypes.bulkOrder(player)", "Assign Nearby runs in a deterministic order")
require(nearby, "SubtypeRules.planBulk(", "Assign Nearby uses the shared bulk admission policy")
editor = source(J + "mixin/EditOrAddGroupScreenMixin.java")
require(editor, "imageHeight += RTS$ROW", "the native editor panel grows by one row")
require(editor, "leftPos + 7, nativeBottom, 180, 20", "one full-width subtype row directly above Add/Cancel")
require(editor, "widget.setY(nativeBottom + RTS$ROW)", "native Add/Save and Cancel move down")
require(editor, 'method = "addGroup", at = @At("TAIL")', "the subtype draft commits only with native Add")
require(editor, 'method = "editGroup", at = @At("HEAD")', "the subtype draft commits only with native Save")
forbid(editor, "extends ContainerScreen", "no new screen: the native editor is extended in place")
rules = source(J + "regiment/subtype/SubtypeRules.java")
require(rules, '" cannot join a " + group.subtype().label() + " regiment."', "rejection text: X cannot join a Y regiment.")
require(rules, "The regiment must be empty to change its subtype", "populated groups cannot be retyped")
subtypes = source(J + "regiment/subtype/RegimentSubtypes.java")
require(subtypes, "nativeGroup", "the native RecruitsGroup roster is the authoritative membership")
forbid(subtypes, "LivingTickEvent", "no per-tick member scans for subtype enforcement")
require(source(J + "network/SetGroupSubtypePacket.java"), "RegimentSubtypes.requestChange", "server-side retype validation")
require(network, "GroupSubtypeSyncPacket", "subtype sync packet registered")
require(network, "SetGroupSubtypePacket", "subtype change packet registered")
# Playtest fix 1: movement generations
require(controller_formation, "MovementGenerations.advance(", "accepted replacements advance the movement generation")
require(controller_formation, "MovementGenerations.isCurrent(state.groupId, movementGeneration)", "stale route jobs cannot regain control")
require(controller_formation, "agent.retired", "path jobs of replaced states are retired")
require(source(J + "runtime/RecruitAIScheduler.java"), "public static void supersede(", "superseded route jobs free their slot")
for packet in ("MoveGroupsPacket", "SlowMoveGroupsPacket", "HastyMoveGroupsPacket"):
    text = source(J + "network/" + packet + ".java")
    if text.index("RouteManager.cancel(") < text.index("That destination is outside tactical range."):
        raise AssertionError(packet + ": a refused move must not cancel the current movement")
# Playtest fix 2: stats panel focus
require(overlay_u3, "UUID hoveredGroup = statsFocusGroup();", "the stats panel is locked to the selection")
forbid(overlay_u3, "hoveredGroup = RTSCameraController.commanderHoveredFriendlyGroup()", "world hover never drives the stats panel")
require(controller, "CommanderOverlay.isMouseOver()) {", "HUD regions take hit priority over the world")
# Playtest fix 3: collision-safe irregularity
require(source(J + "formation/FormationIrregularity.java"), "safeAmplitude(", "irregularity is clamped by footprint and clearance")
require(controller_formation, "RTSServerConfig.FORMATION_CLEARANCE.get()", "irregularity uses the configured clearance")
# Playtest fix 4: hedge pace and shields
require(source(J + "movement/RTSMovementBoostManager.java"), "* formationPaceFactor(groupId)", "one authoritative hedge pace factor")
require(source(J + "battle/RegimentModifierService.java"), "SPEAR_HEDGE_PACE", "the hedge pace is shown as a modifier")
require(source(J + "combat/ShieldTactics.java"), "hedgeShieldWall(recruit)", "hedge front rank raises real shields")
# Playtest fix 5: size-proportional order delays
require(transmission, "RegimentSubtypes.primaryStrength(", "order delay uses the authoritative primary strength")
require(transmission, "CommunicationMath.orderDelay(", "order delay uses the size curve")
for key in ("coordinationAnchors", "officerCoordinationAnchors", "simpleOrderFactor", "pikeBlockReadiness", "spearHedgePace",
            "plannedClearance", "itemOverrides", "entityOverrides"):
    require(config, '"' + key + '"', "Update 4 tunable missing: " + key)
forbid(config, '"reactionScale"', "the Update 3 reaction scale is replaced by the size curve")

# --- 0.31.1: merged crowd renderer (former Recruits Performance) -----------------------------
if (ROOT / (J + "crowd/RecruitsPerformance.java")).exists():
    raise AssertionError("the standalone entry point must not be merged (one @Mod per jar)")
crowd_entry = source(J + "crowd/CrowdRendering.java")
require(crowd_entry, 'STANDALONE_MOD_ID = "recruitsperformance"', "the merged renderer detects the old standalone jar")
require(crowd_entry, '"recruits-rts-camera-crowd-client.toml"', "the merged renderer keeps its own client config file")
require(source(J + "RecruitsRTSCameraMod.java"), "CrowdRendering.bootstrap()", "the crowd renderer is bootstrapped by RTS")
crowd = source(J + "crowd/client/render/CrowdRenderer.java")
require(crowd, "CrowdRendering.active()", "the built-in renderer stands down when the standalone mod is installed")
require(crowd, "Minecraft.getInstance().shouldEntityAppearGlowing(entity)", "outlined recruits (RTS selection) keep the vanilla outline path")
forbid(crowd, "entity.isCurrentlyGlowing()) return false", "the glowing-flag-only check missed RTS outlines")
for legacy in ("dev.lastpagans.recruitsperformance",):
    for path in (ROOT / J / "crowd").rglob("*.java"):
        forbid(path.read_text(encoding="utf-8"), legacy, "merged renderer must use the RTS package: " + str(path))

# --- 0.32.0: female recruits (Wildfire's Female Gender Mod support) ----------------------------
fem = source(J + "female/FemaleRecruits.java")
require(fem, 'WILDFIRE_ID = "wildfire_gender"', "female recruits key off Wildfire's mod id")
require(fem, "isLoaded(WILDFIRE_ID)", "female recruits are inactive without Wildfire")
require(fem, 'Class.forName("com.wildfire.main.WildfireHelper")', "Wildfire is reached by reflection (no bundled jar)")
forbid(source("build.gradle"), "wildfire", "Wildfire must not become a build dependency")
require(source(J + "crowd/client/render/CrowdRenderer.java"), "CrowdFigures.add(", "instanced recruits get their figure")
require(source(J + "female/client/FemaleRecruitClientEvents.java"), "new RecruitFigureLayer(", "vanilla-rendered recruits get their figure")
cfg = source(J + "config/RTSServerConfig.java")
for key in ('"femaleShare"', '"averageSize"', '"sizeSpread"', '"minSize"', '"maxSize"', '"showInArmor"', '"hurtSounds"'):
    require(cfg, key, "femaleRecruits config key " + key)
require(cfg, "barely be noticeable", "config carries the armor realism note")
require(source("src/main/resources/recruits_rts_camera.mixins.json"), '"RecruitFemaleHurtSoundMixin"', "hurt sound mixin registered")

# --- 0.32.1: spawn-egg admission, chest shape on any armor, Epic Knights table -----------------
gate = source(J + "mixin/RecruitsGroupsManagerMixin.java")
require(gate, "RegimentSubtypes.deferUntilJoined(", "spawn-egg admissions wait for the recruit to join")
sub = source(J + "regiment/subtype/RegimentSubtypes.java")
require(sub, "PENDING.remove(recruit.getUUID())", "parked admissions are decided on join")
look = source(J + "female/client/RecruitArmorLook.java")
require(look, "ChestFace.extract(", "the chest shape follows the real armor model")
forbid(look, "resolved == fallback", "custom-model armor must not be skipped")
require(source(J + "regiment/subtype/WeaponClassifier.java"), "EpicKnightsWeapons.classify(", "Epic Knights table is consulted")
# --- 0.32.2: per-texture item capture, animated-item hand-off, full-size shape over armor ---------
cache = source(J + "crowd/client/mesh/MeshCache.java")
require(cache, "ItemMeshConverter.convertBaseByTexture(", "held items are captured per texture")
forbid(cache, "instanceof ShieldItem ? Sheets.SHIELD_SHEET", "no single guessed item texture")
conv = source(J + "crowd/client/mesh/ItemMeshConverter.java")
require(conv, "RenderTypeTextures.texture(renderType.toString())", "capture groups by the bound texture")
require(conv, "renderType.mode() != VertexFormat.Mode.QUADS", "non-quad item geometry keeps vanilla rendering")
crowd = source(J + "crowd/client/render/CrowdRenderer.java")
require(crowd, "AnimatedItemCompat.requiresVanilla(entity)", "animated items keep vanilla rendering")
require(source(J + "crowd/config/CrowdRendererConfig.java"), '"immersive_melodies"', "Immersive Melodies is handed off by default")
forbid(source(J + "female/client/RecruitFigureGeometry.java"), "ARMOR_FLATTEN", "the shape is full size over armor")
print("0.32.2-server.1 source contracts passed")
