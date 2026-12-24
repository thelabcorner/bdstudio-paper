# BDStudio Paper

A standalone Paper plugin and Java pairing library for importing BDStudio `.bdstudio` files. It does not depend on STEMCraft. Source uses Paper 1.21.4 / Java 21.

## Build

```sh
gradle clean build
```

Copy `build/libs/bdstudio-paper-1.0.0.jar` to a Paper 1.21.4+ server's `plugins` directory. Put `.bdstudio` files in `plugins/BDStudioPaper/models/` and run `/bdstudio load model.bdstudio [pair-id]`. `/bdstudio list` and `/bdstudio remove <pair-id>` manage loaded pairs. Plugin shutdown removes its tagged entities; loaded entities are indexed again after startup.

## Format handling

Accepts UTF-8 JSON directly, or whitespace-tolerant Base64 whose decoded bytes are GZIP JSON (the common BDStudio transport). Supports root arrays and `{ "root": [...] }`. Collections recurse through `children`; each node's 16-number row-major `transforms` matrix composes with its ancestors. Block nodes use `isBlockDisplay` and `name`; text nodes use `name` and `options.color` / `options.alpha` (Adventure text color and opacity). Files are capped at 16 MB encoded, 32 MB decoded, 100k nodes and depth 128. Failures are explicit exceptions; malformed input never becomes an empty success.

## Reusable pairing API

Embed the library source (or publish its jar as an implementation dependency) and construct `BDStudioReader` and `BDStudioSpawner` from your `JavaPlugin`. Call on the Bukkit main thread:

```java
BDStudioDocument document = new BDStudioReader().read(path);
BDStudioSpawner spawner = new BDStudioSpawner(plugin);
spawner.spawn("exhibit-a", world, origin, document,
    new BDStudioSpawner.SpawnOptions(24, true, true));
spawner.remove("exhibit-a");
```

Every spawned display has plugin-owner and pair-id PDC tags. Spawn work is batched per tick, checks/loads each target chunk on the main thread, and rolls back the entire partial spawn on error. `recoverLoadedEntities()` indexes currently loaded, tagged entities; `remove` deletes only the IDs in its pair and checks the pair tag again. Pair indexes are in-memory and rebuilt from currently loaded chunks on enable; entities in unloaded chunks are not force-scanned.

## Notes

BDStudio stores transforms as 16-number row-major matrices. The loader maps them into JOML's column-major `Matrix4f` before composing parent and child transforms, then decomposes them into Paper display translation, rotation, and scale. If a BDStudio file contains shear, the Bukkit display transformation cannot represent it exactly. Block names must be valid Minecraft block data identifiers. The sample command intentionally rejects path separators and reads only from the plugin model directory.

A tiny `sample.bdstudio` is bundled and copied into `models/` on the first `/bdstudio load` if absent; it demonstrates one block and one text display. It is generic and does not contain the user's model.
