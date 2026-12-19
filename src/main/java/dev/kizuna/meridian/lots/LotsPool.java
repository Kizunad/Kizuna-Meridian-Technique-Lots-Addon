package dev.kizuna.meridian.lots;

import dev.kizuna.meridian.protocol.pb.BodyMessages.Realm;
import dev.kizuna.meridian.technique.fabric.TechniqueFabric;
import dev.kizuna.meridian.technique.fabric.TechniqueScrollItems;
import dev.kizuna.meridian.technique.protocol.pb.TechniqueMessages.TechniqueDefinition;
import dev.kizuna.meridian.technique.protocol.pb.TechniqueMessages.TechniqueVolume;
import dev.kizuna.meridian.technique.server.TechniqueRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * 这名玩家眼下抽得到的卷。
 *
 * @param volumes 没学全、现在就学得了的
 * @param locked 还有标了可抽、但前置或身体条件不够而没出的
 * @param readable 身体读得到；读不到时另外两项没有意义
 */
record LotsPool(List<String> volumes, boolean locked, boolean readable) {
    static LotsPool of(ServerPlayer player, Set<String> excluded) {
        var service = TechniqueFabric.service();
        if (service.observe(player.getUUID()).isEmpty()) {
            return new LotsPool(List.of(), false, false);
        }
        List<String> volumes = new ArrayList<>();
        boolean locked = false;
        for (TechniqueVolume volume : marked(service.registry())) {
            if (excluded.contains(volume.getId())) {
                continue;
            }
            switch (service.volumeAccess(player.getUUID(), volume.getId())) {
                case LEARNABLE -> volumes.add(volume.getId());
                case PREREQUISITE, BODY -> locked = true;
                case KNOWN, UNAVAILABLE -> { }
            }
        }
        return new LotsPool(volumes, locked, true);
    }

    /** 功法附属标了可抽、有卷轴物品、最低境界是游炁的卷。 */
    static List<TechniqueVolume> marked(TechniqueRegistry registry) {
        return registry.volumes().stream()
                .filter(TechniqueVolume::getDrawPool)
                .filter(volume -> TechniqueScrollItems.scrolls().containsKey(scroll(volume.getId())))
                .filter(volume -> volume.getTechniquesList().stream().anyMatch(reference -> registry.find(reference)
                        .map(TechniqueDefinition::getMinimumRealm).filter(Realm.WANDERING_QI::equals).isPresent()))
                .toList();
    }

    static Identifier scroll(String volume) {
        return Identifier.parse(volume + "_scroll");
    }
}
