package dev.kizuna.meridian.lots;

import dev.kizuna.meridian.lots.mixin.ItemDisplayAccess;
import dev.kizuna.meridian.sounds.MeridianSounds;
import dev.kizuna.playeranimation.server.ServerPlayerAnimations;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 求签前的身体动作：神龛前上香、捧签筒摇。动作放完才摆签；中途走开、死了、签筒离手就作罢，次数不动。
 * 快慢按两臂爆发（0.6–1 倍，练得强的按原速），香和摇签的声响跟着同一个倍数挪。
 */
final class LotsRite {
    private static final Logger LOG = LoggerFactory.getLogger(LotsMod.MOD_ID);
    private static final String MESSAGE = "message." + LotsMod.MOD_ID + ".";
    /** 走开多远算不求了。 */
    private static final double LEAVE = 1.5;
    /** 香插在身前多远、离脚多高（剪辑交付时量的落点）。 */
    private static final double INCENSE_AHEAD = 0.7;
    private static final double INCENSE_HEIGHT = 1.15;
    /** 香烧多久（刻）、隔几刻冒一缕烟。 */
    private static final int INCENSE_BURN = 600;
    private static final int SMOKE_EVERY = 8;
    /** 香头比香的中点高多少。 */
    private static final double INCENSE_TIP = 0.29;
    static final String INCENSE_TAG = LotsMod.MOD_ID + ".incense";

    /** 两段动作：剪辑、常速时长（刻）、常速下的节点（刻）。 */
    enum Kind {
        /** 上香：两臂抬起来（0.3 s）手里才见香，双手举香、一拜、右手插香，1.92–1.96 s 香落定。 */
        INCENSE("lots_shrine_incense", 50, new double[] {6, 38.8}),
        /** 摇签筒：三摇在 0.6、0.88、1.2 s。 */
        SHAKE("lots_tube_shake", 40, new double[] {12, 17.6, 24});

        final String clip;
        final double ticks;
        final double[] beats;

        Kind(String clip, double ticks, double[] beats) {
            this.clip = clip;
            this.ticks = ticks;
            this.beats = beats;
        }

        /** 常速下放完要几刻。 */
        int ticks() {
            return (int) Math.ceil(ticks);
        }
    }

    private record Rite(Kind kind, long start, float rate, Vec3 origin, int beat) {
        Rite next() {
            return new Rite(kind, start, rate, origin, beat + 1);
        }
    }

    private record Incense(ServerLevel level, UUID entity, Vec3 tip, long until) { }

    private static final Map<UUID, Rite> RITES = new ConcurrentHashMap<>();
    private static final Map<UUID, Incense> INCENSE = new ConcurrentHashMap<>();

    private LotsRite() { }

