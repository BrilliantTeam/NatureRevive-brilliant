# NatureRevive - brilliant | Resource Regeneration, Say Goodbye to the Resource World!
## Game Version: 1.17 - 26.4.1    
- Chinese  Introduction: [https://forum.gamer.com.tw/C.php?bsn=18673&snA=205249](https://forum.gamer.com.tw/C.php?bsn=18673&snA=205249)    
- Spigot: https://www.spigotmc.org/resources/naturerevive-brilliant.136155    
- Hangar: https://hangar.papermc.io/RICE0707/NatureRevive-Brilliant    
- Modrinth: https://modrinth.com/plugin/naturerevive-brilliant    

[Made for Brilliant Server.](https://discord.gg/9c287zPpUZ)

## 📃 License

**This plugin is open-source under the AGPL v3.0 license.**

## 🔴 Dependencies

**CoreProtect (Optional), Residence (Optional), GriefPrevention (Optional), GriefDefender (Optional), Towny (Optional), WorldGuard (Optional), ExecutableBlocks (Optional), FastAsyncWorldEdit (Optional)**

On 1.21+ the built-in `inplace` engine is used by default, so FastAsyncWorldEdit is no longer required. The `bukkit` engine is unsupported on 1.17 and 1.21+, so 1.17 needs FastAsyncWorldEdit.

## 🖌 Commands

```
/nr forceregenall - Forcefully regenerate all expired chunks

/nr regenchunk [bukkit/fawe/inplace] - Forcefully regenerate the chunk you are currently in (bukkit is unavailable on 1.17 and 1.21+)

/nr regenfeatures scan [world] [radius] - Find chunks that are missing the biomes or structures set in feature-regeneration

/nr regenfeatures confirm - Regenerate the chunks found by the last scan

/nr regenfeatures cancel - Cancel the running scan or regeneration

/nr regenfeatures status - Show the progress of the current scan or regeneration

/nr reload - Reload the plugin

/nr pause - Pause the resource regeneration process

/nr resume - Resume the resource regeneration process

/nr migrate <yaml/sqlite/mysql> - Migrate the database to the specified database type

/nr testrandomizeore - Randomize the ores in the chunk you are currently in, for testing

/nr debug - Debug messages, do not use unless necessary

```

## 🔓 Permissions

```
naturerevive.forceregenall - Permission to use /nr forceregenall

naturerevive.regenthischunk - Permission to use /nr regenchunk

naturerevive.regenfeatures - Permission to use /nr regenfeatures

naturerevive.togglerevive - Permission to use /nr pause and /nr resume

naturerevive.reloadreviveconfig - Permission to use /nr reload

naturerevive.navmigrate - Permission to use /nr migrate

naturerevive.testrandomizeore - Permission to use /nr testrandomizeore

naturerevive.navdebug - Permission to use /nr debug

```

## 🌱 Feature Regeneration

After a Minecraft update, chunks that were generated on an older version never get the new biomes or structures. `/nr regenfeatures` predicts where the current world generator would place the configured biomes and structures, compares that with the saved chunks, and regenerates only the chunks that are missing them.

1. Set `feature-regeneration.biomes` and `feature-regeneration.structures` in `config.yml`. Full IDs (`minecraft:dappled_forest`), wildcards (`minecraft:*_forest`) and tags (`#minecraft:is_forest`, 1.18.2+) are accepted, up to 64 entries in total. An entry that matches nothing stops the scan, so typos are caught early.
2. Run `/nr regenfeatures scan [world] [radius]`. The scan only reads data and changes nothing. It reports how many chunks are up to date, not generated yet, or need regeneration, per target.
3. Run `/nr regenfeatures confirm` within 10 minutes to regenerate the chunks found. Only the sender who ran the scan can confirm it.

Safety checks:

- Only the worlds in `worlds` and the dimensions in `dimensions` are allowed, and `world-list` still applies. Worlds with a custom generator are refused.
- `radius` limits the scan to a square around the world border centre, and `max-scan-chunks` refuses scans that are too large.
- Chunks already tracked for regular regeneration are skipped (`skip-tracked-chunks`), and so are chunks near online players (`skip-near-players-radius`). Chunks with claims are skipped, unless that claim plugin uses strict mode under `lands`, which regenerates them but keeps the blocks inside the claims.
- Work pauses while the TPS is below `min-tps`. `threads` and `apply-budget-ms` limit the CPU and per-tick cost.
- Every regenerated chunk is written to `plugins/NatureRevive/logs/regenfeatures-<world>-<time>.log`.

Supported on 1.17 - 26.4.1. On 1.21+ chunks are generated in 16x16 tiles with the built-in engine, which also updates the chunk's structure records. Below 1.21 chunks are regenerated one by one with `regeneration.engine`, and structure records are not updated, so a later scan may find the same structure again. Strongholds cannot be predicted on 1.17 - 1.18.1.

**Back up the world before running `/nr regenfeatures confirm`.** Regenerated chunks lose everything players built in them.
