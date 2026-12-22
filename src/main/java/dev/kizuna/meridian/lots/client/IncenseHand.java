package dev.kizuna.meridian.lots.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.kizuna.meridian.lots.HeldIncense;
import dev.kizuna.playeranimation.client.FirstPersonBody;
import dev.kizuna.playeranimation.client.RenderGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把手里的香填进玩家渲染状态的主手一格：动画仓第三人称和第一人称的身体都照这一格画，不动真物品栏。
 * 插下那一刻不看服务端什么时候说，只看插下的那支画不画得出来：它一画得出来手里的就不画，两支不会同时在，也不会都不在。
 */
public final class IncenseHand {
    private static final Logger LOG = LoggerFactory.getLogger(IncenseHand.class);
    /** 插下以后几刻推到炉里的真位置。 */
    private static final float PUSH_TICKS = 4;
    /** 刚插下的才推；早就插好、这会儿才看见的不推。 */
    private static final int FRESH_TICKS = 10;
    /** 手里那支最后一次画出来离现在超过这么多刻就不作数（中途切过视角）。 */
    private static final long SEEN_TICKS = 5;
    private static boolean warned;
    /** 正在推的那支，和它头一次画出来时的刻数：手里那支撤掉的同一帧从手那里起步。 */
    private static Display.ItemDisplay pushed;
    private static float pushedFrom;
    /** 起步时手里那支比插下的真位置差多少；没画过手里的就是零，不推。 */
    private static Vec3 pushedBy = Vec3.ZERO;
    /** 自己第一人称这一趟填进手里的那份渲染状态，和它上一次画出来的中心（世界坐标）、时刻。 */
    private static ItemStackRenderState ownHand;
    private static Vec3 seenAt;
    private static long seenTime;

    private IncenseHand() { }

    /** 这一帧手里有没有香。 */
    public static boolean holding(LivingEntity player) {
        Integer state = player.getAttached(HeldIncense.STATE);
        return state != null && (state == HeldIncense.IN_HAND
                || !(player.level().getEntity(state) instanceof Display.ItemDisplay stick) || !drawn(stick));
    }

    /** 展示实体刚到客户端、还没走过一刻时是画不出来的。 */
    public static boolean drawn(Display.ItemDisplay stick) {
        return stick.renderState() != null && stick.itemRenderState() != null;
    }

    /**
     * 物品往外提交时调：是自己第一人称手里那支香，就记下它这一帧真正画在哪。
     * 动画仓在第一人称里把身体往后画，还抵掉剪辑里胯往前的位移，差多少随姿势变，所以量实际的，不写死。
     */
    public static void seen(ItemStackRenderState item, PoseStack matrices) {
        if (item != ownHand) {
            return;
        }
        try {
            // 这时的矩阵是相对镜头位置的世界方向，display 变换算在包围盒里。
            Vector3f center = matrices.last().pose()
                    .transformPosition(item.getModelBoundingBox().getCenter().toVector3f(), new Vector3f());
            Minecraft client = Minecraft.getInstance();
            seenAt = client.gameRenderer.mainCamera().position().add(center.x, center.y, center.z);
            seenTime = client.level.getGameTime();
        } catch (RuntimeException failure) {
            guard(failure);
        }
    }

    /**
     * 自己第一人称插香：插下的那支先画在手里那支最后的位置，几刻里推到真位置，不然换过去那一帧会跳。
     * 只挪自己这一眼看到的，第三人称和别人看到的本来就对得上。
     */
    public static void push(Display.ItemDisplay stick, ItemDisplayEntityRenderState state, float partialTick) {
        try {
            if (stick.tickCount > FRESH_TICKS + PUSH_TICKS || !drawn(stick)
                    || !(Minecraft.getInstance().getCameraEntity() instanceof AbstractClientPlayer player)) {
                return;
            }
            Integer planted = player.getAttached(HeldIncense.STATE);
            if (planted == null || planted != stick.getId() || !FirstPersonBody.active(player)) {
                return;
            }
            float age = stick.tickCount + partialTick;
            if (pushed != stick) {
                pushed = stick;
                pushedFrom = age;
                boolean fresh = stick.tickCount <= FRESH_TICKS && seenAt != null
                        && Math.abs(player.level().getGameTime() - seenTime) <= SEEN_TICKS;
                // 香的模型左右前后居中，插下的那支只绕竖轴转，中心就在实体正上方。
                pushedBy = fresh ? seenAt.subtract(state.x,
                        state.y + state.item.getModelBoundingBox().getCenter().y, state.z) : Vec3.ZERO;
                seenAt = null;
                ownHand = null;
            }
            double left = 1 - Mth.smoothstep(Mth.clamp((age - pushedFrom) / PUSH_TICKS, 0, 1));
            state.x += pushedBy.x * left;
            state.y += pushedBy.y * left;
            state.z += pushedBy.z * left;
        } catch (RuntimeException failure) {
            guard(failure);
        }
    }

    /** 原版填完双手以后调。 */
    public static void fill(LivingEntity entity, ArmedEntityRenderState state, ItemModelResolver resolver) {
        if (!(entity instanceof AbstractClientPlayer player)) {
            return;
        }
        // 左撇子整段动作是镜像的，香在左手。
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        ItemStackRenderState slot = right ? state.rightHandItemState : state.leftHandItemState;
        try {
            if (!holding(player)) {
                return;
            }
            ItemStack look = HeldIncense.look();
            resolver.updateForLiving(slot, look, right ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                    : ItemDisplayContext.THIRD_PERSON_LEFT_HAND, player);
            if (right) {
                state.rightHandItemStack = look;
            } else {
                state.leftHandItemStack = look;
            }
            if (FirstPersonBody.rendering(player)) {
                ownHand = slot;
            }
        } catch (RuntimeException failure) {
            guard(failure);
            slot.clear();
        }
    }

    /** 和动画仓的渲染兜底同一条规矩：开发和测试照抛；正式包里不崩，这一帧空手或照真位置画，只提示一次。 */
    private static void guard(RuntimeException failure) {
        if (RenderGuard.strict()) {
            throw failure;
        }
        if (!warned) {
            warned = true;
            LOG.warn("上香的香画不对，这一帧跳过；只提示这一次", failure);
        }
    }
}
