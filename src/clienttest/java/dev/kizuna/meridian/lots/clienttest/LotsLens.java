package dev.kizuna.meridian.lots.clienttest;

import net.minecraft.world.phys.Vec3;

/**
 * 实拍机位：镜头实体始终是本人（原版只在镜头实体是本人时才画出本人），只把渲染用的摄像机挪走，
 * 由 LotsLensMixin 在摄像机对齐实体之后改写。只在客户端线程读写。
 */
public final class LotsLens {
    private static Pose current;

    /** 摄像机的位置与朝向（原版角度约定）。 */
    public record Pose(Vec3 eye, float yaw, float pitch) {
    }

    private LotsLens() {
    }

    /** 此刻生效的机位；没有就照常跟人。 */
    public static Pose pose() {
        return current;
    }

    /** 把机位摆到 eye、对准 target。 */
    public static void aim(Vec3 eye, Vec3 target) {
        Vec3 d = target.subtract(eye);
        current = new Pose(eye, (float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
    }

    /** 撤掉机位。 */
    public static void clear() {
        current = null;
    }
}
