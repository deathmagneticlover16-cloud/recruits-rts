# Individual regiment inspection (0.26.0)

Hover a supported row in the regiment inspector (the mid-right statistics panel) and every applicable, client-loaded soldier of **that regiment** gets a coloured outline and a small label above their head.

Moving off the row clears both in the same frame. No click, key or toggle is needed. Inspection is display only and changes no gameplay value.

## 1. The outline is Minecraft's own outline pass

The outline is vanilla's entity-outline pass: the same full-body silhouette a spectral arrow produces. It follows the animated model, armour and held items, as far as the vanilla pass draws them.

- `client/RTSOutlineRegistry` is the single client-side owner of RTS outlines. It answers one question per entity: `outlineColor(uuid)`.
  - Priority, highest first:
    1. inspection (the diagnostic colour, or gold for the officer);
    2. ordinary selection (yellow, only in the ENTITY_GLOW or BOTH selection modes);
    3. nothing.
  - Inspection works in every selection mode, including GROUND_MARKERS and OFF.
- `mixin/MinecraftSelectionGlowMixin` forces `Minecraft.shouldEntityAppearGlowing` to `true` only when the registry returns a colour. It never forces `false`, so vanilla Glowing and other mods' glow behave normally.
- `mixin/EntityTeamColorMixin` returns that same colour from `Entity#getTeamColor`, client side only, and only for entities RTS outlines. Scoreboard teams, allies, banners and faction colours are never modified.
- Both mixins remain in the `client` section of the mixin config.
- Removed: the legacy local glowing-flag mutation and its restore path in `RTSCameraController` (`setGlowingTag` and the `GlowState` record). Entity-data sync used to overwrite that flag, and it competed with the render hook.
- RTS never applies the Glowing effect, writes glow metadata, changes teams, sends effect packets or persists inspection state.

Colours, used for the outline, the label border and the label text:

| Status | RGB |
| --- | --- |
| Healthy / adequate | `0x55FF55` |
| Warning | `0xFFFF55` |
| Critical | `0xFF5555` |
| Officer | `0xFFAA00` |
| Unavailable (label only, no outline) | `0xAAAAAA` |

"Not applicable" soldiers, such as melee men in Ammunition mode, get no outline and no label.

## 2. Interaction and state

**Hover resolution:**
- `CommanderOverlay.renderInternal` resolves the hovered row once per frame and always calls `RegimentInspectionState.updateHover(group, field)`, including on every early return.
- It hit-tests the bounds that this frame recorded in `CommanderUiRegistry` for the regiment the inspector is showing. Hover areas therefore follow UI scale and layout, and multi-select never highlights other regiments.
- With chat open, only the pass that actually draws the inspector decides the hover, so the state cannot flip between frames.

**State ownership:**
- `client/RegimentInspectionState` is the single client owner. It holds the group, field, generation, the validated snapshot and the visual state.
- Its pure core is `client/InspectionSessionCore`, which is unit tested:
  - A change of group or field bumps the generation and drops all visuals immediately.
  - Late or foreign reports are ignored.
  - Chunked snapshots publish only when complete; the previous complete snapshot stays visible meanwhile, so refreshes do not flicker.
  - If no frame reports a hover for 150 ms (panel hidden, RTS left, a screen opened), inspection ends.
  - Snapshots older than 2 s are dropped.
  - Inspection also ends on logout, level unload or dimension change, and when RTS mode stops.

**What gets outlined:** only owned, client-tracked recruits whose current group equals the inspected group, matched by UUID.

**Labels:**
- `client/InspectionLabelRenderer` draws them in the existing tactical world-render pass.
- Each label is anchored 0.7 blocks above the interpolated hitbox top, clear of tall helmets, and the icon-and-text stack grows upward from there, so the distance-scaled label never sinks into a helmet. Mounted soldiers follow the rider.
- Labels face the camera, keep a clamped on-screen size, and are culled by the frustum and beyond 192 blocks. The outline stays visible regardless.
- Since 0.27.0 a label is a vanilla icon of about 10 px centred above short, shadowed text in the diagnostic colour. There are no plates, backgrounds or custom textures (the old `textures/gui/inspection/*.png` files were removed).
- Morale is text only, and the officer label has no icon.
- They are drawn in two batched passes through the vanilla buffer source: icons, then text.

