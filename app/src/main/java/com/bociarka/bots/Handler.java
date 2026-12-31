package com.bociarka.bots;

import net.raphimc.minecraftauth.bedrock.BedrockAuthManager;

import org.cloudburstmc.protocol.bedrock.BedrockClientSession;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.data.auth.AuthType;
import org.cloudburstmc.protocol.bedrock.data.auth.TokenPayload;
import org.cloudburstmc.protocol.bedrock.packet.*;
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.cloudburstmc.protocol.common.util.VarInts;
import org.jose4j.json.JsonUtil;
import org.jose4j.jws.JsonWebSignature;

import java.util.Base64;
import java.util.Map;

import io.netty.buffer.ByteBuf;

/** Minimum pakietów potrzebne, żeby wejść na serwer i zostać. */
final class Handler implements BedrockPacketHandler {
    private static final int START_GAME_ID = 11;

    private final Bot bot;
    private final BedrockClientSession session;
    private final BedrockCodec codec;
    private final BedrockAuthManager auth;
    private final String token, gamertag, serverAddress;
    private long runtimeId = -1;
    private boolean spawnSent;

    Handler(Bot bot, BedrockClientSession session, BedrockCodec codec, BedrockAuthManager auth,
            String token, String gamertag, String serverAddress) {
        this.bot = bot;
        this.session = session;
        this.codec = codec;
        this.auth = auth;
        this.token = token;
        this.gamertag = gamertag;
        this.serverAddress = serverAddress;
    }

    static void hello(BedrockClientSession session, BedrockCodec codec) {
        RequestNetworkSettingsPacket p = new RequestNetworkSettingsPacket();
        p.setProtocolVersion(codec.getProtocolVersion());
        session.sendPacketImmediately(p);
    }

    @Override
    public PacketSignal handlePacket(BedrockPacket packet) {
        try {
            receive(packet);
        } catch (Exception e) {
            bot.end("błąd protokołu: " + e.getMessage());
        }
        return PacketSignal.HANDLED;
    }

    private void receive(BedrockPacket packet) throws Exception {
        if (packet instanceof NetworkSettingsPacket) {
            session.setCompression(((NetworkSettingsPacket) packet).getCompressionAlgorithm());
            LoginPacket login = new LoginPacket();
            login.setProtocolVersion(codec.getProtocolVersion());
            login.setAuthPayload(new TokenPayload(token, AuthType.FULL));
            login.setClientJwt(Skin.clientData(auth, gamertag, serverAddress, codec.getMinecraftVersion()));
            session.sendPacketImmediately(login);
        } else if (packet instanceof ServerToClientHandshakePacket) {
            JsonWebSignature jws = new JsonWebSignature();
            jws.setCompactSerialization(((ServerToClientHandshakePacket) packet).getJwt());
            Map<String, Object> claims = JsonUtil.parseJson(jws.getUnverifiedPayload());
            byte[] salt = Base64.getDecoder().decode((String) claims.get("salt"));
            session.enableEncryption(EncryptionUtils.getSecretKey(auth.getSessionKeyPair().getPrivate(),
                    EncryptionUtils.parseKey(jws.getHeader("x5u")), salt));
            session.sendPacketImmediately(new ClientToServerHandshakePacket());
        } else if (packet instanceof PlayStatusPacket) {
            PlayStatusPacket.Status status = ((PlayStatusPacket) packet).getStatus();
            if (status == PlayStatusPacket.Status.LOGIN_SUCCESS) {
                ClientCacheStatusPacket cache = new ClientCacheStatusPacket();
                cache.setSupported(false);
                session.sendPacket(cache);
            } else if (status == PlayStatusPacket.Status.PLAYER_SPAWN) {
                spawn();
            } else {
                bot.end("serwer odrzucił: " + status);
            }
        } else if (packet instanceof ResourcePacksInfoPacket) {
            packs(ResourcePackClientResponsePacket.Status.HAVE_ALL_PACKS);
        } else if (packet instanceof ResourcePackStackPacket) {
            packs(ResourcePackClientResponsePacket.Status.COMPLETED);
        } else if (packet instanceof UnknownPacket && ((UnknownPacket) packet).getPacketId() == START_GAME_ID) {
            ByteBuf data = ((UnknownPacket) packet).getPayload().duplicate();
            VarInts.readLong(data); // unique entity id
            runtimeId = VarInts.readUnsignedLong(data);
            RequestChunkRadiusPacket radius = new RequestChunkRadiusPacket();
            radius.setRadius(4);
            radius.setMaxRadius(4);
            session.sendPacket(radius);
        } else if (packet instanceof NetworkStackLatencyPacket) {
            NetworkStackLatencyPacket ping = (NetworkStackLatencyPacket) packet;
            if (ping.isFromServer()) {
                NetworkStackLatencyPacket pong = new NetworkStackLatencyPacket();
                pong.setTimestamp(ping.getTimestamp());
                session.sendPacket(pong);
            }
        } else if (packet instanceof DisconnectPacket) {
            bot.end("wyrzucony: " + ((DisconnectPacket) packet).getKickMessage());
        }
    }

    private void packs(ResourcePackClientResponsePacket.Status status) {
        ResourcePackClientResponsePacket p = new ResourcePackClientResponsePacket();
        p.setStatus(status);
        session.sendPacket(p);
    }

    private void spawn() {
        if (spawnSent || runtimeId < 0) return;
        spawnSent = true;
        SetLocalPlayerAsInitializedPacket p = new SetLocalPlayerAsInitializedPacket();
        p.setRuntimeEntityId(runtimeId);
        session.sendPacket(p);
        bot.status = "na serwerze jako " + gamertag;
    }

    @Override
    public void onDisconnect(CharSequence reason) {
        bot.end("rozłączony: " + reason);
    }
}
