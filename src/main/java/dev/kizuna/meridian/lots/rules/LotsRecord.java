package dev.kizuna.meridian.lots.rules;

import java.util.List;
import java.util.Optional;

/**
 * 一名玩家的抽签账；时间是他自己的在线刻。
 *
 * @param gifted 选定出身送的那一次给过了
 * @param charges 还能抽几次
 * @param since 从哪一刻起攒下一次；还没开始计时是 {@link #UNSET}
 * @param offered 眼下摆着的候选卷 ID；选定以前一直是这几支
 * @param pending 已经选定、还没给到手的卷；给完就清掉
 */
public record LotsRecord(boolean gifted, int charges, long since, List<String> offered, Optional<String> pending) {
    public static final long UNSET = -1;
    public static final LotsRecord EMPTY = new LotsRecord(false, 0, UNSET, List.of(), Optional.empty());

    public LotsRecord {
        offered = List.copyOf(offered);
    }
}
