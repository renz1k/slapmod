package com.mrdim.slapmod.network;

import com.mrdim.slapmod.SlapMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

public final class NetworkHandler {
    private static final String PROTOCOL_VERSION = "5";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(SlapMod.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    public static void register() {
        int id = 0;
        CHANNEL.registerMessage(
                id++,
                C2SSlapPacket.class,
                C2SSlapPacket::encode,
                C2SSlapPacket::decode,
                C2SSlapPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
        CHANNEL.registerMessage(
                id++,
                S2CSlapAnimPacket.class,
                S2CSlapAnimPacket::encode,
                S2CSlapAnimPacket::decode,
                S2CSlapAnimPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                S2CCooldownSyncPacket.class,
                S2CCooldownSyncPacket::encode,
                S2CCooldownSyncPacket::decode,
                S2CCooldownSyncPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                C2SChargedSlapPacket.class,
                C2SChargedSlapPacket::encode,
                C2SChargedSlapPacket::decode,
                C2SChargedSlapPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
        CHANNEL.registerMessage(
                id++,
                S2CChargedStartPacket.class,
                S2CChargedStartPacket::encode,
                S2CChargedStartPacket::decode,
                S2CChargedStartPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
    }

    private NetworkHandler() {}
}
