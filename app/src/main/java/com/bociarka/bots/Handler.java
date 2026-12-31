package com.bociarka.bots;

import net.raphimc.minecraftauth.bedrock.BedrockAuthManager;

import org.cloudburstmc.protocol.bedrock.BedrockClientSession;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.math.vector.Vector2f;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.protocol.bedrock.data.ClientPlayMode;
import org.cloudburstmc.protocol.bedrock.data.InputInteractionModel;
import org.cloudburstmc.protocol.bedrock.data.InputMode;
import org.cloudburstmc.protocol.bedrock.data.PlayerAuthInputData;
import org.cloudburstmc.protocol.bedrock.data.auth.AuthType;
import org.cloudburstmc.protocol.bedrock.data.command.CommandOriginData;
import org.cloudburstmc.protocol.bedrock.data.command.CommandOriginType;
import org.cloudburstmc.protocol.bedrock.data.auth.TokenPayload;
import org.cloudburstmc.protocol.bedrock.packet.*;
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.cloudburstmc.protocol.common.util.VarInts;
import org.jose4j.json.JsonUtil;
import org.jose4j.jws.JsonWebSignature;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import io.netty.buffer.ByteBuf;
import io.netty.util.concurrent.ScheduledFuture;

/** Minimum pakietów potrzebne, żeby wejść na serwer i zostać. */
final class Handler implements BedrockPacketHandler {
    private static final int START_GAME_ID = 11;
    private static final int ADD_PLAYER_ID = 12;

    private final Motion motion = new Motion();
    private final Map<Long, String> players = new HashMap<>();
    private final Map<Long, Vector3f> positions = new HashMap<>();
    private ScheduledFuture<?> ticker;
    private long tick;
    private boolean teleported, warned;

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
            VarInts.readInt(data); // tryb gry
            motion.reset(data.readFloatLE(), data.readFloatLE(), data.readFloatLE());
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
        } else if (packet instanceof UnknownPacket && ((UnknownPacket) packet).getPacketId() == ADD_PLAYER_ID) {
            addPlayer(((UnknownPacket) packet).getPayload().duplicate());
        } else if (packet instanceof CorrectPlayerMovePredictionPacket) {
            CorrectPlayerMovePredictionPacket c = (CorrectPlayerMovePredictionPacket) packet;
            Vector3f p = c.getPosition();
            motion.correct(p.getX(), p.getY(), p.getZ(), c.getDelta().getY(), c.isOnGround());
        } else if (packet instanceof MovePlayerPacket) {
            MovePlayerPacket move = (MovePlayerPacket) packet;
            Vector3f p = move.getPosition();
            if (move.getRuntimeEntityId() == runtimeId) {
                motion.reset(p.getX(), p.getY(), p.getZ());
                teleported = true;
            } else {
                positions.put(move.getRuntimeEntityId(), p);
            }
        } else if (packet instanceof RespawnPacket) {
            RespawnPacket respawn = (RespawnPacket) packet;
            if (respawn.getState() == RespawnPacket.State.SERVER_READY) {
                Vector3f p = respawn.getPosition();
                motion.reset(p.getX(), p.getY(), p.getZ());
                RespawnPacket ready = new RespawnPacket();
                ready.setPosition(p);
                ready.setState(RespawnPacket.State.CLIENT_READY);
                ready.setRuntimeEntityId(runtimeId);
                session.sendPacket(ready);
            }
        } else if (packet instanceof TextPacket) {
            TextPacket text = (TextPacket) packet;
            String source = text.getSourceName() == null || text.getSourceName().isEmpty() ? "" : "<" + text.getSourceName() + "> ";
            bot.log(source + text.getMessage());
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
        bot.log(bot.status);
        bot.handler = this;
        ticker = session.getPeer().getChannel().eventLoop().scheduleAtFixedRate(this::tickSafe, 50, 50, TimeUnit.MILLISECONDS);
    }

    private void addPlayer(ByteBuf data) {
        data.skipBytes(16); // uuid
        byte[] name = new byte[VarInts.readUnsignedInt(data)];
        data.readBytes(name);
        long id = VarInts.readUnsignedLong(data);
        data.skipBytes(VarInts.readUnsignedInt(data)); // platform chat id
        players.put(id, new String(name, StandardCharsets.UTF_8));
        positions.put(id, Vector3f.from(data.readFloatLE(), data.readFloatLE(), data.readFloatLE()));
    }

    private void tickSafe() {
        try {
            if (session.isConnected() && !bot.finished) tick();
        } catch (Exception e) {
            bot.end("błąd ruchu: " + e.getMessage());
        }
    }

    private void tick() {
        motion.mode = bot.mode;
        motion.hasTarget = false;
        String follow = bot.followName.toLowerCase();
        if (motion.mode == Motion.Mode.FOLLOW && !follow.isEmpty()) {
            for (Map.Entry<Long, String> player : players.entrySet()) {
                Vector3f p = positions.get(player.getKey());
                if (p != null && player.getValue().toLowerCase().contains(follow)) {
                    motion.targetX = p.getX();
                    motion.targetZ = p.getZ();
                    motion.hasTarget = true;
                }
            }
        }
        motion.tick();
        if (motion.noCorrections && !warned) {
            warned = true;
            bot.log("serwer nie poprawia pozycji, grawitacja wstrzymana");
        }

        PlayerAuthInputPacket p = new PlayerAuthInputPacket();
        Vector2f stick = motion.walking ? Vector2f.from(0, 1) : Vector2f.ZERO;
        p.setRotation(Vector3f.from(0, motion.yaw, motion.yaw));
        p.setPosition(Vector3f.from(motion.x, motion.y, motion.z));
        p.setDelta(Vector3f.from(motion.vx, motion.vy, motion.vz));
        p.setMotion(stick);
        p.setAnalogMoveVector(stick);
        p.setRawMoveVector(stick);
        p.setInteractRotation(Vector2f.ZERO);
        p.setCameraOrientation(Vector3f.ZERO);
        p.setVrGazeDirection(Vector3f.ZERO);
        p.setInputMode(InputMode.TOUCH);
        p.setPlayMode(ClientPlayMode.NORMAL);
        p.setInputInteractionModel(InputInteractionModel.TOUCH);
        p.setTick(tick++);
        if (motion.walking) p.getInputData().add(PlayerAuthInputData.UP);
        if (motion.jumped) {
            p.getInputData().add(PlayerAuthInputData.JUMPING);
            p.getInputData().add(PlayerAuthInputData.START_JUMPING);
        }
        if (teleported) {
            p.getInputData().add(PlayerAuthInputData.HANDLE_TELEPORT);
            teleported = false;
        }
        session.sendPacket(p);
    }

    /** Czat albo komenda od tego jednego bota. */
    void say(String message) {
        session.getPeer().getChannel().eventLoop().execute(() -> {
            if (!session.isConnected()) return;
            if (message.startsWith("/")) {
                CommandRequestPacket command = new CommandRequestPacket();
                command.setCommand(message);
                command.setCommandOriginData(new CommandOriginData(CommandOriginType.PLAYER, UUID.randomUUID(), "", 0));
                session.sendPacket(command);
            } else {
                TextPacket text = new TextPacket();
                text.setType(TextPacket.Type.CHAT);
                text.setSourceName(gamertag);
                text.setMessage(message);
                text.setXuid("");
                text.setPlatformChatId("");
                session.sendPacket(text);
            }
        });
    }

    @Override
    public void onDisconnect(CharSequence reason) {
        if (ticker != null) ticker.cancel(false);
        bot.end("rozłączony: " + reason);
    }
}
