package com.bociarka.bots;

import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.packet.*;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Obsługiwane wersje gry i sprawdzanie, której używa serwer. */
final class Versions {
    private static final BedrockCodec[] ALL = {
            org.cloudburstmc.protocol.bedrock.codec.v818.Bedrock_v818.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v819.Bedrock_v819.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v827.Bedrock_v827.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v844.Bedrock_v844.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v859.Bedrock_v859.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v860.Bedrock_v860.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v898.Bedrock_v898.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v924.Bedrock_v924.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v944.Bedrock_v944.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v975.Bedrock_v975.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v1001.Bedrock_v1001.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v2168.Bedrock_v2168.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v2169.Bedrock_v2169.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v2193.Bedrock_v2193.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v2225.Bedrock_v2225.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v2259.Bedrock_v2259.CODEC,
            org.cloudburstmc.protocol.bedrock.codec.v2272.Bedrock_v2272.CODEC,
    };

    static BedrockCodec forProtocol(int protocol) throws IOException {
        for (BedrockCodec c : ALL) if (c.getProtocolVersion() == protocol) return c;
        throw new IOException("nieobsługiwana wersja serwera (protokół " + protocol + ")");
    }

    /** Dekodujemy tylko pakiety, których bot używa. Reszta przechodzi jako UnknownPacket. */
    @SuppressWarnings("unchecked")
    static BedrockCodec minimal(BedrockCodec full) {
        return full.toBuilder().retainPackets(
                RequestNetworkSettingsPacket.class, NetworkSettingsPacket.class, LoginPacket.class,
                ServerToClientHandshakePacket.class, ClientToServerHandshakePacket.class, PlayStatusPacket.class,
                DisconnectPacket.class, ResourcePacksInfoPacket.class, ResourcePackStackPacket.class,
                ResourcePackClientResponsePacket.class, ClientCacheStatusPacket.class,
                RequestChunkRadiusPacket.class, SetLocalPlayerAsInitializedPacket.class,
                NetworkStackLatencyPacket.class,
                PlayerAuthInputPacket.class, CorrectPlayerMovePredictionPacket.class, MovePlayerPacket.class,
                RespawnPacket.class, TextPacket.class, CommandRequestPacket.class).build();
    }

    /** RakNet unconnected ping. Zwraca numer protokołu serwera. */
    static int ping(InetSocketAddress address) throws IOException {
        byte[] magic = {0, -1, -1, 0, -2, -2, -2, -2, -3, -3, -3, -3, 0x12, 0x34, 0x56, 0x78};
        byte[] request = ByteBuffer.allocate(33).put((byte) 1).putLong(System.currentTimeMillis()).put(magic).putLong(1234L).array();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(3000);
            byte[] buffer = new byte[2048];
            for (int attempt = 0; attempt < 3; attempt++) {
                socket.send(new DatagramPacket(request, request.length, address));
                DatagramPacket reply = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(reply);
                } catch (java.net.SocketTimeoutException e) {
                    continue;
                }
                if (reply.getLength() <= 35 || buffer[0] != 0x1c) continue;
                String[] info = new String(buffer, 35, reply.getLength() - 35, StandardCharsets.UTF_8).split(";");
                if (info.length > 2) return Integer.parseInt(info[2]);
            }
        }
        throw new IOException("serwer nie odpowiada na ping (zły adres albo tylko NetherNet)");
    }
}