    static void register() {
        // 上回关服时还没烧完的香不留：这里没记着的一律收走。
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity.entityTags().contains(INCENSE_TAG) && !INCENSE.containsKey(entity.getUUID())) {
                entity.discard();
            }
        });
    }

    /** 这支香还在冒烟（还记着）。 */
    static boolean smoking(UUID stick) {
        return INCENSE.containsKey(stick);
    }

    static boolean busy(ServerPlayer player) {
        return RITES.containsKey(player.getUUID());
    }

    /** 开始一段动作；能不能抽先问过，抽不了当场说为什么，不做动作。 */
    static boolean begin(ServerPlayer player, Kind kind, LotsService service) {
        if (busy(player)) {
            return true;
        }
        Optional<Component> refusal = service.refusal(player);
        if (refusal.isPresent()) {
            player.sendOverlayMessage(refusal.get());
            return false;
        }
        if (!ServerPlayerAnimations.animationIds().contains(kind.clip)) {
            // 动画仓是硬依赖，缺剪辑只会是装配出错：照样能抽，不借别的动作。
            LOG.warn("求签动作 {} 没有剪辑，直接摆签", kind.clip);
            service.open(player);
            return true;
        }
        float rate = LotsArms.rate(player);
        long now = player.level().getGameTime();
        ServerPlayerAnimations.playFrom(player, kind.clip, now, rate);
        RITES.put(player.getUUID(), new Rite(kind, now, rate, player.position(), 0));
        return true;
    }

    static void tick(MinecraftServer server, LotsService service) {
        for (var entry : RITES.entrySet()) {
            Rite rite = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                RITES.remove(entry.getKey(), rite);
                continue;
            }
            if (!player.isAlive() || player.isSpectator() || player.position().distanceTo(rite.origin()) > LEAVE
                    || rite.kind() == Kind.SHAKE && !player.getMainHandItem().is(LotTube.item())) {
                // 不求了：停下动作，次数不动。
                RITES.remove(entry.getKey(), rite);
                player.removeAttached(HeldIncense.STATE);
                ServerPlayerAnimations.stop(player, rite.kind().clip);
                continue;
            }
            double elapsed = (player.level().getGameTime() - rite.start()) * rite.rate();
            if (rite.beat() < rite.kind().beats.length && elapsed >= rite.kind().beats[rite.beat()]) {
                beat(player, rite);
                RITES.replace(entry.getKey(), rite, rite.next());
                continue;
            }
            if (elapsed >= rite.kind().ticks && RITES.remove(entry.getKey(), rite)) {
                player.removeAttached(HeldIncense.STATE);
                service.open(player);
            }
        }
        burn(server);
    }

    private static void beat(ServerPlayer player, Rite rite) {
        ServerLevel level = player.level();
        if (rite.kind() == Kind.SHAKE) {
            // 竹签在筒里磕碰，一下比一下重。
            float loud = 0.4F + 0.2F * rite.beat();
            level.playSound(null, player.getX(), player.getEyeY() - 0.5, player.getZ(),
                    MeridianSounds.get("ui.lots.shake"),
                    SoundSource.PLAYERS, loud, 0.95F + 0.05F * rite.beat());
            return;
        }
        if (rite.beat() == 0) {
            player.setAttached(HeldIncense.STATE, HeldIncense.IN_HAND);
            return;
        }
        plant(player);
    }

    /** 香插下去：插在身前、离脚约 1.15 格，烧一阵自己没了。 */
    private static void plant(ServerPlayer player) {
        ServerLevel level = player.level();
        Vec3 ahead = Vec3.directionFromRotation(0, player.getYRot()).scale(INCENSE_AHEAD);
        Vec3 at = player.position().add(ahead.x, INCENSE_HEIGHT, ahead.z);
        Display.ItemDisplay stick = EntityTypes.ITEM_DISPLAY.create(level, EntitySpawnReason.TRIGGERED);
        if (stick == null) {
            return;
        }
        ((ItemDisplayAccess) stick).lots$setItemStack(HeldIncense.look());
        stick.snapTo(at.x, at.y, at.z, player.getYRot(), 0);
        stick.addTag(INCENSE_TAG);
        INCENSE.put(stick.getUUID(), new Incense(level, stick.getUUID(), at.add(0, INCENSE_TIP, 0),
                level.getGameTime() + INCENSE_BURN));
        level.addFreshEntity(stick);
        // 手里的什么时候不画由客户端看这一支：它画得出来了才撤。
        player.setAttached(HeldIncense.STATE, stick.getId());
        level.playSound(null, at.x, at.y, at.z, MeridianSounds.get("ui.incense.plant"), SoundSource.PLAYERS, 0.7F, 1);
    }

    private static void burn(MinecraftServer server) {
        for (Incense incense : INCENSE.values()) {
            long now = incense.level().getGameTime();
            if (now >= incense.until()) {
                INCENSE.remove(incense.entity());
                var stick = incense.level().getEntity(incense.entity());
                if (stick != null) {
                    stick.discard();
                }
                continue;
            }
            Vec3 tip = incense.tip();
            // 香被打掉、被清走了，烟也就断了；区块没加载时实体查不到，不算没了。
            if (incense.level().isLoaded(BlockPos.containing(tip)) && incense.level().getEntity(incense.entity()) == null) {
                INCENSE.remove(incense.entity());
                continue;
            }
            if (now % SMOKE_EVERY == 0) {
                incense.level().sendParticles(ParticleTypes.SMOKE, tip.x, tip.y, tip.z, 1, 0.01, 0.02, 0.01, 0.005);
            }
        }
    }

    static void forget(UUID player) {
        RITES.remove(player);
    }
}
