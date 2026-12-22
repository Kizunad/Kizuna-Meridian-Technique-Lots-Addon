package dev.kizuna.meridian.lots;

import com.mojang.authlib.GameProfile;
import dev.kizuna.meridian.human.fabric.TrainedArms;
import dev.kizuna.meridian.lots.rules.LotsRecord;
import dev.kizuna.meridian.technique.fabric.TechniqueFabric;
import dev.kizuna.meridian.technique.fabric.testing.RecordingConnection;
import dev.kizuna.meridian.technique.fabric.testing.TestPlayers;
import dev.kizuna.meridian.technique.server.TechniqueService.VolumeAccess;
import dev.kizuna.playeranimation.network.AnimationPackets;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 抽签整条链：选定出身送一次并摆出三支、重进还是那三支、选定学会并扣一次、选没摆出来的不算、
 * 断在学卷之前下次进服补完、签筒方块能打开。玩家走真实登录和正式网络处理器，功法目录是完整装配里的那份。
 */
public final class LotsGameTest {
    private static final int TIMEOUT = 400;
    private static final int RELOG_GAP = 5;
    private static final int LOTS = 3;
    private static final int MARKED = 39;
    private static final int NAME = 8;
    private static final List<Identifier> CHANNELS = List.of(Identifier.parse("meridian:body_view"),
            Identifier.parse("meridian:gathering_response"), Identifier.parse("meridian:opening_response"),
            Identifier.parse("meridian_progression:event"), Identifier.parse("kizuna_players_animation:play"),
            Identifier.parse("kizuna_players_animation:stop"), LotsNetworking.Offer.TYPE.id());
    /** 测试连接不在服务端的连接列表里，玩家每 tick 的处理由这里替他调。 */
    private static final List<ServerPlayer> LIVE = new ArrayList<>();

