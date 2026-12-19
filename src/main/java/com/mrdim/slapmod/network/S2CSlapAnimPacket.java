package com.mrdim.slapmod.network;

import com.mrdim.slapmod.client.ClientState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server -> client slap event.
 *
 * @param attackerEntityId entity that performed the slap
 * @param hitEntity        true if a living target was hit, false for a whiff
 * @param rearHit          true if the strike landed on the target's butt / rear
 * @param styleId          {@code SlapStyle} id
 * @param targetEntityId   id of the hit entity/part (-1 on whiff)
 * @param impactX          server-computed butt/impact point (fallback / static aim point)
 * @param impactY          server-computed butt/impact point
 * @param impactZ          server-computed butt/impact point
 */
public record S2CSlapAnimPacket(int attackerEntityId, boolean hitEntity, boolean rearHit, int styleId,
                                int targetEntityId, double impactX, double impactY, double impactZ) {
    public static void encode(S2CSlapAnimPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.attackerEntityId);
        buf.writeBoolean(msg.hitEntity);
        buf.writeBoolean(msg.rearHit);
        buf.writeVarInt(msg.styleId);
        buf.writeVarInt(msg.targetEntityId);
        buf.writeDouble(msg.impactX);
        buf.writeDouble(msg.impactY);
        buf.writeDouble(msg.impactZ);
    }

    public static S2CSlapAnimPacket decode(FriendlyByteBuf buf) {
        return new S2CSlapAnimPacket(
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readBoolean(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble()
        );
    }

    public static void handle(S2CSlapAnimPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT,
                () -> () -> ClientState.onSlapAnimPacket(
                        msg.attackerEntityId, msg.hitEntity, msg.rearHit, msg.styleId,
                        msg.targetEntityId, msg.impactX, msg.impactY, msg.impactZ
                )
        ));
        ctx.setPacketHandled(true);
    }
}
