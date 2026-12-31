# Formations and Battlefield Command (Update 3, revised in 0.31.0 / Update 4)

Network protocol: `rts-camera-173` (client and server must both run 0.31.0).

> **Update 4 changes in this document:** formation eligibility now depends on the regiment
> subtype (see [REGIMENT_SUBTYPES.md](REGIMENT_SUBTYPES.md)); new Pike Block; Spear Hedge
> marches at 0.75x with front-rank shields; irregularity is collision-safe; order delays are
> proportional to regiment size; a new move always replaces the active one.

## 1. Specialized formations

Specialized formations are shapes the server only grants to a regiment that can form them.
One server rule (`SpecializedFormationRules` + `SpecializedFormations`) decides eligibility for
the menu button, for the request, again at delivery, and for the snapshot sent to the client
(`GroupBattleSnapshot.formationEligibility`, bit 1 = Cavalry Wedge, bit 2 = Spear Hedge). The
client never guesses: the command bar shows the button only when the server bit is set.

Eligibility counts only **primary fighters** (assigned officers and other support roles are
excluded) and requires the regiment's server-assigned **subtype** plus real equipment.
Auto, legacy and all other subtypes get no specialized formation.

| Formation | Subtype | Readiness | Shape |
|---|---|---|---|
| Cavalry Wedge | Knights, Lancers, Melee Dragoons, Other Melee Cavalry | more than half mounted now | unchanged |
| Spear Hedge | Spearmen | real spears ≥ `spearHedgeMajority` (70%) and at least one full front rank | compact 2–4 ranks, spearmen in front |
| Pike Block | Pikemen | real long pikes ≥ `pikeBlockReadiness` (70%) and at least one full front rank | ordered close block of 3–6 ranks (≤24: 3, ≤80: 4, ≤200: 5, else 6), pikemen in front |

* Spears and pikes are recognised by the subtype weapon classifier (config override, item tag
  `recruits_rts_camera:subtype/spear` / `subtype/pike`, built-in mod support, then whole-token
  id matching). The old `recruits_rts_camera:spears` tag is still honoured for spears.
  Halberds, glaives, javelins and lances are neither.
* **Spear Hedge pace:** a regiment in Spear Hedge moves at `spearHedgePace` (0.75x) of its
  ordinary pace. The factor is applied once, to the formation-centre step
  (`RTSMovementBoostManager.formationPaceFactor`), and the same value appears in the modifier
  row as *Spear Hedge: Mobility −25%*. It does not stack with anything else.
* **Spear Hedge shields:** members in the hedge's front rank who carry a real shield raise it
  (ShieldTactics), lowering it only for the moment of a strike. Nobody else is affected.
* **Pike Block bracing** goes through the same charge framework as the hedge: a defender with a
  real pike counts pike-carrying neighbours of his regiment within 3.4 blocks, still and facing
  the same way (4 = full support). No reach or attack bonus, no subtype stat buffs.
* A remembered specialized formation the regiment no longer qualifies for (older save, changed
  subtype, pikes lost) falls back to Line (Square for the wedge) instead of being reapplied.

* Dragging a frontage keeps a specialized formation's shape (it only re-positions it).
* An ineligible request is refused immediately: `[Order refused] Name: Not enough spears`.
* `FormationKind.SPEAR_HEDGE` is appended after `CAVALRY_WEDGE`; no existing ordinal moved.
  The ordinary formation cycle never selects a specialized formation.
* There is **no hedge bonus flag**. A charge into a hedge is resisted because of geometry:
  `ChargeManager.spearSupport` counts spearmen of the same regiment within 2.6 blocks, standing
  still, facing the same way and not ahead of the defender (up to 3). That support raises an
  existing brace (`ChargeImpact.supportedBrace`) and charge resistance by up to 35%. It never
  applies on the flank or rear and never creates a brace where the defender has none, so a
  hedge caught moving, out of order or from the side has no advantage.
* Rank refill (`refillVacancy`) is unchanged.

## 2. Discipline irregularity

