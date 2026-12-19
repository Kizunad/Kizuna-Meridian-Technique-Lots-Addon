package dev.kizuna.meridian.origin.fabric.client;

import net.minecraft.client.gui.screens.Screen;

/**
 * 录像用：签筒的过场平常跟真实时间走，存帧慢的时候一帧就跳过一大截。这里换成签筒自带的手动时钟，存一帧推一刻。
 * 手动时钟只在本包可见，所以放在出身的包里。
 */
public final class RecordingClock {
    private static final int TICK_MILLIS = 50;
    private static OriginLotsScreen held;

    private RecordingClock() { }

    /** 每存一帧之前调一次；头一回见到的签筒从发签开始走。 */
    public static void tick(Screen screen) {
        if (!(screen instanceof OriginLotsScreen lots)) {
            held = null;
            return;
        }
        if (lots != held) {
            held = lots;
            lots.manual();
        }
        lots.step(TICK_MILLIS);
    }
}
