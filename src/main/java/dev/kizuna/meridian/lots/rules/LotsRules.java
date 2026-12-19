package dev.kizuna.meridian.lots.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;

/** 抽签的规矩：什么时候多一次、摆哪几支、选定怎么记。纯函数，不碰游戏。 */
public final class LotsRules {
    private LotsRules() { }

    /** 选定出身送一次；送过就不再送。送的这次不受攒次数的上限管。 */
    public static LotsRecord gift(LotsRecord record) {
        if (record.gifted()) {
            return record;
        }
        return new LotsRecord(true, record.charges() + 1, record.since(), record.offered(), record.pending());
    }

    /** 按在线时长攒次数。头一回见到只开始计时；攒满了不计时，等用掉一次再从那一刻数起。 */
    public static LotsRecord accrue(LotsRecord record, long online, long interval, int maximum) {
        if (interval <= 0) {
            return record;
        }
        // 在线时长倒退（存档回档）时从眼下重新数，不让人等到天荒地老。
        boolean restart = record.since() == LotsRecord.UNSET || record.since() > online;
        if (restart || record.charges() >= maximum) {
            return timed(record, record.charges(), online);
        }
        long earned = Math.min((online - record.since()) / interval, maximum - record.charges());
        int charges = record.charges() + (int) earned;
        long since = charges >= maximum ? online : record.since() + earned * interval;
        return timed(record, charges, since);
    }

    /** 离下一次还有多少在线刻；不攒、还没计时时是负数。 */
    public static long remaining(LotsRecord record, long online, long interval) {
        if (interval <= 0 || record.since() == LotsRecord.UNSET) {
            return -1;
        }
        return Math.max(0, record.since() + interval - online);
    }

    /** 摆签：还抽得到的旧候选原样留着，缺的从池子里随机补；池子不够就有几支摆几支。 */
    public static LotsRecord offer(LotsRecord record, List<String> pool, int count, RandomGenerator random) {
        List<String> shown = new ArrayList<>(record.offered().stream().filter(pool::contains).limit(count).toList());
        List<String> rest = new ArrayList<>(pool);
        rest.removeAll(shown);
        while (shown.size() < count && !rest.isEmpty()) {
            shown.add(rest.remove(random.nextInt(rest.size())));
        }
        return new LotsRecord(record.gifted(), record.charges(), record.since(), shown, record.pending());
    }

    /** 选定：有次数、没有别的正等着给、选的是摆着的那几支之一。不合规矩时为空，账不变。 */
    public static Optional<LotsRecord> choose(LotsRecord record, String volume) {
        if (record.charges() <= 0 || record.pending().isPresent() || !record.offered().contains(volume)) {
            return Optional.empty();
        }
        return Optional.of(new LotsRecord(record.gifted(), record.charges(), record.since(), record.offered(),
                Optional.of(volume)));
    }

    /** 给到手了：扣一次，候选清掉，下回另抽。 */
    public static LotsRecord delivered(LotsRecord record) {
        return new LotsRecord(record.gifted(), record.charges() - 1, record.since(), List.of(), Optional.empty());
    }

    /** 这一卷给不了：退回没选的样子，次数不扣；那一支下回摆签时自会换掉。 */
    public static LotsRecord returned(LotsRecord record) {
        return new LotsRecord(record.gifted(), record.charges(), record.since(), record.offered(), Optional.empty());
    }

    private static LotsRecord timed(LotsRecord record, int charges, long since) {
        return new LotsRecord(record.gifted(), charges, since, record.offered(), record.pending());
    }
}