Each soldier gets a fixed (UUID-hashed) offset from his slot, applied only to the position the
controller drives him to. The canonical slot used for assignment and refill is unchanged, and
cohesion is measured against the same desired position, so a steady levy is not reported
as disordered.

| Discipline | Depth deviation (fraction of rank depth) |
|---|---|
| 30 | ≈ 0.34 |
| 60 | ≈ 0.13 |
| 90 | ≈ 0.015 |
| 95+ | ≈ 0 |

Lateral deviation is 0.55× the depth deviation, scaled by file width.

**Collision safety (Update 4).** Each axis amplitude is additionally clamped to
`(spacing − footprint − clearance) / 2`, with the footprint the widest body or mount in the
formation and `plannedClearance` (0.12 blocks). Neighbours can approach by at most twice the
amplitude, so adjacent men always keep footprint + clearance and never stand inside each
other; where the spacing is too tight, the line simply stands straight. Constant work per
soldier, no neighbour scans; rank refill is untouched. Rank depth and file width
come from the formation's own slot spacing, so mounted and loose formations scale naturally.
A Discipline change is re-sampled every 2 s and the ranks re-dress gradually. Column transit,
vehicles and siege crews (which use their own controllers) are unaffected.
Toggle: `specializedFormations.disciplineIrregularity`.

## 3. Order transmission

Each order to a regiment has two parts:

* **distance** — zero within `communication.orders.localRadius` (48 blocks) of the commander's
  body, then `blocksPerSecond` (40), capped at `maxDistanceSeconds` (6 s);
* **coordination** — proportional to the regiment's authoritative primary strength (the native
  roster minus support roles, loaded or not), from a piecewise-linear curve:

| Men | without officer | with officer |
|---|---|---|
| 25 | 0.2 s | 0.2 s |
| 75 | 1.2 s | 0.8 s |
| 150 | 2.5 s | 1.5 s |
| 300 | 5.0 s | 3.0 s |
| 500 | 8.0 s | 5.0 s |

The variable part above the 0.2 s floor is scaled by Discipline (×1.15 at 0, ×1.0 at 50,
×0.85 at 100), by order complexity (simple orders such as Halt / Hold fire ×0.6, formation
changes, charges and routes ×1.15) and by disorder (×1.15 below 0.4 cohesion). The total is
capped at `maxDelaySeconds` (20 s). Each regiment of a multi-regiment order is timed
independently. Orders due in under 0.6 s are not written to the command log or shown with a
clock. Officer reports keep the Update 3 transmission timing below.

* report transmission = `min(maxTransmissionSeconds, minTransmissionSeconds + distance / blocksPerSecond)`
  (defaults 0.4 s, 24 blocks/s, cap 11 s).

Rules:

* Orders are immutable intents scheduled on the server tick. On delivery they are revalidated
  (same dimension, still yours, men loaded, not routing or withdrawing, order still valid).
* A newer order supersedes a pending one on the same channel only (movement, formation, facing,
  spacing, fire, pace, mount, skirmish, stance). Re-issuing an identical order coalesces and
  keeps its timer.
* Multi-regiment orders are planned at issue (sub-lines, offsets and pivots are fixed then), so
  each regiment executes its own part of the original plan whenever its order arrives.
* Rout > withdrawal > player orders: a regiment that breaks or withdraws loses its pending orders.
  Logout, server stop and a dimension change discard pending orders ("Commander out of contact").
* Orders that are already invalid when issued (routing, withdrawing) are refused immediately.
* Selection, camera, UI and internal actions are never delayed.
* **A delivered move always replaces the active movement (Update 4).** Every accepted movement
  replacement advances the regiment's movement generation; queued route searches and
  per-soldier path jobs carry the generation they were started for and are discarded, without
  writing a route, once it is no longer current (the scheduler frees their slot at once). A
  refused order (out of range, unloaded destination, routing) changes nothing: the current
  route and attack are only cancelled after the new order has been validated.
* Stance changes (aggressive / neutral) go through transmission too; the old direct
  `MessageAggro` path and the Order Relay bridge are gone.

Toggle: `communication.enabled = false` delivers every order immediately (still revalidated).

