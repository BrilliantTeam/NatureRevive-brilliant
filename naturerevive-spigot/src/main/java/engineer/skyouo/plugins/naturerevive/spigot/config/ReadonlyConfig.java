package engineer.skyouo.plugins.naturerevive.spigot.config;

import engineer.skyouo.plugins.naturerevive.common.VersionUtil;
import engineer.skyouo.plugins.naturerevive.spigot.NatureRevivePlugin;
import engineer.skyouo.plugins.naturerevive.spigot.config.adapters.MySQLDatabaseAdapter;
import engineer.skyouo.plugins.naturerevive.spigot.config.adapters.SQLiteDatabaseAdapter;
import engineer.skyouo.plugins.naturerevive.spigot.config.adapters.YamlDatabaseAdapter;
import org.bukkit.NamespacedKey;
import org.simpleyaml.configuration.file.YamlFile;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class ReadonlyConfig {

    private final File file = new File("plugins/NatureRevive/config.yml");

    private YamlFile configuration;

    public static final int CONFIG_VERSION = 22;

    public boolean debug;

    public boolean residenceStrictCheck;

    public boolean griefPreventionStrictCheck;

    public boolean griefDefenderStrictCheck;

    public boolean townyStrictCheck;

    public boolean worldGuardStrictCheck;

    public boolean saferOreObfuscation;

    public boolean coreProtectLogging;

    public boolean adaptiveLootChestReplacement;

    public boolean enableOreObfuscation;

    public boolean inPlaceRegenerateEntities;

    public boolean inPlaceClearChunkPersistentData;

    public boolean inPlaceClearEntitiesBeforeRegeneration;

    public boolean inPlaceClearNearbyEntitiesBeforeRegeneration;

    public boolean inPlaceClearNearbyDroppedItemsBeforeRegeneration;

    public double minTPSCountForRegeneration;

    public long ttlDuration;

    public int taskPerProcess;

    public int queuePerNTick;

    public int checkChunkTTLTick;

    public int dataSaveTime;

    public int suppressNearbyChunkCount;

    public int maxPlayersCountForRegeneration;

    public int blockProcessingTick;

    public int blockProcessingAmountPerProcessing;

    public int sqlProcessingCount;

    public int chunkRegenerateRadiusOnAverageApplied;

    public int maxElytraPerDay;

    public long regenOffsetDuration;

    public long elytraExceedLimitOffsetDuration;

    public String coreProtectUserName;

    public String language;

    public String regenerationStrategy;

    public String regenerationEngine;

    public List<String> ignoredWorld;

    public List<String> allowedWorld;

    public List<String> ignoredBiomes;

    public List<String> featureBiomes;

    public List<String> featureStructures;

    public List<String> featureWorlds;

    public List<String> featureDimensions;

    public int featureRadius;

    public long featureMaxScanChunks;

    public boolean featureSkipTrackedChunks;

    public int featureSkipNearPlayersRadius;

    public double featureMinTps;

    public int featureThreads;

    public int featureApplyBudgetMs;

    // MySQL info

    public String databaseName;

    public String databaseTableName;

    public String databaseUsername;

    public String databaseIp;

    public int databasePort;

    public String databasePassword;

    public String jdbcConnectionString;

    public String spawnTimer;

    static final String[][] LEGACY_KEYS = {
            {"ttl-duration", "regeneration.regenerate-after"},
            {"spawn-timer", "regeneration.regenerate-at"},
            {"regen-offset-max-duration", "regeneration.offset-max-duration"},
            {"regeneration-strategy", "regeneration.strategy"},
            {"regeneration-engine", "regeneration.engine"},
            {"min-tps-for-regenerate-chunk", "regeneration.min-tps"},
            {"max-players-for-regenerate-chunk", "regeneration.max-players"},
            {"average-chunk-radius", "regeneration.check-chunk-radius"},
            {"suppress-chunk-refresh-radius", "regeneration.track-nearby-n-chunks"},

            {"task-process-per-tick", "performance.regenerate-n-chunks-per-time"},
            {"queue-process-per-n-tick", "performance.regenerate-chunks-per-n-ticks"},
            {"check-chunk-ttl-per-n-tick", "performance.check-expires-chunks-every-n-ticks"},
            {"data-save-time-tick", "performance.save-per-n-ticks"},
            {"block-explosion-queue-process-per-n-tick", "performance.flag-blocks-per-n-ticks"},
            {"block-explosion-queue-process-per-time", "performance.flag-n-blocks-per-time"},
            {"block-queue-process-per-n-tick", "performance.flag-blocks-per-n-ticks"},
            {"block-queue-process-per-time", "performance.flag-n-blocks-per-time"},
            {"sql-processing-count", "performance.sql-process-batch-size"},

            {"blacklist-worlds", "world-list.blacklist"},
            {"whitelist-worlds", "world-list.whitelist"},
            {"blacklist-biomes", "biome-list.blacklist"},

            {"residence-strict-check", "lands.residence-strict"},
            {"griefprevention-strict-check", "lands.griefprevention-strict"},
            {"griefdefender-strict-check", "lands.griefdefender-strict"},

            {"enable-ore-obfuscation", "ore-obfuscation.enable"},
            {"safer-ore-obfuscation", "ore-obfuscation.safer"},

            {"adaptive-loot-chest-replacement", "loot-chest.adaptive-replacement"},

            {"max-elytra-per-day", "elytra.max-per-day"},
            {"elytra-exceed-limit-offset-duration", "elytra.exceed-limit-offset-duration"},

            {"inplace-regenerate-entities", "inplace.regenerate-entities"},
            {"inplace-clear-chunk-persistent-data", "inplace.clear-chunk-persistent-data"},
            {"inplace-clear-entities-before-regeneration", "inplace.clear-entities"},
            {"inplace-clear-nearby-entities-before-regeneration", "inplace.clear-nearby-entities"},
            {"inplace-clear-nearby-dropped-items-before-regeneration", "inplace.clear-nearby-dropped-items"},

            {"coreprotect-logging-enable", "coreprotect.logging"},
            {"coreprotect-log-username", "coreprotect.username"},

            {"storage.database-domain-or-ip", "storage.database-hostname"},
    };

    private static final String[] LEGACY_REMOVED_KEYS = {
            "messages",
            "sql-processing-tick",
    };

    public ReadonlyConfig() throws IOException {
        new File("plugins/NatureRevive").mkdirs();

        file.createNewFile();

        this.configuration = new YamlFile(file);

        this.configuration.createOrLoadWithComments();

        int version = configuration.getInt("config-version", CONFIG_VERSION);

        boolean changed = applyDefaults(configuration);

        if (version < CONFIG_VERSION) changed |= migrateLegacyKeys(configuration);

        if (changed || version != CONFIG_VERSION) {
            configuration.set("config-version", CONFIG_VERSION);
            configuration.save(file);
        }

        reloadConfig();
    }

    static boolean applyDefaults(YamlFile c) {
        boolean changed = false;

        changed |= def(c, "config-version", CONFIG_VERSION,
                "配置檔案版本，請不要更改此數值！",
                "Config version, DO NOT CHANGE IT MANUALLY AS IT MIGHT OVERWRITE ENTIRE CONFIGURATION.");

        changed |= def(c, "debug", false,
                "除錯模式，將輸出大量除錯訊息。",
                "Debug mode, displaying verbose messages for debugging purposes.");

        changed |= def(c, "language", "en_US",
                "插件語言，對應 plugins/NatureRevive/lang/ 資料夾內的檔案名稱（如 zh_TW, en_US）。",
                "所有可顯示的訊息皆定義於該語言檔內，您可自由編輯或新增語言檔。",
                "The plugin language, corresponding to the file name in the plugins/NatureRevive/lang/ folder (e.g. zh_TW, en_US).",
                "All displayable messages are defined in that language file; you may freely edit it or add new language files.");

        changed |= def(c, "regeneration.regenerate-after", "7d",
                "一個區塊在最後一次被變更後，經過多久會過期並排入重生佇列。",
                "可使用 d (天) / h (小時) / m (分) / s (秒)，例如 \"1d3h\" 表示 1 天 3 小時。",
                "How long a chunk stays alive after its last change before being queued for regeneration.",
                "Units: d (days) / h (hours) / m (minutes) / s (seconds), e.g. \"1d3h\".");

        changed |= def(c, "regeneration.regenerate-at", "00:00:00-23:59:59",
                "限定進行重生的時間區間，區塊僅會在此時段內重生（通常設定為半夜）。",
                "格式為 24 小時制，0 不可省略，支援 HH:mm-HH:mm 或 HH:mm:ss-HH:mm:ss，設為 -1 可停用限制。",
                "可以跨越午夜，例如 23:00-05:00 表示晚上 11 點到隔天清晨 5 點。",
                "Limit chunk regeneration to this time window (usually midnight) to avoid performance spikes.",
                "Format: HH:mm-HH:mm or HH:mm:ss-HH:mm:ss. Set to -1 to disable the restriction.",
                "The window may cross midnight, e.g. 23:00-05:00.");

        changed |= def(c, "regeneration.offset-max-duration", "0d",
                "重生時隨機額外增加的時長上限，避免玩家掐準重生時間搜刮物資，格式同 regenerate-after。",
                "A random extra delay (up to this value) added to the regeneration time, so players cannot",
                "predict exactly when a chunk comes back. Same format as regenerate-after.");

        changed |= def(c, "regeneration.strategy", "passive",
                "重生策略，可選 aggressive（激進）、average（均衡）、passive（緩和）。",
                "aggressive：主動載入並重生過期區塊，能清光所有過期區塊，但較耗效能。",
                "average：定期檢查玩家周圍的區塊是否過期（範圍見 check-chunk-radius），適合人數平均的伺服器。",
                "passive：不主動載入區塊，等玩家自己走進去才重生，效能衝擊最小，但偏遠區塊可能長期不重生。",
                "Regeneration strategy, one of 'aggressive', 'average' and 'passive'.",
                "aggressive: actively loads and regenerates expired chunks; clears the backlog but costs the most performance.",
                "average: periodically checks the chunks around each player (radius: check-chunk-radius).",
                "passive: only regenerates a chunk when a player loads it; cheapest, but remote chunks may never be regenerated.");

        changed |= def(c, "regeneration.engine", defaultEngine(),
                "重生區塊所使用的引擎，可選 bukkit / fawe / inplace。",
                "bukkit：原版引擎，速度快，但跨版本地形可能出現斷層，1.21 以上不支援。",
                "fawe：呼叫 FastAsyncWorldEdit，速度較慢但可維持地形銜接，需安裝 FastAsyncWorldEdit。",
                "inplace：內建引擎，無需前置插件，重生時區塊不會卸載，玩家可留在區塊內，僅部分 Minecraft 版本支援。",
                "預設值：1.21 以上為 inplace，其餘版本為 bukkit。",
                "The engine used to regenerate chunks: 'bukkit', 'fawe' or 'inplace'.",
                "bukkit: vanilla method, fast, but may break terrain continuity across versions. Unsupported on 1.21+.",
                "fawe: uses FastAsyncWorldEdit, slower but keeps terrain seamless. Requires FastAsyncWorldEdit installed.",
                "inplace: built-in engine, needs no dependency and never unloads the chunk, so players may stay inside",
                "while it regenerates. Only available on some Minecraft versions.",
                "Default: 'inplace' on 1.21+, 'bukkit' otherwise.");

        changed |= def(c, "regeneration.min-tps", 16.0,
                "重生所需的最低 TPS，低於此數值時重生將暫停。",
                "The minimum TPS required to regenerate; regeneration is paused below this value.");

        changed |= def(c, "regeneration.max-players", 40,
                "重生所允許的最高線上人數，高於此數值時重生將暫停。",
                "The maximum online player count allowed to regenerate; regeneration is paused above this value.");

        changed |= def(c, "regeneration.check-chunk-radius", 2,
                "strategy 為 average 時，檢查玩家周圍幾格範圍的區塊（含玩家所在的那一格，因此 2 代表 3x3；設為 1 則不會檢查任何區塊）。",
                "Radius of chunks checked around each player when strategy is 'average'.",
                "Formula: f(x) = (2x - 1) ^ 2 - 1 ((2x - 1) ^ 2 is the area, minus the chunk the player stands in.)");

        changed |= def(c, "regeneration.track-nearby-n-chunks", 0,
                "某區塊發生變更而重置其重生時間時，一併重置周圍 n 格區塊的時間。",
                "When a chunk is changed and its expiration is refreshed, also refresh the chunks within n chunks of it.");

        changed |= def(c, "performance.regenerate-n-chunks-per-time", 1,
                "每次處理重生佇列時最多重生幾個區塊。",
                "How many chunk(s) to regenerate per queue process period.");

        changed |= def(c, "performance.regenerate-chunks-per-n-ticks", 200,
                "每 n 個 tick 處理一次重生佇列 (1 tick = 50ms)。",
                "Invoke the queue processing function every n tick(s).");

        changed |= def(c, "performance.check-expires-chunks-every-n-ticks", 200,
                "每 n 個 tick 檢查一次有哪些區塊已過期（過期 = 需要被重生）。",
                "Check for expired chunks every n tick(s).");

        changed |= def(c, "performance.save-per-n-ticks", 1200,
                "每 n 個 tick 將待重生的區塊資料寫入資料庫。",
                "Save pending chunk data to the database every n tick(s).");

        changed |= def(c, "performance.flag-blocks-per-n-ticks", 10,
                "每 n 個 tick 處理一次「事件影響到哪些區塊」的計算 (1 tick = 50ms)。",
                "Process the chunk-flagging (which chunks were affected by events) function every n tick(s).");

        changed |= def(c, "performance.flag-n-blocks-per-time", 200,
                "每次計算最多處理幾個被事件影響的方塊。",
                "How many block(s) to process per chunk-flagging period.");

        changed |= def(c, "performance.sql-process-batch-size", 500,
                "每次可以執行多少個 SQL 指令。",
                "How many queries to execute per execution period.");

        changed |= def(c, "world-list.blacklist", Arrays.asList("世界 1", "World 2"),
                "此列表內的世界不會被重生。",
                "Worlds in this list are skipped by the regeneration system.");

        changed |= def(c, "world-list.whitelist", List.of(),
                "若此列表非空，NatureRevive 將只重生列表內的世界；同時出現在 blacklist 的世界仍然會被忽略。",
                "If this list is not empty, only the worlds listed here are regenerated.",
                "A world present in both lists is still skipped.");

        changed |= def(c, "biome-list.blacklist", Arrays.asList("naturerevive"),
                "此列表內的生態域不會被重生，可填 savanna 或 minecraft:savanna。",
                "Biomes in this list are skipped by the regeneration system. Both savanna and minecraft:savanna are accepted.");

        changed |= def(c, "lands.residence-strict", false,
                "重生含有 Residence 領地的區塊，但保留領地範圍內的方塊。",
                "領地範圍外的方塊（包含未圈地的箱子與商店）仍會被重生；設為 false 則只要區塊內有領地就整個跳過。",
                "演示影片: https://www.youtube.com/watch?v=OOm7FVhG7fk&list=PLiqb-2W5wSDFvBwnNJCtt_O-kIem40iDG&index=5",
                "Regenerate chunks containing Residence claims, but keep the blocks inside the claims.",
                "Anything outside the claims, including unclaimed chests and shops, is still regenerated. Set to false to skip every chunk that contains a claim.",
                "Demo: https://www.youtube.com/watch?v=OOm7FVhG7fk&list=PLiqb-2W5wSDFvBwnNJCtt_O-kIem40iDG&index=5");

        changed |= def(c, "lands.griefprevention-strict", false,
                "重生含有 GriefPrevention 領地的區塊，但保留領地範圍內的方塊。",
                "領地範圍外的方塊（包含未圈地的箱子與商店）仍會被重生；設為 false 則只要區塊內有領地就整個跳過。",
                "演示影片: https://www.youtube.com/watch?v=41RAkj97fJY&list=PLiqb-2W5wSDFvBwnNJCtt_O-kIem40iDG&index=7",
                "Regenerate chunks containing GriefPrevention claims, but keep the blocks inside the claims.",
                "Anything outside the claims, including unclaimed chests and shops, is still regenerated. Set to false to skip every chunk that contains a claim.",
                "Demo: https://www.youtube.com/watch?v=41RAkj97fJY&list=PLiqb-2W5wSDFvBwnNJCtt_O-kIem40iDG&index=7");

        changed |= def(c, "lands.griefdefender-strict", false,
                "重生含有 GriefDefender 領地的區塊，但保留領地範圍內的方塊。",
                "領地範圍外的方塊（包含未圈地的箱子與商店）仍會被重生；設為 false 則只要區塊內有領地就整個跳過。",
                "演示影片: https://www.youtube.com/watch?v=euKrueUrD_4&list=PLiqb-2W5wSDFvBwnNJCtt_O-kIem40iDG&index=9",
                "Regenerate chunks containing GriefDefender claims, but keep the blocks inside the claims.",
                "Anything outside the claims, including unclaimed chests and shops, is still regenerated. Set to false to skip every chunk that contains a claim.",
                "Demo: https://www.youtube.com/watch?v=euKrueUrD_4&list=PLiqb-2W5wSDFvBwnNJCtt_O-kIem40iDG&index=9");

        changed |= def(c, "lands.towny-strict", false,
                "重生含有 Towny 地皮的區塊，但保留地皮範圍內的方塊。",
                "地皮範圍外的方塊（包含不在地皮內的箱子與商店）仍會被重生；設為 false 則只要區塊內有地皮就整個跳過。",
                "Regenerate chunks containing Towny town blocks, but keep the blocks inside the town blocks.",
                "Anything outside the town blocks, including chests and shops, is still regenerated. Set to false to skip every chunk that contains a town block.");

        changed |= def(c, "lands.worldguard-strict", false,
                "重生含有 WorldGuard 領地的區塊，但保留領地範圍內的方塊。",
                "領地範圍外的方塊（包含未圈地的箱子與商店）仍會被重生；設為 false 則只要區塊內有領地就整個跳過。",
                "Regenerate chunks containing WorldGuard regions, but keep the blocks inside the regions.",
                "Anything outside the regions, including chests and shops, is still regenerated. Set to false to skip every chunk that contains a region.");

        changed |= def(c, "ore-obfuscation.enable", false,
                "開啟礦物混淆，重生後會調換礦物位置，避免玩家記下座標後重複挖同一批礦。",
                "Shuffle ore positions after a chunk is regenerated, so players cannot farm ores by",
                "remembering their coordinates (or by knowing the world seed).");

        changed |= def(c, "ore-obfuscation.safer", true,
                "開啟時，主世界只混淆 y = 40 以下的礦物，且只與石頭／深板岩（主世界）或地獄石（地獄）交換位置；y = 40 以上的礦物維持原位。",
                "關閉時，主世界會混淆到地表，並可與其他完整方塊交換位置，礦物可能出現在泥土、建築等奇怪的地方。",
                "When enabled, only overworld ores at or below y = 40 are shuffled, and ores only swap places with stone/deepslate",
                "(overworld) or netherrack (nether). Overworld ores above y = 40 stay where they are.",
                "When disabled, overworld ores are shuffled up to the surface and may swap with any other full block,",
                "so they can appear in odd places such as dirt or structures.");

        changed |= def(c, "loot-chest.adaptive-replacement", false,
                "玩家首次開啟戰利品箱（箱子、陷阱箱）時，由誰生成戰利品。兩種設定都會隨機生成，可避免外掛用世界種子預測箱子內容。",
                "false：由插件直接填入戰利品。",
                "true：插件只更換戰利品的種子碼，由遊戲原版生成戰利品。若寶藏箱每次打開都會重新生成物品，請改用此設定。",
                "Who generates the loot when a player first opens a loot chest (chest or trapped chest).",
                "Both modes randomise the loot, so it cannot be predicted from the world seed.",
                "false: the plugin fills in the loot itself.",
                "true: the plugin only changes the loot seed and vanilla generates the loot. Use this if loot chests get refilled unexpectedly.");

        changed |= def(c, "elytra.max-per-day", 10,
                "每日可重生的鞘翅數量上限，於本地時間 00:00 重置；伺服器重啟也會重新計算。",
                "Maximum number of elytras regenerated per day, reset at 00:00 local time and whenever the server restarts.");

        changed |= def(c, "elytra.exceed-limit-offset-duration", "1d",
                "當鞘翅重生數量超過上限時，額外延後的時間，格式同 regeneration.regenerate-after。",
                "Extra delay applied to elytra regeneration once the daily limit is reached.",
                "Same format as regeneration.regenerate-after.");

        changed |= def(c, "inplace.regenerate-entities", true,
                "是否再生實體（如終界水晶、戰利品礦車、展示框等）。",
                "Whether to regenerate entities, such as end crystals, loot minecarts and item frames.");

        changed |= def(c, "inplace.clear-chunk-persistent-data", true,
                "是否清除該區塊的 PDC（適用於如礦物代換）。",
                "Whether to clear this chunk's persistent data container.");

        changed |= def(c, "inplace.clear-entities", false,
                "是否先移除該區塊中的所有實體與掉落物，然後再生實體。需開啟 regenerate-entities 才有作用。",
                "Whether to remove all entities and dropped items in this chunk before regenerating entities. Requires regenerate-entities.");

        changed |= def(c, "inplace.clear-nearby-entities", false,
                "是否再生時也清理附近 3×3 範圍內的一般實體。需開啟 regenerate-entities 才有作用。",
                "Whether to also clear non-item entities in the surrounding 3x3 chunk area during regeneration. Requires regenerate-entities.");

        changed |= def(c, "inplace.clear-nearby-dropped-items", false,
                "是否再生時也清理附近 3×3 範圍內的掉落物。需開啟 regenerate-entities 才有作用。",
                "Whether to also clear dropped items in the surrounding 3x3 chunk area during regeneration. Requires regenerate-entities.");

        changed |= def(c, "feature-regeneration.biomes", List.of("minecraft:dappled_forest"),
                "/nr regenfeatures 要補上的生態域。掃描時會找出「照目前版本的生成規則應該有這些生態域、存檔裡卻沒有」的區塊。",
                "可填完整 ID（minecraft:dappled_forest）、萬用字元（minecraft:*_forest）或標籤（#minecraft:is_forest），留空代表不檢查生態域。",
                "Biomes that /nr regenfeatures should add. The scan looks for chunks that the current world generator",
                "would give one of these biomes but whose saved data does not have it.",
                "Accepts full IDs (minecraft:dappled_forest), wildcards (minecraft:*_forest) or tags (#minecraft:is_forest).",
                "Leave empty to skip the biome check.");

        changed |= def(c, "feature-regeneration.structures", List.of("minecraft:abandoned_camp_*"),
                "/nr regenfeatures 要補上的結構，格式同 biomes，留空代表不檢查結構。",
                "生態域與結構合計最多 64 種，超過時請縮小範圍。",
                "版本差異：標籤需 1.18.2 以上；1.17 ~ 1.18.1 無法預測要塞；1.21 以下改用 regeneration.engine 設定的引擎逐區塊再生，且不會更新區塊的結構紀錄，之後的掃描可能再次找出同一個結構。",
                "Structures that /nr regenfeatures should add. Same format as biomes; leave empty to skip the structure check.",
                "Biomes and structures together may resolve to at most 64 entries.",
                "Version notes: tags need 1.18.2+; strongholds cannot be predicted on 1.17 - 1.18.1; below 1.21 chunks are",
                "regenerated one by one with regeneration.engine and their structure records are not updated, so later scans",
                "may find the same structure again.");

        changed |= def(c, "feature-regeneration.worlds", List.of(),
                "允許執行 /nr regenfeatures 的世界，留空代表全部世界；world-list 的黑白名單仍然有效。",
                "Worlds allowed for /nr regenfeatures. Empty means every world; world-list.blacklist and whitelist still apply.");

        changed |= def(c, "feature-regeneration.dimensions", Arrays.asList("normal", "nether", "the_end"),
                "允許執行 /nr regenfeatures 的維度，可填 normal（主世界）、nether（地獄）、the_end（終界）。",
                "Dimensions allowed for /nr regenfeatures: normal, nether and/or the_end.");

        changed |= def(c, "feature-regeneration.radius", 0,
                "掃描範圍：以世界邊界中心為準、往外幾格方塊（正方形），0 代表整個世界邊界。",
                "可在指令中暫時覆寫，例如 /nr regenfeatures scan world 2000。",
                "Scan range in blocks, measured as a square around the world border centre. 0 means the whole world border.",
                "Can be overridden per scan, e.g. /nr regenfeatures scan world 2000.");

        changed |= def(c, "feature-regeneration.max-scan-chunks", 16_000_000L,
                "單次掃描允許的最大區塊數（範圍面積），超過時會拒絕掃描，請縮小世界邊界或 radius。",
                "預設 16000000 約等於 64000 x 64000 格方塊。",
                "The largest area (in chunks) a single scan may cover. Larger scans are refused;",
                "shrink the world border or the radius. The default is roughly 64000 x 64000 blocks.");

        changed |= def(c, "feature-regeneration.skip-tracked-chunks", true,
                "略過目前已被 NatureRevive 記錄、正在等待一般重生的區塊（通常是玩家動過的地方）。",
                "這些區塊之後走一般重生時也會長出新版地形，因此預設略過，避免提早抹掉玩家的變更。",
                "Skip chunks that NatureRevive is already tracking for regular regeneration (usually places players changed).",
                "They will receive the new terrain when they regenerate normally, so they are skipped by default.");

        changed |= def(c, "feature-regeneration.skip-near-players-radius", 2,
                "線上玩家周圍幾格區塊內不會再生，避免玩家被埋或掉進新地形；這些區塊下次掃描時會再被找出。設為 -1 可停用。",
                "Chunks within this many chunks of an online player are skipped, so nobody gets buried by the new terrain.",
                "Skipped chunks are found again by the next scan. Set to -1 to disable.");

        changed |= def(c, "feature-regeneration.min-tps", 15.0,
                "TPS 低於此數值時暫停再生，回升後自動繼續。",
                "Pause while the TPS is below this value and resume automatically once it recovers.");

        changed |= def(c, "feature-regeneration.threads", 0,
                "掃描與生成使用的執行緒數，0 代表自動（CPU 核心數的四分之一，至少 1）。數值越大越快，但越吃 CPU。",
                "Threads used for scanning and generating. 0 means automatic (a quarter of the CPU cores, at least 1).",
                "Higher is faster but uses more CPU.");

        changed |= def(c, "feature-regeneration.apply-budget-ms", 25,
                "非 Folia 伺服器每個 tick 最多花幾毫秒把生成好的區塊寫回世界，數值越大越快，但越容易卡頓。",
                "On non-Folia servers, the most milliseconds per tick spent writing generated chunks back into the world.",
                "Higher is faster but more likely to cause lag spikes.");

        changed |= def(c, "coreprotect.logging", false,
                "是否啟用 CoreProtect 的紀錄功能。",
                "Whether to enable the CoreProtect logging integration.");

        changed |= def(c, "coreprotect.username", "#資源再生",
                "在 CoreProtect 紀錄中，此插件所造成的改動要顯示成哪個名稱。",
                "演示圖片: https://media.discordapp.net/attachments/934304177134370847/1018496146441764954/AddText_09-11-08.12.27.png",
                "The username shown in CoreProtect logs for changes made by this plugin.");

        changed |= def(c, "storage.method", "yaml",
                "儲存待重生區塊的方式，可選 yaml（本地）、sqlite（本地）、mysql（遠端，需配置下方 MySQL 連線資訊）。",
                "Where to store the pending chunks: 'yaml' (local), 'sqlite' (local) or 'mysql' (remote).",
                "The options below only apply to 'mysql'.");

        changed |= def(c, "storage.database-name", "naturerevive",
                "MySQL 資料庫名稱。",
                "The database name used for creating tables and storing data in MySQL.");

        changed |= def(c, "storage.table-name", "locations",
                "MySQL 資料表名稱。",
                "The table name used for storing data in the MySQL server.");

        changed |= def(c, "storage.database-hostname", "127.0.0.1",
                "MySQL 的 IP 或網域。",
                "The IP or domain used for connecting to the MySQL server.");

        changed |= def(c, "storage.database-port", 3306,
                "MySQL 的連接埠。",
                "The port used for connecting to the MySQL server.");

        changed |= def(c, "storage.database-username", "root",
                "MySQL 的使用者名稱。",
                "The username used for connecting to the MySQL server.");

        changed |= def(c, "storage.database-password", "20480727",
                "MySQL 的密碼。",
                "The password used for connecting to the MySQL server.");

        changed |= def(c, "storage.jdbc-connection-string", "jdbc:mysql://{database_ip}:{database_port}/{database_name}",
                "連接 MySQL 所使用的 JDBC 字串，{database_ip}、{database_port}、{database_name} 為佔位符，",
                "只要上方欄位填寫正確，執行時會自動帶入。",
                "The JDBC connection string used for connecting to the MySQL server.",
                "{database_ip}, {database_port} and {database_name} are placeholders filled in at runtime",
                "from the options above.");

        return changed;
    }

    static boolean migrateLegacyKeys(YamlFile c) {
        boolean changed = false;

        for (String[] entry : LEGACY_KEYS) {
            Object value = c.get(entry[0]);
            if (value == null) continue;

            c.set(entry[1], value);
            c.set(entry[0], null);
            changed = true;
        }

        for (String key : LEGACY_REMOVED_KEYS) {
            if (c.get(key) == null) continue;

            c.set(key, null);
            changed = true;
        }

        return changed;
    }

    public static String defaultEngine() {
        return VersionUtil.isAtLeast(1, 21, 0) ? "inplace" : "bukkit";
    }

    private static boolean def(YamlFile c, String path, Object value, String... comment) {
        boolean absent = c.get(path) == null;

        if (absent) c.set(path, value);

        c.setComment(path, String.join(System.lineSeparator(), comment));

        return absent;
    }

    public void reloadConfig() throws IOException {
        this.configuration = new YamlFile(file);
        this.configuration.createOrLoadWithComments();

        debug = configuration.getBoolean("debug", false);
        language = configuration.getString("language", "en_US");

        ttlDuration = parseDuration(configuration.getString("regeneration.regenerate-after", "7d"));
        spawnTimer = configuration.getString("regeneration.regenerate-at", "00:00:00-23:59:59");
        regenOffsetDuration = parseDuration(configuration.getString("regeneration.offset-max-duration", "0d"));
        regenerationStrategy = configuration.getString("regeneration.strategy", "passive");
        regenerationEngine = configuration.getString("regeneration.engine", defaultEngine());
        minTPSCountForRegeneration = configuration.getDouble("regeneration.min-tps", 16.0);
        maxPlayersCountForRegeneration = configuration.getInt("regeneration.max-players", 40);
        chunkRegenerateRadiusOnAverageApplied = configuration.getInt("regeneration.check-chunk-radius", 2);
        suppressNearbyChunkCount = configuration.getInt("regeneration.track-nearby-n-chunks", 0);

        taskPerProcess = configuration.getInt("performance.regenerate-n-chunks-per-time", 1);
        queuePerNTick = configuration.getInt("performance.regenerate-chunks-per-n-ticks", 200);
        checkChunkTTLTick = configuration.getInt("performance.check-expires-chunks-every-n-ticks", 200);
        dataSaveTime = configuration.getInt("performance.save-per-n-ticks", 1200);
        blockProcessingTick = configuration.getInt("performance.flag-blocks-per-n-ticks", 10);
        blockProcessingAmountPerProcessing = configuration.getInt("performance.flag-n-blocks-per-time", 200);
        sqlProcessingCount = configuration.getInt("performance.sql-process-batch-size", 500);

        ignoredWorld = configuration.getStringList("world-list.blacklist");
        allowedWorld = configuration.getStringList("world-list.whitelist");
        ignoredBiomes = configuration.getStringList("biome-list.blacklist");

        featureBiomes = configuration.getStringList("feature-regeneration.biomes");
        featureStructures = configuration.getStringList("feature-regeneration.structures");
        featureWorlds = configuration.getStringList("feature-regeneration.worlds");
        featureDimensions = configuration.getStringList("feature-regeneration.dimensions");
        featureRadius = Math.max(0, configuration.getInt("feature-regeneration.radius", 0));
        featureMaxScanChunks = Math.max(1L, configuration.getLong("feature-regeneration.max-scan-chunks", 16_000_000L));
        featureSkipTrackedChunks = configuration.getBoolean("feature-regeneration.skip-tracked-chunks", true);
        featureSkipNearPlayersRadius = configuration.getInt("feature-regeneration.skip-near-players-radius", 2);
        featureMinTps = configuration.getDouble("feature-regeneration.min-tps", 15.0);
        featureThreads = Math.max(0, configuration.getInt("feature-regeneration.threads", 0));
        featureApplyBudgetMs = Math.max(1, configuration.getInt("feature-regeneration.apply-budget-ms", 25));

        residenceStrictCheck = configuration.getBoolean("lands.residence-strict", false);
        griefPreventionStrictCheck = configuration.getBoolean("lands.griefprevention-strict", false);
        griefDefenderStrictCheck = configuration.getBoolean("lands.griefdefender-strict", false);
        townyStrictCheck = configuration.getBoolean("lands.towny-strict", false);
        worldGuardStrictCheck = configuration.getBoolean("lands.worldguard-strict", false);

        enableOreObfuscation = configuration.getBoolean("ore-obfuscation.enable", false);
        saferOreObfuscation = configuration.getBoolean("ore-obfuscation.safer", true);

        adaptiveLootChestReplacement = configuration.getBoolean("loot-chest.adaptive-replacement", false);

        maxElytraPerDay = configuration.getInt("elytra.max-per-day", 10);
        elytraExceedLimitOffsetDuration = parseDuration(configuration.getString("elytra.exceed-limit-offset-duration", "1d"));

        inPlaceRegenerateEntities = configuration.getBoolean("inplace.regenerate-entities", true);
        inPlaceClearChunkPersistentData = configuration.getBoolean("inplace.clear-chunk-persistent-data", true);
        inPlaceClearEntitiesBeforeRegeneration = configuration.getBoolean("inplace.clear-entities", false);
        inPlaceClearNearbyEntitiesBeforeRegeneration = configuration.getBoolean("inplace.clear-nearby-entities", false);
        inPlaceClearNearbyDroppedItemsBeforeRegeneration = configuration.getBoolean("inplace.clear-nearby-dropped-items", false);

        coreProtectLogging = configuration.getBoolean("coreprotect.logging", false);
        coreProtectUserName = configuration.getString("coreprotect.username", "#資源再生");

        databaseName = configuration.getString("storage.database-name", "naturerevive");
        databaseTableName = configuration.getString("storage.table-name", "locations");
        databaseIp = configuration.getString("storage.database-hostname", "127.0.0.1");
        databasePort = configuration.getInt("storage.database-port", 3306);
        databaseUsername = configuration.getString("storage.database-username", "root");
        databasePassword = configuration.getString("storage.database-password", "20480727");
        jdbcConnectionString = configuration.getString("storage.jdbc-connection-string", "jdbc:mysql://{database_ip}:{database_port}/{database_name}");

        if (NatureRevivePlugin.databaseConfig != null) {
            try {
                NatureRevivePlugin.databaseConfig.save();
                NatureRevivePlugin.databaseConfig.close();

                NatureRevivePlugin.databaseConfig = determineDatabase();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    public void saveRegenerationEngine(String engine) {
        configuration.set("regeneration.engine", engine);
        try {
            configuration.save(file);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public static long parseDuration(String duration) {
        String target = duration.replace(" ", "").toUpperCase(Locale.ROOT);
        int timeStart = target.indexOf('D') + 1;
        String time = target.substring(timeStart);

        return Duration.parse("P" + target.substring(0, timeStart) + (time.isEmpty() ? "" : "T" + time)).toMillis();
    }

    public boolean isIgnoredBiome(NamespacedKey biome) {
        return ignoredBiomes.contains(biome.getKey()) || ignoredBiomes.contains(biome.toString());
    }

    public DatabaseConfig determineDatabase() {
        String databaseType = configuration.getString("storage.method", "yaml");

        switch (databaseType.toLowerCase()) {
            case "sqlite":
                return new SQLiteDatabaseAdapter();
            case "mysql":
                return new MySQLDatabaseAdapter();
            case "yaml":
            default:
                return new YamlDatabaseAdapter();
        }
    }

    public boolean isCurrentTimeAllowForRSC() {
        return isWithinWindow(spawnTimer, LocalTime.now());
    }

    static boolean isWithinWindow(String spawnTimer, LocalTime currentTime) {
        if ("-1".equals(spawnTimer)) return true;
        String[] timeParts = spawnTimer.split("-");
        LocalTime timeRangeStart = LocalTime.parse(timeParts[0]);
        LocalTime timeRangeEnd = timeParts[1].length() == 5
                ? LocalTime.parse(timeParts[1]).withSecond(59)
                : LocalTime.parse(timeParts[1]);
        boolean afterStart = !currentTime.isBefore(timeRangeStart);
        boolean beforeEnd = !currentTime.isAfter(timeRangeEnd);
        return timeRangeStart.isAfter(timeRangeEnd) ? afterStart || beforeEnd : afterStart && beforeEnd;
    }
}
