package dev.kizuna.meridian.lots.rules;

import dev.kizuna.meridian.config.TomlFile;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.tomlj.TomlArray;
import org.tomlj.TomlTable;

/**
 * config/meridian-technique-lots.toml：什么时候能抽、一次几支、给什么、哪些卷不出。
 * 不认识的键和越界的值拒绝启动，免得写错了还以为生效。
 */
public record LotsSettings(boolean gift, double intervalDays, int maxCharges, int lots, Grant grant,
                           Set<String> excludedVolumes) {
    /** 选定以后给什么。 */
    public enum Grant { LEARN, SCROLL }

    public static final String DEFAULT_RESOURCE = "/meridian-technique-lots.toml";
    /** 一个在线日有多少刻，和剧情的在线日同一口径。 */
    public static final long DAY_TICKS = 24_000;
    private static final TomlFile TOML = new TomlFile("meridian-technique-lots.toml");
    private static final String EXCLUDED = "excluded_volumes";
    private static final Set<String> KEYS = Set.of("gift", "interval_days", "max_charges", "lots", "grant", EXCLUDED);
    private static final double MAX_DAYS = 1_000;
    private static final int MAX_CHARGES = 64;
    private static final int MAX_LOTS = 5;

    public LotsSettings {
        excludedVolumes = Set.copyOf(excludedVolumes);
    }

    /** 攒一次要多少在线刻；0 表示不攒。 */
    public long intervalTicks() {
        return Math.round(intervalDays * DAY_TICKS);
    }

    public static LotsSettings load(Path path) {
        return TomlFile.load(path, LotsSettings.class, DEFAULT_RESOURCE, LotsSettings::parse);
    }

    public static LotsSettings defaults() {
        return parse(TomlFile.resource(LotsSettings.class, DEFAULT_RESOURCE));
    }

    public static LotsSettings parse(String text) {
        TomlTable root = TOML.parse(text);
        TOML.checkKeys(root, KEYS, "");
        if (!root.isBoolean("gift")) {
            throw TOML.invalid("gift 要写 true 或 false");
        }
        double days = TOML.finiteNumber(root, "interval_days", "interval_days");
        if (days < 0 || days > MAX_DAYS) {
            throw TOML.invalid("interval_days 要在 0 到 " + MAX_DAYS + " 之间：" + days);
        }
        return new LotsSettings(root.getBoolean("gift"), days, count(root, "max_charges", MAX_CHARGES),
                count(root, "lots", MAX_LOTS), grant(root), excluded(root));
    }

    private static int count(TomlTable root, String key, int maximum) {
        int value = TOML.positiveInteger(root, key, key);
        if (value > maximum) {
            throw TOML.invalid(key + " 最多 " + maximum + "：" + value);
        }
        return value;
    }

    private static Grant grant(TomlTable root) {
        String value = root.isString("grant") ? root.getString("grant") : "";
        return switch (value) {
            case "learn" -> Grant.LEARN;
            case "scroll" -> Grant.SCROLL;
            default -> throw TOML.invalid("grant 要写 \"learn\" 或 \"scroll\"");
        };
    }

    private static Set<String> excluded(TomlTable root) {
        if (!root.isArray(EXCLUDED)) {
            throw TOML.invalid(EXCLUDED + " 要写成一列卷 ID");
        }
        TomlArray array = root.getArray(EXCLUDED);
        Set<String> volumes = new HashSet<>();
        for (int index = 0; index < array.size(); index++) {
            if (!(array.get(index) instanceof String volume) || volume.isBlank()) {
                throw TOML.invalid(EXCLUDED + "[" + index + "] 要写卷 ID");
            }
            volumes.add(volume);
        }
        return volumes;
    }
}