    static {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            LIVE.removeIf(player -> player.isRemoved() || player.hasDisconnected());
            List.copyOf(LIVE).forEach(ServerPlayer::doTick);
        });
    }

    private record Visitor(ServerPlayer player, RecordingConnection connection) {
        static Visitor join(GameTestHelper test, UUID id) {
            var level = test.getLevel();
            var player = new ServerPlayer(level.getServer(), level,
                    new GameProfile(id, "lots_" + id.toString().substring(0, NAME)), ClientInformation.createDefault());
            var connection = new RecordingConnection(CHANNELS);
            TestPlayers.logIn(player, connection);
            player.setGameMode(GameType.SURVIVAL);
            player.setInvulnerable(true);
            player.setNoGravity(true);
            LIVE.add(player);
            return new Visitor(player, connection);
        }

        List<LotsNetworking.Offer> offers() {
            return connection.packets().stream().filter(ClientboundCustomPayloadPacket.class::isInstance)
                    .map(packet -> ((ClientboundCustomPayloadPacket) packet).payload())
                    .filter(LotsNetworking.Offer.class::isInstance).map(LotsNetworking.Offer.class::cast).toList();
        }

        /** 发给客户端的播放请求里有没有这一段。 */
        boolean playing(String clip) {
            return connection.packets().stream().filter(ClientboundCustomPayloadPacket.class::isInstance)
                    .map(packet -> ((ClientboundCustomPayloadPacket) packet).payload())
                    .filter(payload -> payload.type().equals(AnimationPackets.PLAY))
                    .map(AnimationPackets.Payload.class::cast)
                    .anyMatch(payload -> new String(payload.bytes(), StandardCharsets.ISO_8859_1).contains(clip));
        }

        void choose(String volume) {
            player.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(new LotsNetworking.Choose(volume)));
        }

        LotsRecord record() {
            return LotsStore.read(player);
        }

        VolumeAccess access(String volume) {
            return TechniqueFabric.service().volumeAccess(player.getUUID(), volume);
        }

        void leave() {
            LIVE.remove(player);
            connection.disconnectFromClient();
        }
    }

    /**
     * 一条测试的步骤。整条只在开头登记一次逐 tick 回调，后面的等待都排在这里：
     * GameTest 正在遍历定时表的时候再往里登记，表会坏，整个服务端跟着崩。
     */
    private static final class Steps {
        private final GameTestHelper test;
        private long tick;
        private BooleanSupplier ready;
        private String missing;
        private Runnable then;

        Steps(GameTestHelper test) {
            this.test = test;
            test.onEachTick(this::tick);
        }

        /** 每 tick 看一次，等到了只走一遍。 */
        void when(BooleanSupplier ready, String missing, Runnable then) {
            this.ready = ready;
            this.missing = missing;
            this.then = then;
        }

        void after(int ticks, Runnable then) {
            long due = tick + ticks;
            when(() -> tick >= due, "没等到该走的时刻", then);
        }

        private void tick() {
            tick++;
            if (ready == null) return;
            if (ready.getAsBoolean()) {
                Runnable next = then;
                ready = null;
                next.run();
            } else {
                test.assertTrue(tick < TIMEOUT - 50, missing);
            }
        }

        /** 进服、等身体读得到，再照「出身已经定下」走正式入口。 */
        void settled(UUID id, Consumer<Visitor> then) {
            Visitor visitor = Visitor.join(test, id);
            when(() -> TechniqueFabric.service().observe(id).isPresent(), "身体一直读不到", () -> {
                LotsMod.service().settled(visitor.player());
                then.accept(visitor);
            });
        }
    }

    @GameTest
    public void everyMarkedVolumeIsDrawable(GameTestHelper test) {
        // 各功法仓标的卷都进得了池：有卷轴、最低境界是游炁，一共就是定下的那么多。
        var registry = TechniqueFabric.service().registry();
        long marked = registry.volumes().stream().filter(volume -> volume.getDrawPool()).count();
        test.assertTrue(marked == MARKED && LotsPool.marked(registry).size() == MARKED,
                "标了可抽的 " + marked + " 卷，进得了池的 " + LotsPool.marked(registry).size() + " 卷");
        test.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void settledOriginGivesOneDrawAndChoosingTeaches(GameTestHelper test) {
        new Steps(test).settled(UUID.randomUUID(), visitor -> {
            test.assertTrue(visitor.offers().size() == 1 && visitor.record().charges() == 1,
                    "送的一次没摆出来：" + visitor.offers() + visitor.record());
            List<String> shown = visitor.offers().getFirst().volumes();
            test.assertTrue(shown.size() == LOTS && Map.copyOf(access(visitor, shown)).values().stream()
                    .allMatch(VolumeAccess.LEARNABLE::equals), "摆出来的有学不了的：" + access(visitor, shown));
            test.assertTrue(visitor.offers().getFirst().locked(), "新玩家经脉没开，应当还有签没出");
            visitor.choose("meridian_story:yunxi_upper");
            test.assertTrue(visitor.record().charges() == 1 && visitor.record().pending().isEmpty(), "选没摆出来的也算了");
            String pick = shown.get(1);
            visitor.choose(pick);
            test.assertTrue(visitor.access(pick) == VolumeAccess.KNOWN, "选定了没学会 " + pick);
            test.assertTrue(visitor.record().charges() == 0 && visitor.record().offered().isEmpty(),
                    "学会以后账不对：" + visitor.record());
            visitor.choose(shown.get(0));
            test.assertTrue(visitor.access(shown.get(0)) == VolumeAccess.LEARNABLE, "一次抽签学了两卷");
            LotsMod.service().settled(visitor.player());
            test.assertTrue(visitor.offers().size() == 1, "又送了一次");
            visitor.leave();
            test.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void sameLotsAfterRelogAndNoSecondPopup(GameTestHelper test) {
        UUID id = UUID.randomUUID();
        var steps = new Steps(test);
        steps.settled(id, first -> {
            List<String> shown = first.offers().getFirst().volumes();
            first.leave();
            steps.after(RELOG_GAP, () -> steps.settled(id, second -> {
                test.assertTrue(second.offers().isEmpty(), "重进又自己弹出来");
                LotsMod.service().open(second.player());
                test.assertTrue(second.offers().getFirst().volumes().equals(shown),
                        "重进换了签：" + shown + " → " + second.offers().getFirst().volumes());
                second.leave();
                test.succeed();
            }));
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void drawSurvivesRespawn(GameTestHelper test) {
        new Steps(test).settled(UUID.randomUUID(), visitor -> {
            LotsRecord before = visitor.record();
            visitor.player().setInvulnerable(false);
            visitor.player().kill(test.getLevel());
            // 像真客户端一样点一下重生。
            var connection = visitor.player().connection;
            connection.handleClientCommand(new ServerboundClientCommandPacket(
                    ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            ServerPlayer again = connection.player;
            test.assertTrue(again != visitor.player(), "点了重生没换人，血 " + visitor.player().getHealth());
            LIVE.remove(visitor.player());
            test.assertTrue(before.charges() == 1 && LotsStore.read(again).equals(before),
                    "死一次账变了：" + before + " → " + LotsStore.read(again));
            visitor.connection().disconnectFromClient();
            test.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void drawSurvivesChangingDimension(GameTestHelper test) {
        new Steps(test).settled(UUID.randomUUID(), visitor -> {
            LotsRecord before = visitor.record();
            var nether = test.getLevel().getServer().getLevel(Level.NETHER);
            visitor.player().teleportTo(nether, 0.5, 100, 0.5, Set.of(), 0, 0, false);
            test.assertTrue(visitor.player().level() == nether, "没过到下界");
            test.assertTrue(before.charges() == 1 && visitor.record().equals(before),
                    "换维度账变了：" + before + " → " + visitor.record());
            visitor.leave();
            test.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void interruptedChoiceIsFinishedOnNextJoin(GameTestHelper test) {
        // 记下了选哪卷、还没学成就断线：下次进服补上，只扣一次。
        UUID id = UUID.randomUUID();
        var steps = new Steps(test);
        steps.settled(id, first -> {
            String pick = first.record().offered().getFirst();
            LotsRecord record = first.record();
            LotsStore.write(first.player(), new LotsRecord(true, record.charges(), record.since(), record.offered(),
                    Optional.of(pick)));
            first.leave();
            steps.after(RELOG_GAP, () -> steps.settled(id, second -> {
                test.assertTrue(second.access(pick) == VolumeAccess.KNOWN && second.record().charges() == 0
                        && second.record().pending().isEmpty(), "没补完：" + second.record());
                second.leave();
                test.succeed();
            }));
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void lotTubeOpensAndKeepsTheDraw(GameTestHelper test) {
        BlockPos at = new BlockPos(2, 1, 2);
        test.setBlock(at, LotTube.block());
        var steps = new Steps(test);
        steps.settled(UUID.randomUUID(), visitor -> {
            // 空手点摆着的签筒：捧进主手摇，摇完才摆签。
            use(test, visitor, at);
            test.assertTrue(test.getBlockState(at).isAir() && visitor.player().getMainHandItem().is(LotTube.item()),
                    "空手点签筒没捧起来");
            test.assertTrue(visitor.offers().size() == 1, "还没摇完就摆了签");
            steps.when(() -> visitor.offers().size() == 2, "摇完没摆签", () -> {
                test.assertTrue(visitor.record().charges() == 1, "摇签扣了次数");
                // 次数用完以后捧着再摇不摆签，也不做动作。
                visitor.choose(visitor.record().offered().getFirst());
                shake(test, visitor);
                test.assertFalse(LotsRite.busy(visitor.player()), "没次数还在摇");
                steps.after(LotsRite.Kind.SHAKE.ticks() * 2, () -> {
                    test.assertTrue(visitor.offers().size() == 2, "没次数也摆了签");
                    visitor.leave();
                    test.succeed();
                });
            });
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void puttingTheTubeDownStopsTheShake(GameTestHelper test) {
        var steps = new Steps(test);
        steps.settled(UUID.randomUUID(), visitor -> {
            visitor.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(LotTube.item()));
            shake(test, visitor);
            test.assertTrue(LotsRite.busy(visitor.player()), "捧着签筒右键没摇");
            visitor.player().setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            steps.after(LotsRite.Kind.SHAKE.ticks() * 2, () -> {
                test.assertTrue(!LotsRite.busy(visitor.player()) && visitor.offers().size() == 1
                        && visitor.record().charges() == 1, "签筒离手了还摆签或扣次数");
                visitor.leave();
                test.succeed();
            });
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void incenseIsPlantedThenTheLotsAreLaidOut(GameTestHelper test) {
        var steps = new Steps(test);
        steps.settled(UUID.randomUUID(), visitor -> {
            ServerPlayer player = visitor.player();
            test.assertTrue(LotsRite.begin(player, LotsRite.Kind.INCENSE, LotsMod.service()), "上香没开始");
            test.assertTrue(!player.hasAttached(HeldIncense.STATE), "手还没抬就有香");
            // 每一刻都对：手里标着没插时身前没有香，标着插下的那支时那支就在；开始有了就不断。
            boolean[] seen = new boolean[2];
            steps.when(() -> {
                Integer held = player.getAttached(HeldIncense.STATE);
                var planted = player.level().getEntitiesOfClass(Display.ItemDisplay.class,
                        player.getBoundingBox().inflate(2), stick -> stick.entityTags().contains(LotsRite.INCENSE_TAG));
                if (held != null && held == HeldIncense.IN_HAND) {
                    test.assertTrue(planted.isEmpty() && !seen[1], "手里的还没插，身前已经有一支");
                    seen[0] = true;
                } else if (held != null) {
                    test.assertTrue(planted.size() == 1 && planted.getFirst().getId() == held, "插下的那支对不上");
                    seen[1] = true;
                } else {
                    test.assertTrue(!seen[0] || !planted.isEmpty(), "手里和身前都没有香");
                }
                test.assertTrue(player.getInventory().isEmpty(), "香跑进物品栏了");
                return visitor.offers().size() == 2;
            }, "上完香没摆签", () -> {
                test.assertTrue(seen[0] && seen[1], "手里没拿过香，或没交到炉里");
                test.assertTrue(!player.hasAttached(HeldIncense.STATE), "做完了手里还记着香");
                var sticks = player.level().getEntitiesOfClass(Display.ItemDisplay.class,
                        player.getBoundingBox().inflate(2), stick -> stick.entityTags().contains(LotsRite.INCENSE_TAG));
                test.assertTrue(sticks.size() == 1, "身前没插上香：" + sticks.size());
                double height = sticks.getFirst().getY() - player.getY();
                test.assertTrue(Math.abs(height - 1.15) < 0.05, "香插的高度不对：" + height);
                visitor.leave();
                test.succeed();
            });
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void walkingAwayDropsTheHeldIncense(GameTestHelper test) {
        var steps = new Steps(test);
        steps.settled(UUID.randomUUID(), visitor -> {
            ServerPlayer player = visitor.player();
            test.assertTrue(LotsRite.begin(player, LotsRite.Kind.INCENSE, LotsMod.service()), "上香没开始");
            steps.when(() -> player.hasAttached(HeldIncense.STATE), "举起来手里没香", () -> {
                player.teleportTo(player.getX(), player.getY() + 3, player.getZ());
                steps.after(2, () -> {
                    test.assertTrue(!LotsRite.busy(player) && !player.hasAttached(HeldIncense.STATE)
                            && visitor.offers().size() == 1, "走开了手里还有香，或照样摆了签");
                    visitor.leave();
                    test.succeed();
                });
            });
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void clearedIncenseStopsSmoking(GameTestHelper test) {
        var steps = new Steps(test);
        steps.settled(UUID.randomUUID(), visitor -> {
            ServerPlayer player = visitor.player();
            test.assertTrue(LotsRite.begin(player, LotsRite.Kind.INCENSE, LotsMod.service()), "上香没开始");
            steps.when(() -> visitor.offers().size() == 2, "上完香没摆签", () -> {
                var stick = player.level().getEntitiesOfClass(Display.ItemDisplay.class,
                        player.getBoundingBox().inflate(2), found -> found.entityTags().contains(LotsRite.INCENSE_TAG))
                        .getFirst();
                UUID id = stick.getUUID();
                test.assertTrue(LotsRite.smoking(id), "刚插的香没在冒烟");
                stick.discard();
                steps.after(2, () -> {
                    test.assertTrue(!LotsRite.smoking(id), "香撤掉了还在原地冒烟");
                    visitor.leave();
                    test.succeed();
                });
            });
        });
    }

    // 两臂练满的人（爆发 1.5 倍）：动画仓只收不超过原速的倍率，报快了整个动作连同摆签都不会发生。
    @GameTest(maxTicks = TIMEOUT)
    public void trainedArmsPickUpTheTubeAndDraw(GameTestHelper test) {
        BlockPos at = new BlockPos(2, 1, 2);
        test.setBlock(at, LotTube.block());
        trained(test, visitor -> use(test, visitor, at), LotsRite.Kind.SHAKE);
    }

    @GameTest(maxTicks = TIMEOUT)
    public void trainedArmsShakeTheHeldTubeAndDraw(GameTestHelper test) {
        // 这一条照真客户端走：右键的包交给服务端的收包队列处理。
        trained(test, visitor -> {
            var player = visitor.player();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(LotTube.item()));
            new ServerboundPlayerLoadedPacket().handle(player.connection);
            test.getLevel().getServer().packetProcessor().scheduleIfPossible(player.connection,
                    new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 1, 0, 0));
        }, LotsRite.Kind.SHAKE);
    }

    @GameTest(maxTicks = TIMEOUT)
    public void trainedArmsOfferIncenseAndDraw(GameTestHelper test) {
        trained(test, visitor -> LotsRite.begin(visitor.player(), LotsRite.Kind.INCENSE, LotsMod.service()),
                LotsRite.Kind.INCENSE);
    }

    private static void trained(GameTestHelper test, Consumer<Visitor> start, LotsRite.Kind kind) {
        var steps = new Steps(test);
        steps.settled(UUID.randomUUID(), visitor -> {
            double ratio = TrainedArms.train(visitor.player());
            test.assertTrue(ratio > 1.4, "两臂没练上去：" + ratio);
            start.accept(visitor);
            steps.after(3, () -> {
                test.assertTrue(LotsRite.busy(visitor.player()), "练满的人动作没开始 " + kind);
                test.assertTrue(visitor.playing(kind.clip), "没发动作 " + kind.clip);
                steps.when(() -> visitor.offers().size() == 2, "动作做完没摆签", () -> {
                    visitor.leave();
                    test.succeed();
                });
            });
        });
    }

    @GameTest
    public void ordinaryCandleIsNotAnAltar(GameTestHelper test) {
        // 不在土地庙里的蜡烛照原版。
        BlockPos at = new BlockPos(2, 1, 2);
        test.setBlock(at, Blocks.CANDLE);
        test.assertFalse(ShrineAltar.at(test.getLevel(), test.absolutePos(at)), "随便一支蜡烛也能求签");
        test.succeed();
    }

    private static Map<String, VolumeAccess> access(Visitor visitor, List<String> volumes) {
        Map<String, VolumeAccess> found = new HashMap<>();
        volumes.forEach(volume -> found.put(volume, visitor.access(volume)));
        return found;
    }

    private static void shake(GameTestHelper test, Visitor visitor) {
        visitor.player().gameMode.useItem(visitor.player(), test.getLevel(), visitor.player().getMainHandItem(),
                InteractionHand.MAIN_HAND);
    }

    private static void use(GameTestHelper test, Visitor visitor, BlockPos at) {
        BlockPos absolute = test.absolutePos(at);
        visitor.player().gameMode.useItemOn(visitor.player(), test.getLevel(), visitor.player().getMainHandItem(),
                InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false));
    }
}
