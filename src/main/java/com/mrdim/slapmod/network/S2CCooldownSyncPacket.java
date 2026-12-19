package com.mrdim.slapmod.network;

import com.mrdim.slapmod.client.ClientState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record S2CCooldownSyncPacket(int cooldownTicks) {
    public static void encode(S2CCooldownSyncPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.cooldownTicks);
    }

    public static S2CCooldownSyncPacket decode(FriendlyByteBuf buf) {
        return new S2CCooldownSyncPacket(buf.readVarInt());
    }

    public static void handle(S2CCooldownSyncPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT,
                () -> () -> ClientState.setCooldownTicks(msg.cooldownTicks)
        ));
        ctx.setPacketHandled(true);
    }
}
