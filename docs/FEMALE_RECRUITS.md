# Female Recruits (Wildfire's Female Gender Mod support)

Since 0.32.0 (any armor since 0.32.1). **Active only when Wildfire's Female Gender Mod (`wildfire_gender`) is installed.**
Without it nothing changes and no Wildfire classes are touched. RTS reaches Wildfire by reflection,
so no Wildfire jar is bundled and no hard dependency is declared.

## Why RTS draws it itself

Wildfire only draws and simulates players (its layer is a `PlayerModel` layer, its physics takes a
`Player`). Recruits are drawn by the Recruits human renderer, and most of them by the built-in GPU
crowd renderer, which skips vanilla render layers altogether. So RTS draws the figure in both paths:

* **Crowd renderer (GPU):** `female/client/CrowdFigures` adds chest meshes skinned to the body
  bone. They share meshes per size bucket (0.025 steps) and texture, so a large army adds only a
  handful of instanced batches.
* **Vanilla renderer:** `female/client/RecruitFigureLayer` is added to every `RecruitHumanRenderer`
  (addon subclasses included). It is used whenever a recruit is not instanced: selected/outlined,
  beyond crowd range, or with the crowd renderer off.

The geometry (`RecruitFigureGeometry`) is RTS's own: per side one 4x5 box, hinged at the top front
edge of the chest and tilted forward. Its front face samples the same chest cells of the skin
texture that the body uses, as Wildfire's does, so shirts, the team/biome/companion cloth layers and
armor textures line up with **no new textures**. It is static: no breast physics.

## Who is female, and what size

Derived from each recruit's UUID with the synced server config, so every player sees the same
soldier the same way and nothing is stored or sent (`female/RecruitBodyMath`, pure, tested by
`dev-tests/RecruitBodyMathSelfTest.java`).

Size is a bell curve (normal distribution) cut off at `minSize`/`maxSize`, on Wildfire's 0.0–0.8
scale. With the defaults (average 0.55, spread 0.09, range 0.33–0.80), measured over 200,000 UUIDs:

| | |
|---|---|
| within 0.09 of average | ~69% |
| near the smallest (< 0.36) | ~1% |
| near the largest (> 0.77) | ~0.5% |

The floor is kept well above zero on purpose: a flat result would look like a male soldier.

## Armor

Follows Wildfire's armor rules through its `IGenderArmor` API (including per-item configs other mods
register):

* no chestplate, or something Wildfire says does not cover the chest: the figure in skin and clothes;
* a covering chestplate: drawn over the armor with the armor's own texture (dyed leather keeps
  its color and overlay) at the same size as bare, or not at all with `showInArmor = false`;
* armor Wildfire marks as always hiding the chest: flat.

Since 0.32.1 this works for **any** armor model, as in Wildfire itself. RTS reads the chest face of
the model the armor actually renders with (`ChestFace`): it renders the torso part into a capture
buffer and keeps the largest flat, forward-facing plate, then builds the shape on that plate, with
that plate's position and texture cells. Vanilla armor, Epic Knights armor (including models such as
the winged hussar plate, whose texture layout differs) and generated uniform models all get a shape
in their own material. If a model has no usable plate, the standard armor layout is used. Armor trims,
enchantment glint and Epic Knights surcoat decorations are not drawn on the shape.

Until 0.32.2 the shape was flattened to 70% over armor. Seen in a real client, that flattened shape
in the plate's own texture could not be told apart from the plate, so armored recruits looked flat.
It is now full size over armor, as in Wildfire.

The config carries the realism note: in real period armor a woman's figure would hardly show, but
Minecraft's models need some visible cue.

## Sound

With `hurtSounds = true` and Wildfire installed on the **server**, female recruits use Wildfire's
female hurt sound (shield blocks keep the block sound; recruits shown as villagers keep theirs).
Death cries are unchanged (Wildfire ships no female death sound).

## Config (`recruits-rts-camera-server.toml`, section `femaleRecruits`)

| Key | Default | |
|---|---|---|
| `enabled` | true | master switch (still needs Wildfire installed) |
| `femaleShare` | 0.50 | share of human-looking recruits who are women |
| `averageSize` | 0.55 | bell-curve centre, Wildfire scale 0–0.8 |
| `sizeSpread` | 0.09 | bell-curve standard deviation |
| `minSize` / `maxSize` | 0.33 / 0.80 | hard limits |
| `showInArmor` | true | draw the shape over covering chestplates |
| `hurtSounds` | true | Wildfire female hurt sound |

## Known limits

* Faces and skins are the existing Recruits skins. Female faces would need textures made by the
  author; none are generated.
* Only human-looking recruits: recruits shown as villagers, and villagers, are not affected.
* No breast physics, no Wildfire per-player options (those configure the local player only).
* Leggings draw their waist piece over the lower torso; the figure still shows above it, as on
  Wildfire players.
