package com.mrdim.slapmod.network;

import com.mrdim.slapmod.server.SlapLogic;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record C2SSlapPacket(int targetEntityId) {
    public static void encode(C2SSlapPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.targetEntityId);
    }

    public static C2SSlapPacket decode(FriendlyByteBuf buf) {
        return new C2SSlapPacket(buf.readVarInt());
    }

    public static void handle(C2SSlapPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender != null) {
                SlapLogic.handleSlap(sender, msg.targetEntityId);
            }
        });
        ctx.setPacketHandled(true);
    }
}
