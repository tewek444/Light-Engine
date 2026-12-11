Light Engine (NeoForge 1.21.1)
==============================

Per-block light radius (up to 255, effective cap 48) and true colored light.

How colored light works (Alpha5)
--------------------------------
The vanilla light engine still propagates brightness (async, correct
occlusion). Light Engine adds the hue on top, per vertex:

* every colored emitter in range contributes its color in linear light,
  weighted by intensity, so overlapping lights mix additively and smoothly;
* the vanilla lightmap is replicated on the CPU, so only the *block-light*
  part of a surface is recolored — moonlight and daylight stay vanilla, there
  is no hard edge at the end of a halo, and white light is really white;
* chunks near colored lights are re-baked when day/night or gamma changes.

Works with the vanilla renderer and Sodium (terrain and vanilla fluids).
With an Iris/Oculus shader pack active the hue is left to the pack.

Configuration
-------------
`config/lightengine-common.toml` (or the in-game editor):

```toml
color_strength = 100        # 0-100: how strongly profile colors replace warm vanilla light

["minecraft:sea_lantern"]
light_radius = 30
light_color = "#FFFFFF"
light_color_enabled = true
ignore_conditions = false   # true: emit even when LIT/POWERED is false
```

API for other mods
------------------
Register in `FMLCommonSetupEvent` (both sides). User config always wins.

```java
LightEngineApi.registerLight(MyBlocks.CRYSTAL_LAMP.get(), 24, 0x77CFFF); // radius + color
LightEngineApi.registerColor(MyBlocks.RUBY_TORCH.get(), 0xFF3030);       // vanilla radius, colored
LightEngineApi.registerColorProvider(MyBlocks.RGB_LAMP.get(),             // per block state
        state -> state.getValue(MyLamp.COLOR).rgb());                    // -1 = vanilla light
```

Without a compile dependency, send IMC in `InterModEnqueueEvent`:

```java
InterModComms.sendTo("lightengine", "register_light", () -> Map.of(
        "block", "mymod:crystal_lamp", "radius", 24, "color", "#77CFFF"));
InterModComms.sendTo("lightengine", "register_color", () -> Map.of(
        "block", "mymod:ruby_torch", "color", 0xFF3030));
```

Queries: `getLightColor(level, pos)`, `getLightLevel(level, pos)`,
`getEmitterColor(state)`, `snapshotProfiles()`.

Building
--------
`gradlew build` — the jar lands in `build/libs` with an auto-incremented
build number.

License
-------
MIT, see LICENSE. TEMPLATE_LICENSE.txt applies only to the NeoForged MDK
template files.
