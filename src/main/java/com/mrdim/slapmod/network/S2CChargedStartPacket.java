package com.mrdim.slapmod.network;

import com.mrdim.slapmod.client.ClientState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server -> client: a charged cinematic started. Everything else (hand poses, orb, lines, stars,
 * explosion, ash mountain, soundtrack) is derived from {@code startGameTime} using the shared
 * timeline so all viewers stay in sync.
 */
public record S2CChargedStartPacket(
        int variantId,
        int attackerEntityId,
        int targetEntityId,
        long startGameTime,
        double attackerX, double attackerY, double attackerZ,
        double targetX, double targetY, double targetZ,
        double landingX, double landingY, double landingZ,
        double impactX, double impactY, double impactZ,
        float dirX, float dirZ,
        float bbWidth, float bbHeight
) {
    public static void encode(S2CChargedStartPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.variantId);
        buf.writeVarInt(msg.attackerEntityId);
        buf.writeVarInt(msg.targetEntityId);
        buf.writeLong(msg.startGameTime);
        buf.writeDouble(msg.attackerX);
        buf.writeDouble(msg.attackerY);
        buf.writeDouble(msg.attackerZ);
        buf.writeDouble(msg.targetX);
        buf.writeDouble(msg.targetY);
        buf.writeDouble(msg.targetZ);
        buf.writeDouble(msg.landingX);
        buf.writeDouble(msg.landingY);
        buf.writeDouble(msg.landingZ);
        buf.writeDouble(msg.impactX);
        buf.writeDouble(msg.impactY);
        buf.writeDouble(msg.impactZ);
        buf.writeFloat(msg.dirX);
        buf.writeFloat(msg.dirZ);
        buf.writeFloat(msg.bbWidth);
        buf.writeFloat(msg.bbHeight);
    }

    public static S2CChargedStartPacket decode(FriendlyByteBuf buf) {
        return new S2CChargedStartPacket(
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readLong(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readFloat()
        );
    }

    public static void handle(S2CChargedStartPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT,
                () -> () -> ClientState.onChargedStart(msg)
        ));
        ctx.setPacketHandled(true);
    }
}
