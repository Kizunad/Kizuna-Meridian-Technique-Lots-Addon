package dev.kizuna.meridian.lots;

import static org.apache.commons.lang3.Validate.isTrue;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.workspace.UiVersion;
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
import net.minecraft.server.level.ServerPlayer;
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
                return client.gui.screen() == null ? "-" : client.gui.screen().getClass().getSimpleName();
            });
            rows.add(name + "\t" + (System.nanoTime() - started) / 1_000_000 + "\t" + screen);
        }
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
