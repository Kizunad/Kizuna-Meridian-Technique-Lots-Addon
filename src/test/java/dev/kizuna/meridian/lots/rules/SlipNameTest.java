package dev.kizuna.meridian.lots.rules;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class SlipNameTest {
    @Test
    public void keepsOnlyTheLastPart() {
        // 带书名和第几卷的只写最后一段，本来就短的原样写。
        assertEquals("外家", SlipName.of("袖手拳·上卷·外家"));
        assertEquals("赶路", SlipName.of("上卷·赶路"));
        assertEquals("调息卷", SlipName.of("调息卷"));
    }
}
