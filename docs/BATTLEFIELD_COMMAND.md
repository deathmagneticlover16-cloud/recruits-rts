# Formations and Battlefield Command (0.30.0, Update 3)

Network protocol: `rts-camera-172` (client and server must both run 0.30.0).

## 1. Specialized formations

Specialized formations are shapes the server only grants to a regiment that can form them.
One server rule (`SpecializedFormationRules` + `SpecializedFormations`) decides eligibility for
the menu button, for the request, again at delivery, and for the snapshot sent to the client
(`GroupBattleSnapshot.formationEligibility`, bit 1 = Cavalry Wedge, bit 2 = Spear Hedge). The
client never guesses: the command bar shows the button only when the server bit is set.

| Formation | Eligible when | Shape |
|---|---|---|
| Cavalry Wedge | more than half the regiment mounted | unchanged from earlier versions |
| Spear Hedge | on-foot spear carriers ≥ `spearHedgeMajority` (default 70%) of the regiment, and at least one full front rank | compact block of 2–4 ranks (≤12 men: 2, ≤60: 3, else 4), spearmen take the front slots |

* A spear is any main-hand item in the tag `recruits_rts_camera:spears`, or whose id contains
  `spear`, `pike`, `partisan` or `sarissa`. Halberds, glaives, javelins and lances are not spears.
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

Lateral deviation is 0.55× the depth deviation, scaled by file width. Rank depth and file width
come from the formation's own slot spacing, so mounted and loose formations scale naturally.
A Discipline change is re-sampled every 2 s and the ranks re-dress gradually. Column transit,
vehicles and siege crews (which use their own controllers) are unaffected.
Toggle: `specializedFormations.disciplineIrregularity`.

## 3. Order transmission

Every order to a regiment is carried from the regiment (its officer, else the centre of its
loaded men) to the commander's body, then the regiment reacts:

* transmission = `min(maxTransmissionSeconds, minTransmissionSeconds + distance / blocksPerSecond)`
  (defaults 0.4 s, 24 blocks/s, cap 11 s; 100 blocks ≈ 4.6 s, 150 blocks ≈ 6.7 s);
* reaction = `2.4 − 1.9 × Discipline/100` s, ×0.7 with the officer present, +0.5 s if the
  regiment's cohesion is below 0.4, clamped to 0.25–3.0 s, × `reactionScale`.
  Discipline 80 with an officer ≈ 0.6 s; Discipline 30 without ≈ 1.8 s.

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
maxTransmissionSeconds = 11.0  # 1–30
reactionScale = 1.0            # 0–3

[officerWithdrawal]
enabled = true
moraleBandAboveRout = 12.0     # 2–15
confirmSeconds = 8             # 4–30
minLossFraction = 0.2          # 0.05–0.8

[specializedFormations]
spearHedgeMajority = 0.7       # 0.5–1.0
disciplineIrregularity = true
```

Removed client options: `advisorVoices`, `advisorSubtitles`.

## 9. Not changed

No new order type, no new statistics, no messengers, no voice or generated assets.
