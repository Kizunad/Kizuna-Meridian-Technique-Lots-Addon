package dev.kizuna.meridian.lots.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.Test;

public final class LotsRulesTest {
    private static final long WEEK = 168_000;
    private static final int MAX = 2;
    private static final List<String> POOL = List.of("a:1", "a:2", "a:3", "a:4", "a:5");

    @Test
    public void giftsOnce() {
        // 送一次，再送不加。
        LotsRecord once = LotsRules.gift(LotsRecord.EMPTY);
        assertEquals(1, once.charges());
        assertEquals(once, LotsRules.gift(once));
    }

    @Test
    public void accruesEveryIntervalUpToTheLimit() {
        // 头一回只开始计时；差一刻不给，到点给；离开很久也只攒到上限。
        LotsRecord start = LotsRules.accrue(LotsRecord.EMPTY, 100, WEEK, MAX);
        assertEquals(0, start.charges());
        assertEquals(0, LotsRules.accrue(start, 99 + WEEK, WEEK, MAX).charges());
        assertEquals(1, LotsRules.accrue(start, 100 + WEEK, WEEK, MAX).charges());
        assertEquals(MAX, LotsRules.accrue(start, 100 + 9 * WEEK, WEEK, MAX).charges());
    }

    @Test
    public void partialProgressIsKept() {
        // 过了一周半：给一次，剩下的半周留着。
        LotsRecord start = LotsRules.accrue(LotsRecord.EMPTY, 0, WEEK, MAX);
        LotsRecord later = LotsRules.accrue(start, WEEK + WEEK / 2, WEEK, MAX);
        assertEquals(1, later.charges());
        assertEquals(WEEK / 2, LotsRules.remaining(later, WEEK + WEEK / 2, WEEK));
    }

    @Test
    public void fullRecordDoesNotBankTime() {
        // 攒满以后又过了很久才用掉一次：从用掉那会儿重新数，不会马上又满。
        LotsRecord full = new LotsRecord(true, MAX, 0, List.of("a:1"), Optional.of("a:1"));
        LotsRecord waited = LotsRules.accrue(full, 5 * WEEK, WEEK, MAX);
        LotsRecord used = LotsRules.delivered(waited);
        assertEquals(1, LotsRules.accrue(used, 5 * WEEK + 1, WEEK, MAX).charges());
        assertEquals(MAX, LotsRules.accrue(used, 6 * WEEK, WEEK, MAX).charges());
    }

    @Test
    public void zeroIntervalNeverAccruesAndRollbackRestarts() {
        assertEquals(LotsRecord.EMPTY, LotsRules.accrue(LotsRecord.EMPTY, 9 * WEEK, 0, MAX));
        LotsRecord ahead = new LotsRecord(true, 0, 9 * WEEK, List.of(), Optional.empty());
        assertEquals(5, LotsRules.accrue(ahead, 5, WEEK, MAX).since());
    }

    @Test
    public void offerStaysUntilSomethingLeavesThePool() {
        // 再开还是那三支；其中一支在别处学会了，只补换那一支。
        LotsRecord first = LotsRules.offer(LotsRules.gift(LotsRecord.EMPTY), POOL, 3, new Random(1));
        assertEquals(3, new HashSet<>(first.offered()).size());
        assertEquals(first, LotsRules.offer(first, POOL, 3, new Random(2)));
        String gone = first.offered().get(0);
        List<String> rest = POOL.stream().filter(volume -> !volume.equals(gone)).toList();
        LotsRecord second = LotsRules.offer(first, rest, 3, new Random(3));
        assertEquals(first.offered().subList(1, 3), second.offered().subList(0, 2));
        assertTrue(!second.offered().contains(gone) && new HashSet<>(second.offered()).size() == 3);
    }

    @Test
    public void shortPoolOffersWhatItHas() {
        assertEquals(2, LotsRules.offer(LotsRecord.EMPTY, POOL.subList(0, 2), 3, new Random(1)).offered().size());
        assertTrue(LotsRules.offer(LotsRecord.EMPTY, List.of(), 3, new Random(1)).offered().isEmpty());
    }

    @Test
    public void onlyAnOfferedVolumeCanBeChosenAndOnlyOnce() {
        LotsRecord shown = new LotsRecord(true, 1, 0, List.of("a:1", "a:2"), Optional.empty());
        assertTrue(LotsRules.choose(shown, "a:3").isEmpty());
        LotsRecord chosen = LotsRules.choose(shown, "a:1").orElseThrow();
        assertEquals("没给到手以前不扣次数", 1, chosen.charges());
        assertTrue(LotsRules.choose(chosen, "a:2").isEmpty());
        LotsRecord done = LotsRules.delivered(chosen);
        assertEquals(0, done.charges());
        assertTrue(done.offered().isEmpty() && done.pending().isEmpty());
        assertTrue(LotsRules.choose(done, "a:1").isEmpty());
        assertEquals(shown, LotsRules.returned(chosen));
    }
}
