package dev.kizuna.meridian.lots;

import dev.kizuna.meridian.lots.rules.LotsRecord;
import dev.kizuna.meridian.lots.rules.LotsRules;
import dev.kizuna.meridian.lots.rules.LotsSettings;
import dev.kizuna.meridian.story.api.StoryEncounters;
import dev.kizuna.meridian.technique.fabric.TechniqueFabric;
import dev.kizuna.meridian.technique.fabric.TechniqueLearned;
import dev.kizuna.meridian.technique.fabric.TechniqueScrollItems;
import java.util.Optional;
import java.util.OptionalLong;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 抽签的服务端流程：送、攒、摆签、选定。抽到什么、算不算数全在这里定，客户端只报选了哪一卷。 */
final class LotsService {
    private static final Logger LOG = LoggerFactory.getLogger(LotsMod.MOD_ID);
    private static final String MESSAGE = "message." + LotsMod.MOD_ID + ".";
    /** 隔多少刻看一次有没有攒到新的一次。 */
    private static final int ACCRUE_TICKS = 100;
    private final LotsSettings settings;

    LotsService(LotsSettings settings) {
        this.settings = settings;
    }

    /** 出身已经定下：先了结上次没给完的；还没送过就送一次，并把签摆出来。 */
    void settled(ServerPlayer player) {
        deliver(player);
        LotsRecord record = LotsStore.read(player);
        if (settings.gift() && !record.gifted()) {
            LotsStore.write(player, LotsRules.gift(record));
            open(player);
        }
    }

    void tick(MinecraftServer server) {
        if (server.getTickCount() % ACCRUE_TICKS != 0) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            int before = LotsStore.read(player).charges();
            if (accrue(player).charges() > before) {
                player.sendSystemMessage(Component.translatable(MESSAGE + "ready"));
            }
        }
    }

    /** 摆签给玩家看；没次数、没有可抽的、身体读不到时说一句为什么，不扣次数。 */
    boolean open(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) {
            return false;
        }
        Optional<Component> refusal = refusal(player);
        if (refusal.isPresent()) {
            player.sendOverlayMessage(refusal.get());
            return false;
        }
        LotsRecord record = LotsStore.read(player);
        LotsPool pool = LotsPool.of(player, settings.excludedVolumes());
        LotsRecord shown = LotsRules.offer(record, pool.volumes(), settings.lots(), new java.util.Random());
        LotsStore.write(player, shown);
        if (!ServerPlayNetworking.canSend(player, LotsNetworking.Offer.TYPE)) {
            return false;
        }
        ServerPlayNetworking.send(player, new LotsNetworking.Offer(shown.offered(), pool.locked()));
        return true;
    }

    /** 眼下抽不了的原因（没次数、身体读不到、没有可抽的）；抽得了为空。先了结上次选定没给完的那一卷。 */
    Optional<Component> refusal(ServerPlayer player) {
        deliver(player);
        LotsRecord record = accrue(player);
        if (record.charges() <= 0) {
            return Optional.of(waiting(player, record));
        }
        LotsPool pool = LotsPool.of(player, settings.excludedVolumes());
        if (!pool.readable()) {
            return Optional.of(Component.translatable(MESSAGE + "no_body"));
        }
        if (pool.volumes().isEmpty()) {
            return Optional.of(Component.translatable(MESSAGE + (pool.locked() ? "locked" : "empty")));
        }
        return Optional.empty();
    }

    /** 玩家选定一卷：先记下选了哪卷，再给；给到手才扣次数。 */
    boolean choose(ServerPlayer player, String volume) {
        if (!player.isAlive() || player.isSpectator()) {
            return false;
        }
        Optional<LotsRecord> chosen = LotsRules.choose(accrue(player), volume);
        if (chosen.isEmpty()) {
            return false;
        }
        LotsStore.write(player, chosen.get());
        return deliver(player);
    }

    /** 调试指令：多给一次。 */
    void grant(ServerPlayer player) {
        LotsRecord record = LotsStore.read(player);
        LotsStore.write(player, new LotsRecord(record.gifted(), record.charges() + 1, record.since(), record.offered(),
                record.pending()));
    }

    private boolean deliver(ServerPlayer player) {
        // 了结已经选定的那一卷：已经会了就当给过；眼下学不了就退回去重选；身体读不到留着下次再来。
        LotsRecord record = LotsStore.read(player);
        if (record.pending().isEmpty()) {
            return false;
        }
        String volume = record.pending().get();
        var service = TechniqueFabric.service();
        switch (service.volumeAccess(player.getUUID(), volume)) {
            case LEARNABLE -> {
                return give(player, record, volume);
            }
            case KNOWN -> {
                LotsStore.write(player, LotsRules.delivered(record));
                return true;
            }
            case PREREQUISITE, BODY -> {
                LotsStore.write(player, LotsRules.returned(record));
                player.sendOverlayMessage(Component.translatable(MESSAGE + "refused"));
            }
            case UNAVAILABLE -> {
                if (service.registry().findVolume(volume).isEmpty()) {
                    // 装配里已经没有这一卷了。
                    LotsStore.write(player, LotsRules.returned(record));
                }
            }
        }
        return false;
    }

    private boolean give(ServerPlayer player, LotsRecord record, String volume) {
        var scroll = TechniqueScrollItems.scrolls().get(LotsPool.scroll(volume));
        if (settings.grant() == LotsSettings.Grant.SCROLL) {
            LotsStore.write(player, LotsRules.delivered(record));
            player.getInventory().placeItemBackInInventory(new ItemStack(scroll));
            return true;
        }
        try {
            TechniqueFabric.service().learn(player.getUUID(), volume);
        } catch (RuntimeException failure) {
            // 身体宿主这一刻拒绝写入：记录留着，下次进服或再来抽时接着给。
            LOG.warn("玩家 {} 抽中的 {} 没学成，留到下次", player.getScoreboardName(), volume, failure);
            player.sendOverlayMessage(Component.translatable(MESSAGE + "no_body"));
            return false;
        }
        LotsStore.write(player, LotsRules.delivered(record));
        player.sendOverlayMessage(Component.translatable(MESSAGE + "learned", new ItemStack(scroll).getHoverName()));
        TechniqueLearned.announce(player, volume);
        return true;
    }

    private LotsRecord accrue(ServerPlayer player) {
        // 剧情的在线时长还读不到时先不计，下一次再算。
        LotsRecord record = LotsStore.read(player);
        OptionalLong online = StoryEncounters.online(player);
        if (online.isEmpty()) {
            return record;
        }
        LotsRecord next = LotsRules.accrue(record, online.getAsLong(), settings.intervalTicks(), settings.maxCharges());
        if (!next.equals(record)) {
            LotsStore.write(player, next);
        }
        return next;
    }

    private Component waiting(ServerPlayer player, LotsRecord record) {
        // 还要等多久：按在线日说，不满一天算一天。
        OptionalLong online = StoryEncounters.online(player);
        long left = online.isEmpty() ? -1
                : LotsRules.remaining(record, online.getAsLong(), settings.intervalTicks());
        if (left < 0) {
            return Component.translatable(MESSAGE + "none");
        }
        return Component.translatable(MESSAGE + "waiting", Math.max(1, Math.ceilDiv(left, LotsSettings.DAY_TICKS)));
    }
}
