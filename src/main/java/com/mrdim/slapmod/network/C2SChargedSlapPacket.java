package com.mrdim.slapmod.network;

import com.mrdim.slapmod.server.SlapLogic;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client -> server: the slap key was held long enough.
 * {@code variantId} selects the cinematic; {@code targetEntityId} is the aimed entity (or -1) and
 * {@code (targetX, targetY, targetZ)} is the aimed impact location for the location-capable variant.
 */
public record C2SChargedSlapPacket(int variantId, int targetEntityId,
                                   double targetX, double targetY, double targetZ) {
    public static void encode(C2SChargedSlapPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.variantId);
        buf.writeVarInt(msg.targetEntityId);
        buf.writeDouble(msg.targetX);
        buf.writeDouble(msg.targetY);
        buf.writeDouble(msg.targetZ);
    }

    public static C2SChargedSlapPacket decode(FriendlyByteBuf buf) {
        return new C2SChargedSlapPacket(
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readDouble(), buf.readDouble(), buf.readDouble()
        );
    }

    public static void handle(C2SChargedSlapPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender != null) {
                SlapLogic.handleChargedSlap(sender, msg.variantId(), msg.targetEntityId(),
                        msg.targetX(), msg.targetY(), msg.targetZ());
            }
        });
        ctx.setPacketHandled(true);
    }
}
