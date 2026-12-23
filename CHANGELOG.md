# Changelog

## 1.3.1 — 2026-12-22

- Fixed glue regions disappearing on clients when a physical structure splits: old glue is now kept until `ServerTickEvent.Post`, and new glue entities are spawned only after Sable's `SubLevelTrackingSystem` has synced the new sub-levels, so spawn packets are delivered to tracking players and no client-side gap/flicker occurs.
- Made split-fragment matching tolerant of Create contraption blocks appended by Simulated's split listener: translated fragment bounds only need to be contained in the new plot bounds instead of exactly equal.
- All fragile impact requirements are multiplied by **0.65** (block hardness strength requirement is 35% lower / blocks break easier). Stone now needs ~7.12 impact velocity instead of ~10.95.
- Build: `fragileglue-1.3.1.jar`.
## 1.3.0 — 2026-12-21

First CurseForge release.

- New display name: **机械动力：可破碎方块** (Create: Breakable Blocks).
- Updated mod metadata, icon, license and CurseForge-ready description.
- Version ranges tightened to tested lines: NeoForge 21.1.x, Minecraft 1.21.1, Create 6.0.x,
  Simulated 1.3.x, Sable 2.0.x; `sableshellfix` added as an optional recommended dependency.
- Mixin configuration made tolerant (`required = false`, `defaultRequire = 0`) so changed
  Sable/Simulated internal targets are skipped and logged instead of crashing the launch.
- Includes all features and fixes from 1.2.3:
  - Fragile Glue item, recipe, region selection and durability;
  - hardness-scaled fragile collision callback;
  - TNT immunity;
  - automatic clearing and re-gluing after Sable heat-map splits, including grid splitting
    of areas larger than the honey-glue limit;
  - cached per-level snapshot + section-grid spatial index for fast physics lookups;
  - deferred physics section rebuilding inside `Rapier3D.step` to avoid TNT/natural
    fragile-callback re-entrancy deadlocks;
  - safe entity loading without calling `Rapier3D.addChunk` from NBT read.
