package com.mrdim.slapmod.client;

import com.mrdim.slapmod.common.ChargedVariant;
import com.mrdim.slapmod.common.SlapStyle;
import com.mrdim.slapmod.network.S2CChargedStartPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.fml.ModList;

public final class ClientState {
    private static int cooldownTicks = 0;
    private static int firstPersonAnimTicks = 0;
    private static int firstPersonAnimTotalTicks = 1;
    private static boolean firstPersonHit = false;
    private static boolean firstPersonRear = false;
    private static SlapStyle firstPersonStyle = SlapStyle.NORMAL;

    public static void tick() {
        if (cooldownTicks > 0) {
            cooldownTicks--;
        }
        if (firstPersonAnimTicks > 0) {
            firstPersonAnimTicks--;
        }
        SlapFx.tick();
        ExcaliburFx.tick();
        SlimeFx.tick();
    }

    public static int getCooldownTicks() {
        return cooldownTicks;
    }

    public static void setCooldownTicks(int ticks) {
        cooldownTicks = Math.max(0, ticks);
    }

    public static boolean isFirstPersonSlapping() {
        return firstPersonAnimTicks > 0;
    }

    public static float getFirstPersonProgress(float partialTick) {
        if (firstPersonAnimTicks <= 0) {
            return 1.0F;
        }
        float remaining = Math.max(0.0F, firstPersonAnimTicks - partialTick);
        return Math.min(1.0F, Math.max(0.0F, (firstPersonAnimTotalTicks - remaining) / firstPersonAnimTotalTicks));
    }

    public static boolean isFirstPersonHit() {
        return firstPersonHit;
    }

    public static boolean isFirstPersonRear() {
        return firstPersonRear;
    }

    public static SlapStyle getFirstPersonStyle() {
        return firstPersonStyle;
    }

    public static void onSlapAnimPacket(int attackerEntityId, boolean hitEntity, boolean rearHit, int styleId,
                                        int targetEntityId, double impactX, double impactY, double impactZ) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        SlapStyle style = SlapStyle.byId(styleId);
        Entity entity = mc.level.getEntity(attackerEntityId);
        if (entity == mc.player) {
            firstPersonStyle = style;
            firstPersonAnimTotalTicks = Math.max(1, style.getFpAnimTicks());
            firstPersonAnimTicks = firstPersonAnimTotalTicks;
            firstPersonHit = hitEntity;
            firstPersonRear = rearHit;
            SlapFx.trigger(style, rearHit, hitEntity, targetEntityId, impactX, impactY, impactZ);
        }

        if (entity instanceof AbstractClientPlayer player) {
            boolean animated = ModList.get().isLoaded("playeranimator") && PlayerAnimBridge.playSlap(player, style, hitEntity);
            if (!animated) {
                player.swing(InteractionHand.MAIN_HAND, true);
            }
        }
    }

    public static void onChargedStart(S2CChargedStartPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        ChargedVariant variant = ChargedVariant.byId(msg.variantId());
        if (variant == ChargedVariant.SLIME) {
            ExcaliburFx.reset();
            SlimeFx.start(msg);
            return;
        }
        SlimeFx.reset();
        ExcaliburFx.start(msg);
        if (mc.level == null) {
            return;
        }
        Entity entity = mc.level.getEntity(msg.attackerEntityId());
        if (entity instanceof AbstractClientPlayer player) {
            if (ModList.get().isLoaded("playeranimator")) {
                PlayerAnimBridge.playExcalibur(player);
            }
        }
    }

    public static void reset() {
        cooldownTicks = 0;
        firstPersonAnimTicks = 0;
        SlapFx.reset();
        ExcaliburFx.reset();
        SlimeFx.reset();
    }

    private ClientState() {}
}