## 4. Visualization

* A regiment card with an order in transit shows the vanilla clock and a countdown (green while
  the regiment is preparing). Hover: `ORDERS IN TRANSIT`, e.g. `Charge — in transit (4s)`.
* In transit, the order's route is drawn dashed; once received it turns solid. The regiment's
  previous active route stays drawn until the new order executes.

## 5. Command log (top left)

Up to 6 lines, one per command, updated in place, fading 6 s after settling:

* `[Order sent] 1st Spears: Hold` (gold)
* `[Acknowledged 2/4] 4 regiments: Hold` (green), finally `· 1 refused (Routing)`
* `[Order refused] 1st Spears: Routing` (red)

Critical events (once per episode, delayed like reports): `[Broken] X is routing`,
`[Rallied] X`, `[Commander fallen] Officer of X`, `[Destroyed] X` (only when every soldier
is verified dead; unloading never counts), `[Withdrawing] X — officer's decision`.

## 6. Officer reports

The static advisor (voices, Latin portrait, settings) is removed. Reports come only from the
real assigned officer, alive and present, under his own name, as text with a live portrait in
the upper right. They are delayed by the same transmission and have no incoming indicator.

Reports: wavering, outflanked, cannot hold, ammunition low, exhausted, engines attacked,
enemy line broken, rallied, withdrawing. Each has its own cooldown; the queue holds 4 and shows
the most urgent first. Client toggle: Commander settings, `Officer Reports: ON/OFF`.

## 7. Officer-initiated withdrawal

An officer withdraws his regiment on his own only when **all** of these hold continuously for
`confirmSeconds` (default 8 s), with no randomness, at most once per battle:

* the battle is active, an officer is present, the regiment is not already routing or withdrawing;
* it is wavering, with morale between the rout line and `rout + moraleBandAboveRout` (default 12);
* morale pressure is rising, losses ≥ `minLossFraction` (default 20%) with a loss in the last 20 s;
* it is at a disadvantage (outnumbered, flanked or cohesion < 0.5) and has an escape (not encircled).

When the conditions first hold, the officer reports "cannot hold"; if they persist, the regiment
withdraws through `RoutedGroupManager` (origin `OFFICER_INITIATIVE`). Any improvement resets
the clock.

Inspect: look at a recruit and run `/rtsofficer withdrawal` (permission 2) for every condition,
the confirmation clock and the escape origin.

## 8. Configuration (`recruits-rts-camera-server.toml`)

```toml
[communication]
enabled = true
minTransmissionSeconds = 0.4   # 0.0–3.0
blocksPerSecond = 24.0         # 5–200
maxTransmissionSeconds = 11.0  # 1–30  (officer reports and alerts)

[communication.orders]
localRadius = 48.0
blocksPerSecond = 40.0
maxDistanceSeconds = 6.0
coordinationAnchors = ["1=0.2", "25=0.2", "75=1.2", "150=2.5", "300=5.0", "500=8.0"]
officerCoordinationAnchors = ["1=0.2", "25=0.2", "75=0.8", "150=1.5", "300=3.0", "500=5.0"]
simpleOrderFactor = 0.6
complexOrderFactor = 1.15
maxDelaySeconds = 20.0

[officerWithdrawal]
enabled = true
moraleBandAboveRout = 12.0     # 2–15
confirmSeconds = 8             # 4–30
minLossFraction = 0.2          # 0.05–0.8

[specializedFormations]
spearHedgeMajority = 0.7       # 0.5–1.0
disciplineIrregularity = true
plannedClearance = 0.12        # 0–1
pikeBlockReadiness = 0.7       # 0.3–1.0
spearHedgePace = 0.75          # 0.3–1.0

[regimentSubtypes]
itemOverrides = []             # "namespace:item=pike"
entityOverrides = []           # "namespace:entity=archers"
```

`reactionScale` was removed in 0.31.0 (replaced by the size curve).

Removed client options: `advisorVoices`, `advisorSubtitles`.

## 9. Not changed

No new order type, no new statistics, no messengers, no voice or generated assets.
