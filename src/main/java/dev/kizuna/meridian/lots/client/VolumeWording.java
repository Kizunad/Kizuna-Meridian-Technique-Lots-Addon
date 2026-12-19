package dev.kizuna.meridian.lots.client;

import dev.kizuna.meridian.lots.LotsMod;
import dev.kizuna.meridian.lots.rules.SlipName;
import dev.kizuna.meridian.origin.fabric.client.LotsWording;
import dev.kizuna.meridian.origin.protocol.pb.OriginMessages.OriginCard;
import dev.kizuna.meridian.technique.fabric.TechniqueScrollItem;
import dev.kizuna.meridian.technique.fabric.TechniqueScrollItems;
import dev.kizuna.meridian.technique.server.TechniqueScrollCatalog.NamedTechnique;
import dev.kizuna.meridian.technique.server.TechniqueScrollCatalog.Scroll;
import dev.kizuna.meridian.technique.server.TechniqueScrollText;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** 签文上的字：都取自功法目录和各功法附属自己的语言文件，和卷轴说明、阅读页用同一批键。 */
final class VolumeWording implements LotsWording {
    static final VolumeWording INSTANCE = new VolumeWording();
    private static final String SCREEN = "screen." + LotsMod.MOD_ID + ".";
    private static final String FINAL = "final";
    /** 这一回还有签因为条件不够没出。 */
    private boolean locked;

    private VolumeWording() { }

    void locked(boolean value) {
        locked = value;
    }

    @Override
    public String screen() {
        return SCREEN;
    }

    @Override
    public Component text(String part, Object... args) {
        // 底栏那一句：有签没出就换成说明这件事的。
        return Component.translatable(SCREEN + (locked && part.equals(FINAL) ? "final.locked" : part), args);
    }

    @Override
    public Component name(OriginCard card) {
        // 有的卷名带着书名和第几卷，签上只写得下最后一段；书名另有一行。
        return Component.literal(SlipName.of(Component.translatableWithFallback(
                TechniqueScrollText.key("volume", card.getId()), scroll(card).name()).getString()));
    }

    @Override
    public Optional<Component> hook(OriginCard card) {
        // 书名。
        Scroll scroll = scroll(card);
        return Optional.of(Component.translatableWithFallback(
                TechniqueScrollText.key("book", scroll.volume().getBookId()), scroll.bookName()));
    }

    @Override
    public Component story(OriginCard card) {
        // 一共几式，再接整本书的规矩（拿什么兵器）和这一卷自己的话；没写的不占行。
        Scroll scroll = scroll(card);
        var story = Component.translatable(SCREEN + "forms", scroll.techniques().size());
        for (String key : List.of(TechniqueScrollText.key("book", scroll.volume().getBookId()) + ".note",
                TechniqueScrollText.key("volume", card.getId()) + ".note")) {
            if (Language.getInstance().has(key)) {
                story.append("\n").append(Component.translatable(key));
            }
        }
        return story;
    }

    @Override
    public List<Component> talents(OriginCard card) {
        // 每一式的名字和要的境界、真元。
        return scroll(card).techniques().stream().map(VolumeWording::form).toList();
    }

    @Override
    public List<Component> threats(OriginCard card) {
        // 各式要先开的经脉，同一句只写一遍。
        List<Component> lines = new ArrayList<>();
        for (NamedTechnique technique : scroll(card).techniques()) {
            TechniqueScrollItem.meridianRequirements(technique).stream().filter(line -> !lines.contains(line))
                    .forEach(lines::add);
        }
        return lines;
    }

    @Override
    public Identifier portrait(OriginCard card) {
        // 没有单独的画像，界面画卷轴图标；以后要配图就放在这个位置。
        Identifier id = Identifier.parse(card.getId());
        return Identifier.fromNamespaceAndPath(id.getNamespace(), "textures/gui/technique_lots/" + id.getPath() + ".png");
    }

    private static Component form(NamedTechnique technique) {
        return Component.translatable(SCREEN + "form", Component.translatableWithFallback(
                TechniqueScrollText.key("technique", technique.reference().getId()), technique.fallbackName()),
                TechniqueScrollItem.text(TechniqueScrollText.summaryLine(technique.definition())));
    }

    private static Scroll scroll(OriginCard card) {
        // 服务端只发有卷轴物品的卷，两端装的是同一批附属。
        var item = TechniqueScrollItems.scrolls().get(Identifier.parse(card.getIcon()));
        if (item == null) {
            throw new IllegalStateException("没有这一卷的卷轴：" + card.getIcon());
        }
        return item.scroll();
    }
}
