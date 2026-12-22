package dev.kizuna.meridian.lots;

import static org.apache.commons.lang3.Validate.isTrue;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.workspace.UiVersion;
import dev.kizuna.meridian.lots.client.IncenseHand;
import dev.kizuna.meridian.lots.clienttest.LotsLens;
import dev.kizuna.meridian.origin.fabric.client.RecordingClock;
import dev.kizuna.meridian.technique.fabric.TechniqueFabric;
import dev.kizuna.meridian.technique.server.TechniqueService.VolumeAccess;
import io.wispforest.owo.ui.component.ButtonComponent;
import io.wispforest.owo.ui.core.OwoUIAdapter;
import io.wispforest.owo.ui.core.UIComponent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.locale.Language;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * 真客户端录像：新建世界，照玩家的流程用鼠标选出身，盖印以后自动摆出抽签，点开一支、选定、学会。
 * 新版签筒和旧版纸卡各走一遍，每遍一个新世界；每刻一帧存到 ../lots-frames/&lt;段&gt;/，frames.tsv 记每帧的时刻和开着的界面。
 */
public final class LotsRecording implements FabricClientGameTest {
    private static final Path FRAMES = Path.of("../lots-frames");
    private static final Path REPORT = Path.of("../lots-client-results.txt");
    private static final String ORIGIN = "screen.meridian_origin.";
    private static final String LOTS = "screen." + LotsMod.MOD_ID + ".";
    /** 新版签筒里头一支签的中心和签距，见出身的 OriginLotsLayout。 */
    private static final int SLIP_X = 93;
    private static final int SLIP_PITCH = 27;
    private static final int SLIP_Y = 100;
    private static final int OPENING = 2400;
    private static final int WAIT = 400;
    /** 摆好、点开、问一遍以后各停多久，让人看得清。 */
    private static final int LOOK = 50;
    private static final int READ = 80;
    private static final int ASK = 30;
    private static final int AFTER = 80;
    /** 底栏占的高度；滚轮最多滚几格、每格停几刻。 */
    private static final int FOOTER = 54;
    private static final int MAX_NOTCHES = 60;
    private static final int NOTCH_TICKS = 3;

    private ClientGameTestContext context;
    private Path directory;
    private final List<String> rows = new ArrayList<>();
    private long started;