## 3. Fields, sources and thresholds

All thresholds are provisional display bands defined in `regiment/InspectionPolicy`. They do not affect any mechanic.

| Row (UI id) | Icon | Value shown | Source | Green / Yellow / Red |
| --- | --- | --- | --- | --- |
| Food per man (`stat.food_supply`) | vanilla bread | food items carried | load sampler (`TroopStatService.calculateLoad`): same item count as the regiment average, food weight from the same `stackWeight` pass | adequate / enough food but the surplus is a burden / below the minimum |
| Experience (`stat.experience`, new row) | experience bottle | index 0-100 | cached acquired training (`SoldierStats.training`) | ≥ 50 / 15-49 / < 15 |
| Encumbrance (`stat.encumbrance`) | vanilla iron ingot | % of capacity, unclamped | `carriedWeight / capacity` with `Encumbrance` categories | Light / Moderate, Heavy or over 100% / Overburdened |
| Ammunition (`cond.ammunition`) | vanilla arrow | compatible reserve, plus "+1 loaded" for a charged crossbow | load sampler, compatible with the carried weapons | ≥ 8 / 1-7 / 0; men who cannot shoot are not applicable |
| Exhaustion (`cond.exhaustion`) | vanilla slowness effect | % | exhaustion owner's per-soldier store | Fresh / Winded or Tired / Exhausted (32, 58, 82 from `ExhaustionStages`) |
| Morale (`cond.morale`) | none (text only) | native morale | the recruit's own morale and routing state | ≥ 45 / below the wavering line (45) / below the rout line (20) or routing |
| Protection (`stat.protection`) | vanilla iron chestplate | rating | `Capability.PROTECTION` from the capability pipeline | ≥ 50 / 20-49 / < 20 |
| Cohesion (`cond.cohesion`) | vanilla lead | slot deviation in blocks, or "Isolated" / "In body" | per-member output of the cohesion sampling pass (`CohesionMath.MemberGeometry`) | within tolerance / beyond tolerance / beyond 3× tolerance or isolated |
| Officer (`hover.officer`) | none | name in gold | RTS officer assignment (`RTSOfficerSavedData`) | gold outline on the assigned officer only |

