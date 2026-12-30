# Regiment, combat AI, statistics and officers (0.28.0)

This document describes how regiments are evaluated and controlled from 0.25.0-server.1.
All constants below are **provisional**: they were chosen to be plausible and testable, and
they are meant to be tuned from playtests. Most are listed in one place per system (the classes
named here) or exposed in the server config.

## 1. Single ownership

| Concern | Sole owner | Notes |
| --- | --- | --- |
| Regiment order and command state | `battle/RegimentOrderRegistry` (rules in `regiment/RegimentOrders`) | Command state derives from the routing owner, so there is no second rout flag |
| Soldier training | `troops/SoldierTrainingStore` (entity NBT `RecruitsRTSTraining`) | Written only by `battle/OfficerService` and the one-time migration |
| Officer expertise | `battle/OfficerService` (Commander NBT `RecruitsRTSOfficer`) | Assignments in `persistence/RTSOfficerSavedData` |
| Capability pipeline | `regiment/CapabilityMath.evaluate`, fed by `troops/TroopStatService` | Base, training, equipment and condition are kept apart and added once |
| Morale | Native Recruit morale (0-100 per soldier) | Every negative event goes through `BattleMechanicsManager.applyShock` |
| Exhaustion | `battle/BattleMechanicsManager` (NBT `RecruitsRTSCameraFatigue`) | One movement modifier; combat effect only via the capability condition term |
| Cohesion | `battle/BattleMechanicsManager` (runtime) using `regiment/CohesionMath` | Derived from positions, never from morale |
| Movement and target authority | Existing executors (formation runtime, attack manager, cavalry controller) | Unchanged in this overhaul |
| Charge session | `battle/ChargeManager` using `regiment/ChargeSession` and `regiment/ChargeImpact` | Replaces the `chargeUntil` timer and both old charge damage paths |
| Encumbrance | `troops/TroopStatService` with `regiment/Encumbrance` | The label thresholds are the movement thresholds |
| UI snapshot | `battle/GroupBattleSnapshot`, built by `BattleMechanicsManager.snapshot`, sent only to the owner | Protocol `rts-camera-171` |
| Individual inspection | `server/RegimentInspectionService` (data), `client/RegimentInspectionState` (state), `client/RTSOutlineRegistry` (outlines) | Display only; see `REGIMENT_INSPECTION.md` |
| Officer origin integration | `api/officer/OfficerIntegration` | See `SETTLEMENTS_INTEGRATION.md` |

### Removed

