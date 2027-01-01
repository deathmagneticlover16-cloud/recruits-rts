# Regiment Subtypes (0.31.0, Update 4)

Network protocol: `rts-camera-173`. Client and server must both run 0.31.0.

Every regiment (native Recruits group) has exactly one **subtype**, so its soldiers are of one kind.
- Formations depend on the subtype (see BATTLEFIELD_COMMAND.md §1).
- Subtypes give no stat buffs.
- The native group roster (`RecruitsGroup.members`, unloaded members included) stays the only membership list. RTS adds no second roster and no second group id.

## 1. Taxonomy

The ids are stable and are saved to disk; display names may change later.

| Category | Subtypes (id) |
|---|---|
| Infantry | Swordsmen (`swordsmen`), Axemen (`axemen`), Spearmen (`spearmen`), Halberdiers (`halberdiers`), Shieldmen (`shieldmen`) |
| Pikemen | Pikemen (`pikemen`) |
| Missile Infantry | Archers (`archers`), Crossbowmen (`crossbowmen`), Slingers (`slingers`), Javelinmen (`javelinmen`) |
| Gun Infantry | Handgonners (`handgonners`), Arquebusiers (`arquebusiers`), Musketeers (`musketeers`), Riflemen (`riflemen`) |
| Cavalry | Knights (`knights`), Lancers (`lancers`), Melee Dragoons (`melee_dragoons`), Other Melee Cavalry (`other_melee_cavalry`) |
| Missile Cavalry | Horse Archers (`horse_archers`), Mounted Javelineers (`mounted_javelineers`), Mounted Firearm Troops (`mounted_firearm_troops`) |
| Artillery | Artillery (`artillery`) |
| Logistics | Logistics (`logistics`) |

**Support roles** are officer, signaler/musician and standard bearer.
- They cannot be selected as a subtype.
- They can join a regiment of any type.
- They never resolve an Auto regiment.
- They are not counted as primary fighters for formation readiness or order timing.

The **field marshal** is the player. The player is never a member.

## 2. Group states

| State | Meaning |
|---|---|
| Auto | No subtype yet. The first valid fighter who joins sets it, in the same step. |
| Concrete | One subtype. Only matching fighters, plus support roles, may join. |
| Legacy unresolved | Only for groups from before 0.31: some members cannot be verified or classified yet. |
| Legacy conflict | Only for groups from before 0.31: the existing members are of more than one subtype. |

**Changing the subtype**
- An empty regiment can be switched to any subtype or back to Auto.
- A regiment with fighters in it (including unloaded or unverified ones) cannot.
- The server enforces this as well as the UI.
- A concrete regiment keeps its type when its last fighter leaves.

**Legacy groups**
- They admit no new fighters.
- They resolve by themselves as soon as their verified roster is a single type or empty, for example after Split or after moving soldiers out.

## 3. How a soldier's role is decided

Each soldier's role is assigned when they are admitted and then saved. Changing equipment later never changes their role and never removes them from the regiment.

The steps, in order:

1. **Integration API.** `RegimentSubtypeIntegration.register(RoleAssignmentProvider)`, verified by mod id, can supply a support role or an authorized subtype. This is the only way to get Knights and Melee Dragoons. They are never guessed from equipment.
2. **Config entity override.** `regimentSubtypes.entityOverrides`, for example `"somemod:halberdier=halberdiers"`.
3. **Recruit class and equipment.** Rules are in `SubtypeRules.classify`:
   - Captains and Commanders → officer. Messengers → signaler. Siege engineers → artillery.
   - Nomads → horse archers. A firearm makes them mounted firearm troops; a javelin makes them mounted javelineers.
   - Horsemen, or any mounted foot soldier:
     - lance → lancers;
     - bow, crossbow or sling → horse archers;
     - javelin → mounted javelineers;
     - firearm → mounted firearm troops;
     - melee weapon → other melee cavalry.
   - Shieldmen → shieldmen.
   - Bowmen and crossbowmen → their missile weapon. Muskets and rifles map to the gun subtypes.
   - Foot recruits → their weapon: sword, axe, spear, pike, halberd, javelin, sling or gun.
   - A soldier is **unresolved** if their weapon is unknown, they have no weapon, or their entity is unknown. Unresolved soldiers cannot join a regiment.

**How weapons are recognised** (`WeaponClassifier`), in order:
1. config `regimentSubtypes.itemOverrides`, for example `"epic_knights:pike=pike"`;
2. the item tag `recruits_rts_camera:subtype/<class>`. An item with two such tags is a conflict and is treated as unknown;
3. Musket Mod;
4. Ye Olde Boomstick;
5. the supported Dark Ages javelin;
6. the Epic Knights `LanceItem`;
7. the fixed Epic Knights table (`EpicKnightsWeapons`, see below);
8. whole-token matching on the item id. "spike" is not a pike and "spearmint" is not a spear;
9. vanilla crossbow, bow, sword and axe.