**Food:**
- The minimum supply is `regiments.inspectionMinimumFood` (default 8, the code's long-standing "eight remain practical" ration).
- A ration is necessary, so only food carried **beyond** the minimum can be blamed.
- The surplus is a burden when removing its share of the measured food weight would drop the encumbrance category, or lower the real movement penalty by at least 2 percentage points (`MATERIAL_FOOD_PENALTY`, using the configured penalty cap).
- Shortage (red) always wins over a burden.
- With encumbrance disabled, food is never called a burden.
- A man carrying an adequate ration who is overloaded by armour stays green here; the Encumbrance mode shows his real problem.

**Experience index:**
- `100 · Σ min(training, 45·relevance) / Σ 45·relevance`, summed over trainable capabilities that are relevant to the soldier's current role and available to him.
- Irrelevant capabilities (for example missile training for infantry) are left out rather than counted as zero.
- The row shows the average of the same per-man index. It is not native XP and not a combat modifier.

**Ammunition:**
- The sampler now counts only ammunition that matches the carried weapons: cartridges for musket guns, arrows and fireworks plus "bolt" items for crossbows, arrows for bows, the javelins themselves for throwables, and tridents for tridents.
- Ranged recruit classes whose weapon belongs to an unknown optional mod keep the earlier count of all recognised ammunition.
- The regiment Ammunition row uses the same count.

**Cohesion:**
- The values come from the cohesion sampler's existing pass, using the same activity tolerance and isolation grid.
- Regiments without formation slots are never measured against stale slots: only isolation is reported, as a word.

**Unavailable data:** a cached sample older than 40 ticks reports "unavailable" (grey label, no outline). Routing soldiers are not stat-sampled, so their stat-derived fields show unavailable, while Morale and Exhaustion still show real values.

## 4. Officer row

The inspector shows exactly one officer line:

| Case | Line |
| --- | --- |
| Officer assigned, name known | `Officer: <name>` (ellipsized; the tooltip shows the full name, plus "not currently loaded" when that applies) |
| No officer assigned | `Officer: None` |
| Officer assigned, name never sampled | `Officer: (unknown)` |

- Expertise, training status, dynasty and the CV tooltip were removed from the panel, and its height and hit areas were recalculated.
- The group report now carries `OfficerView(officerId, name, loaded)`, resolved from the RTS assignment authority. The officer's last verified name is persisted with the assignment (optional `name` tag) and cleared on death, reassignment or clearing.
- Officer expertise, training, Settlements receipts and persistence are unchanged and stay on the server.
- Hovering the row outlines the assigned officer gold and shows the name above them, only while that officer is loaded, alive and in the regiment.

## 5. Network

| Packet | Direction | Purpose |
| --- | --- | --- |
| `InspectionRequestPacket` | PLAY_TO_SERVER | action START, REFRESH or STOP; group UUID; field; generation |
| `InspectionReportPacket` | PLAY_TO_CLIENT | sent only to the requester; header, then entries |

`InspectionReportPacket` details:
- Header: group, field, generation, sequence, chunk index and chunk count.
- Each entry: recruit UUID, status, value and flags (about 22 bytes).
- Chunks hold 256 entries, up to 32 chunks (8192 men). A 300-man regiment fits in two chunks of under 8 KB each.
- Decoding bounds every count before allocating.

**Server: `server/RegimentInspectionService`**
- Each player has one subscription. START replaces the previous one and pushes a snapshot immediately.
- The server pushes every 6 ticks (about 3.3 per second). The client refreshes every second, and the server times out after 60 ticks without a refresh.
- Requests are limited to 12 per second per player.
- Authority is checked on START and before every push:
  - the player has RTS permission and is in RTS mode;
  - the player owns the group in the native group registry;
  - the field is valid.
- Members must be owned by the requester and currently in the group.
- Values come from cached samples only: no inventory rescans, no stat sampling, no entity writes.
- Subscriptions end on logout, dimension change and server stop.
- Packet handlers already run on the server thread, so nothing is re-dispatched (see `ServerThreadGate`).

Officer mode needs no member data. It uses the owner-only group report, which now also carries the regiment's average Experience.

The protocol is now `rts-camera-171` (0.28.0 replaces the drill activity fields with the modifier row).

## 6. In-game verification (pending)

These need a real client and have **not** been verified in game yet. 0.27.0 adds: check that labels show the vanilla icon above the shadowed text, with no plate, that morale shows text only, and that labels stay legible over bright terrain.

1. **Food per man:** hover it with a mixed regiment (8 bread; 38 food with a moderate kit; 2 food; no food plus heavy armour; 8 food plus heavy armour). Expect green, yellow, red, red and green, with bread icons and real counts.
2. **Other rows:** hover each of the other seven rows and check the colours against the table above. Melee men in Ammunition mode must have no outline.
3. **Large regiment:** a 300-man regiment shows every loaded member, with no truncation.
4. **Scope:** with two regiments selected, only the shown one glows. Allies, enemies and other players see nothing.
5. **Fast hover changes:** sweep quickly across rows, regiments, the panel background and the world. Nothing should linger or flicker.
6. **Selection modes:** test GROUND_MARKERS, ENTITY_GLOW, BOTH and OFF. In each, inspection should glow and normal selection should return afterwards. A vanilla spectral-arrow glow on an unrelated mob must keep its own colour.
7. **Outline shape:** compare a recruit's outline with a mob hit by a spectral arrow. Both should be model-shaped. Check armour, moving soldiers, adjacent soldiers in different colours and a mounted officer.
8. **Officer line:** check no officer, a loaded officer, a long name, an unloaded officer, a dead officer, a reassigned officer, and a second commander who is not assigned. Only the assigned officer glows gold.
9. **Live updates:** while hovering, eat food, shoot, transfer a soldier, change armour, mount or dismount. The labels should update within about 0.3 s.
10. **Lifecycle:** exit RTS, hide the statistics panel, open an inventory, change dimension, log out, then join another server. Every visual should return to normal.