- `formation/FormationDoctrine` and `FormationDoctrineManager`: named-formation flat speed, attack and knockback bonuses (including the wedge's +17 charge). Formations are shapes; their effect comes from geometry through cohesion, bracing and the charge rules. The baseline battlefield mass (knockback resistance 0.45 foot, 0.60 mounted) is kept in `battle/BattlefieldMassManager`.
- `troops/TroopStatistic`, `TroopStatProfile`, `TroopStatRegistry`: the ten-stat vocabulary. Damage, Rate of Fire, Ammunition, Speed, Morale and Fatigue are no longer capabilities. Weapons deal their own damage, cadence belongs to the weapon, ammunition is a real item count shown as a condition, Mobility replaces Speed, and Morale and Exhaustion are conditions.
- Exhaustion's attack-damage penalty, which counted exhaustion twice.
- `TroopStatService.chargeMultiplier`, `TacticalCombatManager.onChargeDamage` (×charge multiplier plus a separate shock window), `chargeAcceleration` (time-based speed), and the cavalry ×1.35 flat melee edge plus its separate shock window.
- XP-derived skills (`44 + level*3`, ...). XP no longer feeds any rating. The native Recruits level-up attribute buffs are disabled by `RecruitLevelBuffMixin`; existing ones are stripped once at migration.
- The native per-death morale drain (`RecruitDeathMoraleMixin` now only cancels it): RTS casualty shock already counts the regiment's own losses.
- The extra morale drain for exhausted soldiers in melee.
- Retired attribute modifier UUIDs are listed in `troops/RTSModifierIds.LEGACY` and removed from any entity that joins a level.

## 2. Orders

Five routine orders: **Move, Engage, Hold, Follow, Charge**. **Withdraw** is a separate emergency action.

Settings modify an order without competing with it: formation shape, frontage, facing, spacing, pace, mount/dismount, skirmish, and fire discipline.

Priority, highest first:
1. involuntary rout;
2. voluntary withdrawal;
3. the latest authorised, valid player order.

| Command state | Move / Engage / Hold / Follow | Charge | Withdraw |
| --- | --- | --- | --- |
| Normal | accepted | accepted unless the previous charge is active or still in its cooldown | accepted |
| Withdrawing | rejected ("withdrawing; obeys again once it has rallied") | rejected | already withdrawing |
| Routed | rejected ("routing and will not obey until it rallies") | rejected | rejected |

- **Rally** always returns the regiment to **Hold**. It never resumes the attack it was carrying out before the rout.
- **After a charge** the regiment is set to Engage if its target still exists, otherwise to Hold.
- Any new routine order ends an active charge session (reason REPLACED).
- **Fire discipline** is a setting:
  - Hold Fire means shoot only at explicit targets.
  - Fire At Will allows passive acquisition while stationary.
  - Cease Fire stops all shooting.
- **Withdraw** (key N, or `TacticsControlPacket.Action.WITHDRAW`) uses the same escape and rally pipeline as a rout, with three differences:
  - the survivors always rally (no desertion);
  - there is no rout shock and no contagion;
  - an involuntary rout during a withdrawal escalates it.
- All of these checks run on the server. The client only sends the request.

## 3. Capabilities

There are exactly nine: Melee Skill, Melee Defence, Protection, Charge Bonus, Missile Skill, Discipline, Resolve, Endurance and Mobility.

Each value is `clamp(base + training + equipment + condition)`, computed once per soldier sample by `CapabilityMath.evaluate`. Trainable skills are capped at 95. Training is capped at 45 per capability.

| Capability | Base | Training | Equipment | Condition (exhaustion e = 0..1) | Consumed by |
| --- | --- | --- | --- | --- | --- |
| Melee Skill | 35 | yes | - | -15e | hit chance |
| Melee Defence | 30 | yes | - | -12e | hit chance |
| Protection | 0 | no | armour×2.2 (≤30 pts) + toughness×1.5 + shield 15 | - | descriptive; vanilla armour mitigates once |
| Charge Bonus | 45 mounted / 20 foot | yes | +8 lance/spear/pike/halberd | -20e | `ChargeImpact.power` |
| Missile Skill | 30 (n/a without a ranged weapon) | yes | +8 crossbow/musket | -12e | dispersion |
| Discipline | 30 | yes | - | - | cohesion loss resistance and recovery |
| Resolve | 35 | yes | - | - | morale shock factor |
| Endurance | 35 | yes | - | - | exhaustion gain and recovery |
| Mobility | 100 × base speed / 0.30 | no | −encumbrance | −exhaustion slowdown | display of the real movement rules |

Mounted Mobility uses the horse's base speed × 1.87. This is provisional: a 0.225 horse shows about 140.

Consumers:
- **Hit chance:**
  - Formula: `clamp(0.82 + 0.16·tanh((skill − defence)/55), 0.40, 0.97)`.
  - A miss cancels the attack event.
  - Unrated defenders (non-recruits) count as defence 30.
- **Missile dispersion:**
  - σ = `0.004 + 0.045·(1 − skill/100)²` radians, applied as a gaussian around the direction the weapon already chose.
  - It never homes and never changes cadence or ammunition.
- **Morale shock factor:** `clamp(1.6 − resolve/100, 0.6, 1.6)`.
- **Exhaustion:**
  - Gain is multiplied by `clamp(1.35 − end/100, 0.55, 1.35)`.
  - Recovery is multiplied by `clamp(0.75 + 0.75·end/100, 0.75, 1.6)`.
- **Cohesion:**
  - Disruption resistance is `0.55·disc/100`.
  - Recovery is `0.015 + 0.075·disc/100` per second.

## 4. Training and officers

Each soldier stores their own training. It persists with the entity through unload, split, merge and transfer.

**Officer assignment:**
- Only a living Commander Recruit can be an officer, and it must be owned by the regiment's owner and serving in that regiment.
- Each regiment has one officer, and each officer trains one regiment.
- With `regiments.autoAssignOfficers` on, the officer is assigned automatically.
- `/rtsofficer assign` (look at the commander) and `/rtsofficer clear` change it by hand. Both are validated on the server.
- An unloaded officer keeps its assignment.
- Death, a regiment change or an owner change ends the assignment.

**Drill and rest (provider-initiated, since 0.28.0):** there is no passive training, and RTS never authorizes training itself. Ordinary drill and deliberate rest start only when the training provider (Settlements) calls `TrainingAuthority.begin` with a lease it reserved. Without Settlements, ordinary training is unavailable. The RTS interface has no training controls or status, and players get no training messages.
- **RTS's checks when a session starts:**
  - drill is enabled;
  - the regiment is loaded, not routed and not threatened;
  - for Drill, the assigned officer is present within `commandRange`, with at least 2 men;
  - the lease validates against the regiment's real dimension, position, strength, activity and expiry.
- **Revalidated every second:**
  - stops on any accepted order, rout, combat or threat, officer death or loss, leaving the leased region, dimension change, a denied renewal, or the provider ending it;
  - pauses while the officer is away, exhaustion exceeds `drillMaxExhaustion` (resumes 15 below), food is short, or every man is at his ceiling.
  - A stopped session never restarts by itself. Every ended session releases its lease exactly once.
- **Costs are charged once per 1-minute batch of valid time:** hunger `drillHungerPerMinute` and exhaustion `drillExhaustionPerMinute`.
- **Accrual per batch:**
  - `ceiling = 45 · relevance(role, cap) · clamp(0.15 + 0.75·domain + 0.10·leadership)`;
  - `rate = 0.25/min · drillTrainingRateScale · relevance · (0.3 + 0.7·domain)`;
  - each batch moves the value asymptotically: `gained = (ceiling − v)·(1 − e^(−rate·minutes/ceiling))`.
  - With an ordinary officer (expertise 20), foot soldiers reach half of the 14.4 Melee Skill ceiling in about 91 minutes of valid drill.
- Training never decreases, and men keep what they learned if the officer dies. The Experience row and its per-soldier inspection are unchanged.
- **Rest** (a provider REST session) is the only full morale recovery.
- A summary is queued when a session ends (drill) and when a battle ends (battle).
- **Debug only:** `/rts training start drill|rest` opens an administrator session without a provider, for testing and balancing.

**Role and domain:**
- A soldier's role is Mounted if riding, Missile if carrying a usable ranged weapon, and Foot otherwise.
- Relevance tables are in `TrainingMath.relevance`.
- Officer domains are Foot, Mounted and Missile, plus Leadership. Each is 0..100, starting at 20.

**Officer expertise growth:**
- **Drill:** the officer gains `drillOfficerExpertiseShare` of the service formula per batch, with diminishing returns and the officer-origin learning potential.
- **Battle service:** once per battle record, for a surviving assigned officer whose regiment had at least 6 participants and real hostile exchanges: `1.5·min(1, n/24)·share·(1 − e/100)` per domain, split by the participants' roles.
- **Administrator overrides** (`/rts training officer set`) are marked on the record and are never offered to the provider as dynastic knowledge.

**Command term (live, never stored):** `E = clamp((expertise − 20)/80)`, applied only while the assigned officer is present, alive, not routing and within `commandRange`:
- Mounted: +20 Charge Bonus, +12 Discipline.
- Foot: +12 Melee Skill, +12 Melee Defence, +12 Discipline.
- Missile: +18 Missile Skill, +12 Discipline.
- Leadership: +15 Resolve, +10 Discipline.
- Discipline takes the largest term, not the sum, and skills are capped at 95. The inspector tooltip shows the term as "Officer command".

**Migration:**
- On first read, each soldier's legacy XP level converts once into training: Melee Skill min(20, 2L), Melee Defence min(15, 1.5L), Missile Skill min(20, 2L) if ranged, and Discipline min(10, L).
- The same step removes native level buffs.
- The `legacyMigrated` receipt prevents a second conversion.

## 5. Charge lifecycle

`PREPARING → ACCELERATING → CONTACT → RECOVERY → ENDED`, followed by an 8-second (160-tick) cooldown before the regiment can charge again.

- **Preparing:** 0.5 to 3 seconds, longer when cohesion is low.
- **Accelerating:**
  - Momentum grows only while the regiment's centre closes on the target at 0.25 to 3× full pace and is aligned at least 0.7 with it.
  - Full pace is 0.20 blocks/tick × Mobility/100 for foot, and 0.8 × `cavalry.fullChargeSpeed` for mounted regiments.
  - Halting, turning or retreating bleeds momentum.
  - An exhaustion of 80 or more caps momentum at 0.4.
  - The speed bonus applies only in this phase: `1 + (0.20 foot | 0.25 mounted)·(0.25 + 0.75·momentum)`. It times out after 30 seconds.
- **Contact:**
  - The first contact with each victim regiment spends part of the session's impact budget (×0.82 per contact).
  - Each foot soldier gets one charge blow. Mounted contacts use the measured momentum of each rider.
  - Grouped shock is applied at most once per victim regiment per session.
  - A braced front strips the remaining momentum and, if it holds, costs the attackers cohesion and exhaustion.
- **Recovery:** 3 seconds, after which the order becomes Engage if the target still exists, otherwise Hold.

`ChargeImpact`:
- `power = momentum · approach · (0.5 + chargeBonus/100) · (0.6 + 0.4·cohesion) · (1 − 0.5·exh/100) · (mounted 1 : foot 0.55)`
- `resistance = brace · (0.4 + 0.6·defCohesion) · (flank/rear 0.25)`
- `brace = stationary · facing · (0.35 + 0.65·[shield or polearm]) · cohesion`. No formation name grants bracing.
- `net = max(0, power − 0.8·resistance)`.
- Bonus damage is `min(1.5·weapon + scale, net·(scale + 0.5·weapon))`, added before armour.
  - The scale is `cavalry.maxChargeBonusDamage` for mounted charges and `regiments.footChargeImpactDamage` for foot charges.
- Raw shock is `(12·net·(flank 1.8)·(1.4 − 0.6·defCohesion))/12 · configured shock`.
  - The configured shock is the cavalry melee or ranged value, or `regiments.footChargeMoraleShock` for foot charges.
  - Shock then passes the victim's ledger and Resolve.
- The victim loses `min(0.35, shock/40)` cohesion.

A mounted contact without a charge order still has physical momentum, but it counts as 0.6 regimental momentum and goes through the same resolution.

## 6. Conditions

**Cohesion (0..1):**
- **Raw value:** `1 − 0.65·slotError − 0.85·isolatedFraction`.
  - Slot error is saturating per member, with tolerance by activity: Hold 1.0, March 1.6, Engaged 2.6 and Charging 2.0 × spacing.
  - A regiment without slots uses its spread against the expected footprint instead.
- **Smoothing:** severe drops of more than 0.30 land fast; ordinary drops are damped and partly resisted by Discipline. Recovery speed is set by Discipline.
- **Reason codes:** misaligned, fragmented, shocked and recovering.
- **Cohesion has no feedback into morale.** It changes only how well a regiment charges and braces.

**Exhaustion (0..100):**
- Per-sample gain at the base rate × load factor × Endurance factor:
  - hasty run: 0.12;
  - melee: 0.07;
  - march: 0.02;
  - slow: 0.004.
- Horsemen gain and recover at 0.7×. Recovery while still is 0.1 per tick × load factor × Endurance factor.
- Stages are 32, 58 and 82. Each stage slows movement by 4, 9 or 16%; this is the only movement effect of exhaustion.

**Morale (0.27.0):** morale is the native value, written only through `MoraleAuthority`. A mixin blocks native increases for serving regiments (owner present, in a group or routing); native decreases such as starvation still apply. The commander morale aura is deleted.
- **Shocks:** all are keyed and pass one `ShockLedger` per regiment, with dedupe within 120 s and damping inside a window. Resolve applies once per soldier per shock, and a carried standard gives one bounded resistance (×0.85).
- **Casualties:** only verified deaths, persisted in `recruits_rts_camera_battles`. Shock is `F(p) = 100p + 160p²` of committed strength, plus a premium for rapid losses. A soldier is counted once; reinforcements raise the committed baseline.
- **Pressure:** a sampler running once per second combines contact, odds, flank, rear, isolation, disorder, exhaustion, missile fire and cavalry with noisy-or, up to 3/s. The reasons appear in the inspector.
- **Deaths:** only the assigned officer's death gives the officer shock. The player general's death affects only regiments within 48 blocks.
- **Contagion:** a rout affects nearby friendly or allied regiments within 32 blocks, once per episode, nearest first and at most 16.
- **States:** wavering below 45, steady again above 55. A rout needs two confirmed samples below 20 (30 for missile troops trapped in melee); a crushing shock (≥ 12) routs at once. Outside a battle a rout is capped at wavering.
- **Wavering:** the regiment cannot charge and loses 15 Discipline toward cohesion.
- **Recovery:** after 60 s of verified safety the field recovers 0.15/s up to 62. Full rest (0.5/s up to 90) only at an authorized camp. There is no offline recovery.
- **Escape:** a rout cancels every order, attack, charge and throw. Men flee individually, away from the threat. The group rallies after a safe window with hysteresis (8 s), at a centre pushed away from enemy lines. The rally finishes with 70% assembled (or 50% after a timeout) and returns in Hold facing the danger. Morale is raised to the rally floor (rout + 5 = 25) once per episode; the old 36 floor is removed. Routers keep their exhaustion.
- **Battle end:** after 120 s with no threat or contact, the record ends and battle service is awarded.

**Frontage (0.27.0):** infantry melee no longer releases the formation.
- Each man fights only enemies within a 4-block leash of his own slot.
- Rear ranks refill vacancies (the man behind steps forward).
- With nobody in contact, the line advances locally (at most 6 blocks per step) when the enemy is within 16 blocks; otherwise it holds.
- Engage is not a chase: a routed target ends the engagement in Hold.
- Hold defends locally. Cavalry and ranged behaviour is unchanged. Cohesion uses partial slots.

**Charge contact episodes:** an ordered charge opens one 60-tick episode per defending regiment.
- Distinct strikers and the frontage they reach publish increments toward one regiment-scale budget: participation is `0.7·min(1, strikers/max(4, 0.35·attackers)) + 0.3·min(1, struck/max(3, 0.25·defenders))`.
- A lone rider cannot break a regiment, and unordered mounted contact produces no regiment shock.
- Charge power no longer applies a second exhaustion factor; fatigue counts once, through Charge Bonus.

## 7. UI

The inspector shows sections in this order:
1. **Conditions:** Morale, Cohesion, Exhaustion, and Ammunition per shooter when the regiment has ranged weapons.
2. **Capabilities:** the nine ratings. Hovering shows the averaged base, training, equipment and condition contributions; "n/a" means nobody can use that capability.
3. **Encumbrance, food and experience:** the Light, Moderate, Heavy or Overburdened label, which uses the same thresholds as the speed penalty (0.65, 1.0, 1.5 load ratio; up to 8, 28 and 48% slower), then Food per man, then Experience (the average acquired-proficiency index; see `REGIMENT_INSPECTION.md`).
4. **Officer:** one line, `Officer: <name>` or `Officer: None`. Expertise and training status stay on the server.
5. **Reasons:** up to four lines, such as wavering, disorganised, charge stalled or out of ammunition.
6. **Modifiers:** a row of small vanilla icons at the very bottom, one per active source of bonuses or penalties. Hovering any icon shows one shared tooltip listing every active source and its effects. The row disappears when no source is active.

**Modifier framework (0.28.0):**
- Sources are declared in `regiment/modifier/ModifierCatalog`: id, display name and vanilla item icon.
- They are evaluated on the server by `battle/RegimentModifierService`. Each source only reports a calculation that gameplay already performs, so the panel cannot disagree with the mechanics.
- Effects carry the affected stat, a `PERCENT` or `FLAT` kind, a signed value and an explicit beneficial flag (green or red in the tooltip).
- A source with no visible effect is inactive and gets no icon. Icons follow the owner snapshot, so they disappear with the next snapshot after the effect ends.

| Source | Icon | Active when | Effects |
| --- | --- | --- | --- |
| Officer Presence | golden helmet | the assigned officer is present and gives a non-zero command term | the regiment-average command term per capability, as flat points (an ordinary officer gives none, so no icon) |
| Standard Bearer | white banner | at least one man is within 10 blocks of a living bearer of the regiment | −15% Incoming Morale Shock (the existing ×0.85 resistance); the heading shows `(covered/total men)` when only part of the regiment is reached |
| Field Marshal Presence | golden sword | never yet | none: the general has no positive gameplay effect, so this stays inactive until one exists |

To add an environmental source such as rain, implement the real mechanic first, then add one catalog definition and one `Source` that reports it.

Hovering Food, Experience, Encumbrance, Ammunition, Exhaustion, Morale, Protection, Cohesion or Officer inspects each soldier individually; see `REGIMENT_INSPECTION.md`.

The snapshot is sent only to the regiment's owner.

## 8. Performance and safety

- Everything runs in the 5-tick battle sample on the server thread. Each part has a bounded cost:
  - cohesion uses grid hashing, with no all-pairs comparison;
  - contagion queries the spatial index within 40 blocks;
  - a charge's gap measurement is O(n + m).
- Hurt events that can arrive on worker threads only read cached state or defer their writes through `ServerThreadGate`. Charge sessions are guarded by the `ChargeManager` lock.
- **Dispatch is separate from execution.** `ServerThreadGate.defer` (backed by `runtime/OwnerThreadDispatcher`) runs the work inline on the server thread or queues it from a worker thread: exactly once either way. It returns nothing, so a caller cannot run the work again itself.
  - The lambda handed to `defer` must be the execution body, never the dispatching method. `applyShock` hands off `MoraleShockService.process`, and `adjustGroupMorale` hands off `writeMorale`.
  - If code dispatches itself by mistake, inline nesting stops at 32 levels. The rest is queued and the bug is logged once, so the server does not crash with a stack overflow.
  - `dev-tests/source_contract_checks.py` rejects any `defer` lambda that calls its own enclosing method, and `ServerThreadDispatchSelfTest` covers calls from both the server thread and worker threads.
- Every order packet is validated on the server through `ServerGroupResolver` and `RegimentOrderRegistry`.

## 9. Configuration and migration

`[regiments]` keys:
- `drillEnabled`
- `drillTrainingRateScale`
- `drillHungerPerMinute` (1.5)
- `drillExhaustionPerMinute` (9)
- `drillMaxExhaustion` (70)
- `drillOfficerExpertiseShare` (0.35)
- `commandRange` (32)
- `commandContributionScale` (1)
- `officerExpertiseRateScale`
- `autoAssignOfficers`
- `footChargeImpactDamage`
- `footChargeMoraleShock`
- `routContagionScale`
- `inspectionMinimumFood`

New `[morale]` section: field and rest recovery delay, ceiling and rate; `battleEndSafeSeconds` (120); `pressureScale`; `casualtyShockScale`; `rallySafeSeconds` (8); `threatRadius` (24).

Removed in 0.27.0:
- `trainingEnabled` and `trainingRateScale` (replaced by the drill keys);
- the cavalry pressure keys (folded into the pressure sampler).

Forge's config correction drops removed keys on load and adds new keys with their defaults; every other value is kept. Earlier removals: `[formationDoctrine] enabled`.

Removed in 0.28.0: `allowFieldDrill`, standalone training grounds (`recruits_rts_camera_training_grounds` is no longer read; leftover files are ignored), the drill request packet and every training control in the RTS interface.

Changed in 0.29.0:
- `[hiddenness] blockTargeting` was removed, along with the "concealed by terrain or dense brush" refusal. Attack and bombardment orders are never refused or cancelled because of concealment. Enemy formations still fade in and out with line of sight; that is only visual, and a fading enemy (or its banner) stays clickable.
- No eating in battle. A soldier does not start a meal, and drops one in progress, while he has a target, was hurt by an enemy in the last five seconds, or his regiment is in combat or threatened. The native goal returns the food and shield to their slots.
- Open-ground routes. When the straight line between the endpoints is a proven walkable surface, it is the route. Longer A* routes are smoothed from their far end first, so a long clear run no longer keeps the eight-way grid's kinks.
- Wide mounts and stepped ground. A horse's legs need only a narrow footprint, and its body is tested above step height (nudged up to 0.3 blocks), so a one-block terrace riser beside it no longer invalidates the cell. Cavalry previously found no route over terraces and froze.
- Mounted laggards. A rider within 14 blocks of his slot rides straight at it when the line is proven clear. Otherwise he routes to where the slot will be when he arrives, and is not re-routed until the slot has moved 5 blocks. Catch-up allowance is up to 1.22x, and lateral authority grows with distance. A rider counts as a laggard only beyond 1.25 blocks.
- Recruit deaths no longer produce the vanilla white poof.
- Ye Olde Boomstick (`ye_olde_boomstick`). The musket and rifle count as black-powder guns (64-block passive range, ranged eligibility, accuracy and rate of fire in stats, 7 kg weight); musket balls count as their ammunition. Each musket ball gets the RTS black-powder smoke. Boomstick's own smoke particle is dropped while this mod is installed; its muzzle sparks remain. Musket Rest (moving an idle long gun to the off hand) is not applied to Boomstick guns, because Boomstick has its own shouldered pose.

Administrator debug commands (`/rts training ...`, permission level 3, every use logged): `status`, `start drill|rest` (debug session without a provider), `stop`, `advance <minutes>`, `set|add <capability> <value>`, `reset`, `officer inspect|set <domain> <value>|reset`, `provider`, `diagnostics`, and `test morale|exhaustion <targets> <value>` / `test shock <raw>`. Regiment commands act on the regiment of the recruit you look at.

Saved data:
- Soldier training: entity NBT `RecruitsRTSTraining`, `v = 1`.
- Officer expertise: NBT `RecruitsRTSOfficer`, `v = 1`.
- Assignments and outbox: `recruits_rts_camera_officers`, `v = 1`. Since 0.26.0 each assignment may carry the officer's last verified `name`; older builds ignore it.
- Routing saved data adds a `voluntary` flag; older saves read it as false.
- Battle ledgers: `recruits_rts_camera_battles`, `v = 1` (verified deaths, committed strength, participants, rout episodes).
- Drill sessions and leases are runtime only.
- Officer records carry an `admin` flag; summaries carry a `kind` (`drill` or `battle`).
- Data stamped with a newer version is preserved and never overwritten.