**Epic Knights** (since 0.32.1). All 343 weapons of Epic Knights 10.15 and its add-ons (Addon 2.6,
Antique Legacy 1.13, Dark Ages 1.1, Slavic Armory 2.1, Thirty Years War 1.3) have a fixed class, in
every material tier (the `iron_`, `steel_`, `baroque_steel_` … prefix is ignored). Tested against the
item lists of those jars (`dev-tests/EpicKnightsWeaponsSelfTest.java`).

| Class | Epic Knights weapons |
|---|---|
| Pike | pike, sarissa |
| Spear | ahlspiess, ranseur, boar spear, partisan, short spear, military fork, pitchfork, goedendag, antique spear, doru, triarii spear, retiarius, rogatina, winged rogatina, Dark Ages spears |
| Halberd | halberds (incl. concave, French, Swiss), pollax, English and Italian poleaxe, billhook, glaive, guisarme, Welsh guisarme, voulge, fauchard, bardiche, Lochaber axe, Lucerne hammer, hammer spear, war scythe, two-handed evening star, rhomphaia |
| Lance | chivalry lance, lance |
| Axe | battle, broad, Dane, francisca, gallowglass, war and Rus axes, Dark Ages axes |
| Sword | all swords, sabres, messers, seaxes, rapiers, daggers, the sickle; and maces, morning stars, war hammers, clubs and the crow's beak (there is no blunt-weapon subtype, as before) |
| Javelin / Bow / Crossbow | Dark Ages javelin / longbow / heavy crossbow |
| Musket | Thirty Years War matchlock musket |
| Pistol | wheellock pistol: mounted men with it are Mounted Firearm Troops; on foot it maps to no gun subtype |

Not weapons: the blacksmith hammer and the eagle standards. Config overrides and item tags still win.

Soldiers already in a regiment keep their recorded role; the table applies the next time a soldier
joins a regiment. For example, an existing swordsmen regiment holding concave-halberd men stays as
it is until those men are reassigned.

## 4. Where membership is enforced

All paths use one policy, `SubtypeRules.admit`. The rejection text has the form **"Pikemen cannot join a Spearmen regiment."** A refusal leaves the soldier where they were.

| Native path | Gate |
|---|---|
| Assign one recruit (`MessageGroup`) | checked before the native code removes them from their old group |
| Assign Nearby Recruits | reimplemented: nearest first, then by UUID; eligible recruits join; one action-bar report ("3 assigned, 2 refused: …") |
| Merge | all or nothing; mixed or mismatched merges are refused and both groups stay unchanged |
| Split | both children keep the parent's type; children of a legacy group resolve from their own soldiers |
| Hire, spawn egg, companion promotion, other `addMember` callers | `RecruitsGroupsManager.addMember` gate; a refused hire still hires the recruit, but without a regiment |
| Spawn eggs (including copied ones) | the egg adds the member before the recruit is in the world. Since 0.32.1 that admission is parked and decided one tick after the recruit joins, from his real equipment (it used to be refused as "not loaded", dropping the regiment) |
| Group create/edit packet | a brand-new group cannot arrive with members; removing a group drops its subtype data |
| Settlements and other mods | through the same native `addMember` / `MessageGroup` paths |

Nothing scans members every tick.
- Roles are recorded when a soldier is admitted.
- Old members without a recorded role are classified once, when they next load.
- Data for vanished groups and non-members is pruned every 5 minutes.

## 5. Native group editor

The Recruits "Add New Group" / "Edit Group" screen gets one new full-width row, **Subtype: …**.
- The row sits directly under *Assign Nearby Recruits* and above *Add/Save* and *Cancel*.
- The panel grows by one row. The bottom buttons and the bottom border move down; the native background is reused.
- No new screen, sprite or texture is added.

Clicking the row opens a compact list inside the same screen:
- Auto, then each category heading with its subtypes. Headings cannot be selected.
- The list scrolls with the mouse wheel. Clicking outside closes it.

The choice is a draft:
- it is sent only when you press the native **Add** or **Save**;
- **Cancel** discards it;
- the server decides, and the row then shows the server's state.

When the row is disabled (grey):
- the regiment still has fighters: the tooltip says it must be empty first;
- legacy groups: the tooltip explains the conflict or what is still unverified.

## 6. Persistence and sync

- `RTSRegimentSubtypeSavedData` (`recruits_rts_camera_regiment_subtypes`, overworld, schema 1) stores group UUID → state/subtype and recruit UUID → role.
- Unknown ids from a newer or older build load as legacy unresolved; they never crash.
- Migration runs once when the server starts and is idempotent.
- The client receives `GroupSubtypeSyncPacket` after every native group broadcast and at login.
- The client cache is cleared on disconnect.

## 7. Known limitations (not verified in game)

- No recruit type produces Logistics yet. It can still be chosen for an empty regiment.
- Musician is reserved. The Messenger maps to signaler. Standard bearers are item-based (morale banner) and count as ordinary fighters, as before.
- Knights and Melee Dragoons need an authorized assignment from an integration.