    @Override
    public void runTest(ClientGameTestContext test) {
        context = test;
        var report = new StringBuilder();
        boolean passed = true;
        for (UiVersion version : List.of(UiVersion.MODERN, UiVersion.CLASSIC)) {
            try {
                film(version);
                report.append(version).append(" 完整走通\n");
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            } catch (IllegalArgumentException failure) {
                // 一版有毛病不白费另一版，走完一起报。
                passed = false;
                report.append(version).append(' ').append(failure.getMessage()).append('\n');
            }
        }
        try {
            Files.writeString(REPORT, "success=" + passed + "\n" + report);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        isTrue(passed, "%s", report);
    }

    private void film(UiVersion version) throws IOException {
        directory = Files.createDirectories(FRAMES.resolve(version.name().toLowerCase(java.util.Locale.ROOT)));
        rows.clear();
        context.runOnClient(client -> {
            client.options.pauseOnLostFocus = false;
            if (InventoryUiClient.runtime().uiVersion() != version) {
                InventoryUiClient.runtime().uiVersion(version);
            }
        });
        try (var world = context.worldBuilder().create()) {
            started = System.nanoTime();
            boolean modern = version == UiVersion.MODERN;
            await("出身界面没开", OPENING, client -> origin(client.gui.screen()));
            roll(LOOK);
            pick(modern, ORIGIN, 0, LOOK);
            awaitLots();
            roll(LOOK * 2);
            pick(modern, LOTS, 1, READ);
            await("选定以后界面没合上", WAIT, client -> !lots(client.gui.screen()));
            roll(AFTER);
            world.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                long learned = LotsPool.marked(TechniqueFabric.service().registry()).stream()
                        .filter(volume -> TechniqueFabric.service().volumeAccess(player.getUUID(), volume.getId())
                                == VolumeAccess.KNOWN).count();
                isTrue(learned >= 1 && LotsStore.read(player).charges() == 0, "没学会：会 %s 卷，%s", learned,
                        LotsStore.read(player));
            });
            if (modern) {
                photograph(world);
                rites(world);
            }
        } finally {
            Files.write(directory.resolve("frames.tsv"), rows);
        }
    }

    /** 签筒摆在地上远近各拍一张，再拍物品栏里的图标。 */
    private void photograph(TestSingleplayerContext world) throws IOException {
        Path stills = Files.createDirectories(FRAMES.resolve("stills"));
        String tube = LotsMod.id("lot_tube").toString();
        var server = world.getServer();
        context.setScreen(() -> null);
        // 铺一块木板地、清出空处，签筒摆在正前方两格，旁边放个花盆比大小。
        for (String command : List.of("time set noon", "weather clear", "gamemode survival @a", "clear @a",
                "execute as @p at @s align xyz run tp @s ~0.5 ~ ~0.5 0 30",
                "execute at @p run fill ~-4 ~ ~-2 ~4 ~4 ~7 air",
                "execute at @p run fill ~-4 ~-1 ~-2 ~4 ~-1 ~7 oak_planks",
                "execute at @p run setblock ~ ~ ~2 " + tube,
                "execute at @p run setblock ~1 ~ ~2 flower_pot",
                "item replace entity @p hotbar.1 with " + tube, "item replace entity @p inventory.0 with " + tube)) {
            server.runCommand(command);
        }
        context.waitTicks(LOOK);
        isTrue(context.computeOnClient(client -> client.level.getBlockState(client.player.blockPosition().south(2))
                .is(LotTube.block())), "签筒没摆到地上");
        still(stills.resolve("ground.png"));
        server.runCommand("execute as @p at @s run tp @s ~ ~ ~0.9 0 48");
        context.waitTicks(LOOK);
        still(stills.resolve("ground-near.png"));
        context.getInput().pressKey(options -> options.keyInventory);
        context.waitTicks(LOOK);
        isTrue(context.computeOnClient(client -> client.gui.screen() != null), "物品栏没打开");
        still(stills.resolve("inventory.png"));
    }

    /**
     * 求签前的两段身体动作，第三人称（正面）和第一人称各拍一遍：空手点摆着的签筒捧起来摇、捧在手里对空右键摇、
     * 神龛前上香（庙要剧情铺，这里在石台上摆支蜡烛，直接走上香入口）。每段摆出签以后按 Esc 合上，次数留着。
     */
    private void rites(TestSingleplayerContext world) throws IOException {
        Path saved = directory;
        var server = world.getServer();
        context.setScreen(() -> null);
        String tube = LotsMod.id("lot_tube").toString();
        for (String command : List.of("clear @a", "execute as @p at @s align xyz run tp @s ~0.5 ~ ~0.5 0 0",
                "execute at @p run fill ~-4 ~ ~-6 ~4 ~4 ~7 air",
                "execute at @p run fill ~-4 ~-1 ~-6 ~4 ~-1 ~7 oak_planks")) {
            server.runCommand(command);
        }
        for (boolean first : List.of(false, true)) {
            // 第三人称不用原版正面镜头（离人 4 格，人只占画面一成半），改由 LotsLens 把摄像机挪到人身边近拍。
            context.runOnClient(client -> {
                client.options.setCameraType(first ? net.minecraft.client.CameraType.FIRST_PERSON
                        : net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                // 正面镜头不要界面；第一人称要看见手，隐藏界面会连手一起藏掉，所以留着。
                if (client.gui.hud.isHidden() == first) {
                    client.gui.hud.toggle();
                }
            });
            String view = first ? "first" : "front";
            // 近机位只管拍人，玩家低头看手里的东西就行；正面的动作由服务端直接触发。
            String pitch = first ? "55" : "20";
            // 空手点地上的签筒：低头看着它右键。
            grant(world);
            clearIncense(world);
            server.runCommand("clear @a");
            server.runCommand("execute at @p run setblock ~ ~ ~1 " + tube);
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 " + pitch);
            if (!first) {
                // 右前方，人和地上的签筒都入画。
                lens(new Vec3(-0.9, 1.15, 2.1), new Vec3(0, 0.75, 0.4));
            }
            rite("rite-pickup-" + view, first
                    ? () -> context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT)
                    : () -> server.runOnServer(running -> {
                        ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
                        BlockPos at = player.blockPosition().south();
                        player.gameMode.useItemOn(player, player.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                                new BlockHitResult(Vec3.atCenterOf(at), Direction.NORTH, at, false));
                    }));
            isTrue(context.computeOnClient(client -> client.player.getMainHandItem().is(LotTube.item())),
                    "空手点签筒没捧进手里");
            // 捧着对空右键摇。
            grant(world);
            // 第一人称捧着的签筒在视线下方，微微低头才看得见手和筒。
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 " + (first ? "30" : "10"));
            if (!first) {
                // 正面近拍，半身到全身。
                lens(new Vec3(-0.25, 1.2, 1.9), new Vec3(0, 0.95, 0));
            }
            // 低头时右键会点中地面，捧着的签筒就摆回地上了（这是正常玩法），所以摇签由服务端直接按「对空使用」触发。
            rite("rite-shake-" + view, () -> server.runOnServer(running -> {
                ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
                player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
            }));
            // 上香：身前一格摆石台和蜡烛，香插在石台上。
            grant(world);
            clearIncense(world);
            server.runCommand("clear @a");
            server.runCommand("execute at @p run setblock ~ ~ ~1 chiseled_stone_bricks");
            // 蜡烛下面也要垫一块，不然悬在半空。
            server.runCommand("execute at @p run setblock ~1 ~ ~1 chiseled_stone_bricks");
            server.runCommand("execute at @p run setblock ~1 ~1 ~1 candle[lit=true]");
            server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 " + (first ? "25" : "15"));
            if (!first) {
                // 右侧偏前（插香的右手这边），人和石台都入画；再往前石台就挡住腿了。
                lens(new Vec3(-1.9, 1.35, 0.7), new Vec3(0, 0.85, 0.45));
            }
            rite("rite-incense-" + view, () -> server.runOnServer(running -> LotsRite.begin(
                    running.getPlayerList().getPlayers().getFirst(), LotsRite.Kind.INCENSE, LotsMod.service())));
            checkIncense("rite-incense-" + view);
            server.runCommand("execute at @p run fill ~ ~ ~1 ~1 ~1 ~1 air");
            if (!first) {
                context.runOnClient(client -> LotsLens.clear());
            }
        }
        clearIncense(world);
        context.runOnClient(client -> {
            if (client.gui.hud.isHidden()) {
                client.gui.hud.toggle();
            }
        });
        context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
        directory = saved;
    }

    /** 第三人称近机位。eye 是镜头位置、look 是对准的点，都相对玩家脚下（玩家面朝南）。 */
    private void lens(Vec3 eye, Vec3 look) {
        context.runOnClient(client -> {
            Vec3 feet = client.player.position();
            LotsLens.aim(feet.add(eye), feet.add(look));
        });
    }

    /** 上一段插的香还在冒烟，会混进下一段画面，先撤掉。 */
    private void clearIncense(TestSingleplayerContext world) {
        world.getServer().runCommand("kill @e[type=item_display,tag=" + LotsRite.INCENSE_TAG + "]");
    }

    private void grant(TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> LotsMod.service().grant(server.getPlayerList().getPlayers().getFirst()));
    }

    /** 拍一段：停一会儿、动手、等签摆出来、看一会儿、Esc 合上。 */
    private void rite(String name, Runnable act) throws IOException {
        directory = Files.createDirectories(FRAMES.resolve(name));
        // 上一趟录得更长时会剩下多出来的帧，先清掉。
        try (var old = Files.newDirectoryStream(directory, "*.png")) {
            for (Path frame : old) {
                Files.delete(frame);
            }
        }
        rows.clear();
        started = System.nanoTime();
        try {
            roll(10);
            rows.add("# 动手");
            act.run();
            for (int tick = 0; tick < WAIT && !context.computeOnClient(client -> lots(client.gui.screen())); tick++) {
                roll(1);
            }
            isTrue(context.computeOnClient(client -> lots(client.gui.screen())), "%s：做完动作没摆出签", name);
            // 成片里页面只留一遍、两秒（make.sh 按这两行标记剪），动作段不带页面。
            rows.add("# 出签");
            roll(40);
            rows.add("# 合上");
            context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
            roll(10);
        } finally {
            Files.write(directory.resolve("frames.tsv"), rows);
        }
    }

    private void still(Path path) {
        context.runOnClient(client -> capture(client, path));
    }

    /** 点开第几支（张）、看一会儿、点选定、再答一遍。 */
    private void pick(boolean modern, String screen, int index, int read) {
        if (modern) {
            click(SLIP_X + index * SLIP_PITCH, SLIP_Y);
            await("签没点开", WAIT, client -> button(client.gui.screen(), screen, "choose").isPresent());
            roll(read);
            press(screen, "choose");
        } else {
            roll(read);
            Finder card = client -> cards(client.gui.screen()).stream().skip(index).findFirst();
            wheelTo(card);
            press("选这张没有按钮", card);
        }
        await("没有再问一遍", WAIT, client -> button(client.gui.screen(), screen, "confirm.yes").isPresent());
        roll(ASK);
        press(screen, "confirm.yes");
    }

    private void press(String screen, String part) {
        press("找不到按钮 " + part, client -> button(client.gui.screen(), screen, part));
    }

    private interface Finder {
        Optional<AbstractWidget> find(Minecraft client);
    }

    private void press(String missing, Finder finder) {
        int[] at = context.computeOnClient(client -> finder.find(client)
                .map(widget -> new int[] {widget.getX() + widget.getWidth() / 2, widget.getY() + widget.getHeight() / 2})
                .orElse(null));
        isTrue(at != null, "%s", missing);
        click(at[0], at[1]);
    }

    /** 窗口窄时纸卡上下排，按钮在一屏以外：照玩家那样滚轮滚到看得见为止。 */
    private void wheelTo(Finder finder) {
        for (int notch = 0; notch < MAX_NOTCHES; notch++) {
            boolean below = context.computeOnClient(client -> finder.find(client)
                    .map(widget -> widget.getY() + widget.getHeight() > client.getWindow().getGuiScaledHeight() - FOOTER)
                    .orElse(false));
            if (!below) {
                return;
            }
            if (notch == 0) {
                context.getInput().setCursorPos(context.computeOnClient(client -> client.getWindow().getScreenWidth() / 2.0),
                        context.computeOnClient(client -> client.getWindow().getScreenHeight() / 2.0));
            }
            context.getInput().scroll(-1);
            roll(NOTCH_TICKS);
        }
        isTrue(false, "滚了 %s 格还没露出按钮", MAX_NOTCHES);
    }

    private void click(int x, int y) {
        // 界面坐标换成窗口坐标，走真实的鼠标。
        double scale = context.computeOnClient(client -> (double) client.getWindow().getScreenWidth()
                / client.getWindow().getGuiScaledWidth());
        context.getInput().setCursorPos(x * scale, y * scale);
        roll(4);
        rows.add("# 点 " + x + "," + y);
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
    }

    /** 有的出身会授一卷，卷轴先摆出来；照玩家那样看一眼、按 Esc 合上，抽签才轮到。 */
    private void awaitLots() {
        await("选完出身没摆出抽签", OPENING, client -> client.gui.screen() != null && !origin(client.gui.screen()));
        if (!context.computeOnClient(client -> lots(client.gui.screen()))) {
            roll(LOOK);
            rows.add("# 合上授的卷");
            context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
            await("合上授的卷以后没摆出抽签", WAIT, client -> lots(client.gui.screen()));
        }
    }

    // 出身和抽签共用一套界面，按钮的字也一样，只能按标题分。
    private static boolean origin(Screen screen) {
        return titled(screen, ORIGIN);
    }

    private static boolean lots(Screen screen) {
        return titled(screen, LOTS);
    }

    private static boolean titled(Screen screen, String prefix) {
        return screen != null && screen.getTitle().getString()
                .equals(Language.getInstance().getOrDefault(prefix + "title"));
    }

    private static Optional<AbstractWidget> button(Screen screen, String prefix, String part) {
        String text = Language.getInstance().getOrDefault(prefix + part);
        return widgets(screen).stream().filter(widget -> widget.visible && widget.getMessage().getString().equals(text))
                .findFirst();
    }

    /** 旧版纸卡每张下面那个按钮。 */
    private static List<AbstractWidget> cards(Screen screen) {
        List<AbstractWidget> found = new ArrayList<>();
        for (ButtonComponent button : owo(screen)) {
            // owo 给原版按钮加的接口要转一下才看得到。
            String id = ((UIComponent) (Object) button).id();
            if (id != null && id.startsWith("choose-")) {
                found.add(button);
            }
        }
        return found;
    }

    private static List<AbstractWidget> widgets(Screen screen) {
        List<AbstractWidget> found = new ArrayList<>(owo(screen));
        if (screen != null) {
            screen.children().stream().filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast)
                    .forEach(found::add);
        }
        return found;
    }

    private static List<ButtonComponent> owo(Screen screen) {
        List<ButtonComponent> found = new ArrayList<>();
        if (screen != null) {
            for (var child : screen.children()) {
                if (child instanceof OwoUIAdapter<?> adapter) {
                    adapter.rootComponent.forEachDescendant(part -> {
                        if (part instanceof ButtonComponent button) {
                            found.add(button);
                        }
                    });
                }
            }
        }
        return found;
    }

    private void await(String missing, int limit, Predicate<Minecraft> ready) {
        for (int tick = 0; tick < limit; tick++) {
            if (context.computeOnClient(ready::test)) {
                return;
            }
            // 等世界加载那一段没开界面，不存帧。
            boolean open = context.computeOnClient(client -> client.gui.screen() != null && client.player != null);
            if (open) {
                roll(1);
            } else {
                context.waitTick();
            }
        }
        isTrue(false, "%s，开着的是 %s", missing, context.computeOnClient(client -> String.valueOf(client.gui.screen())));
    }

    private void roll(int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            context.waitTick();
            String name = String.format("%05d.png", rows.size());
            String screen = context.computeOnClient(client -> {
                RecordingClock.tick(client.gui.screen());
                capture(client, directory.resolve(name));
                return (client.gui.screen() == null ? "-" : client.gui.screen().getClass().getSimpleName())
                        + "\t" + incense(client);
            });
            rows.add(name + "\t" + (System.nanoTime() - started) / 1_000_000 + "\t" + screen);
        }
    }

    /** 这一帧画得出来的香：手里几支、插着几支。 */
    private static String incense(Minecraft client) {
        if (client.level == null || client.player == null) {
            return "-";
        }
        int planted = 0;
        for (var entity : client.level.entitiesForRendering()) {
            if (entity instanceof Display.ItemDisplay stick && IncenseHand.drawn(stick)) {
                planted++;
            }
        }
        return (IncenseHand.holding(client.player) ? 1 : 0) + "+" + planted;
    }

    /** 上香那段：手里见香起，到摆签为止，每一帧恰好一支，先在手里后在炉里。 */
    private void checkIncense(String name) {
        List<String> counts = rows.stream().takeWhile(row -> !row.equals("# 出签")).filter(row -> !row.startsWith("#"))
                .map(row -> row.substring(row.lastIndexOf('\t') + 1)).dropWhile("0+0"::equals).toList();
        int held = (int) counts.stream().takeWhile("1+0"::equals).count();
        isTrue(held > 20 && held < counts.size() && counts.stream().skip(held).allMatch("0+1"::equals),
                "%s：手里和炉里的香没接上：%s", name, counts);
    }

    private static void capture(Minecraft client, Path path) {
        // 在客户端线程把当前画面重画一遍再存，相邻两帧就是相邻两刻。
        var renderer = client.gameRenderer;
        renderer.update(DeltaTracker.ONE);
        renderer.extract(DeltaTracker.ONE, true /* renderLevel */);
        renderer.render(DeltaTracker.ONE, true /* renderLevel */);
        RenderSystem.getDevice().createCommandEncoder().submit();
        Screenshot.takeScreenshot(renderer.mainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(path);
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
    }
}
