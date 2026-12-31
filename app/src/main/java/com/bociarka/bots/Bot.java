package com.bociarka.bots;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.raphimc.minecraftauth.MinecraftAuth;
import net.raphimc.minecraftauth.bedrock.BedrockAuthManager;
import net.raphimc.minecraftauth.msa.model.MsaDeviceCode;
import net.raphimc.minecraftauth.msa.service.impl.DeviceCodeMsaAuthService;

import org.cloudburstmc.netty.channel.raknet.RakChannelFactory;
import org.cloudburstmc.netty.channel.raknet.config.RakChannelOption;
import org.cloudburstmc.protocol.bedrock.BedrockClientSession;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockClientInitializer;

import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.function.Consumer;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.socket.nio.NioDatagramChannel;

/** Jeden bot AFK na jednym koncie Microsoft. Wchodzi na serwer i stoi. */
final class Bot {
    final String name;
    volatile String status = "start";
    volatile String loginUrl;
    volatile boolean finished;
    volatile Motion.Mode mode = Motion.Mode.STAND;
    volatile String followName = "";
    volatile Handler handler;
    private final StringBuilder chatLog = new StringBuilder();
    private volatile boolean stopped;
    private volatile Channel channel;
    private volatile BedrockClientSession session;
    private Thread thread;

    Bot(String name) { this.name = name; }

    void start(File accounts, String host, int port, EventLoopGroup group) {
        thread = new Thread(() -> {
            try {
                connect(accounts, host, port, group);
            } catch (Throwable t) {
                if (!stopped) end("błąd: " + t.getClass().getSimpleName() + " " + t.getMessage());
            }
        }, "bot-" + name);
        thread.start();
    }

    private void connect(File accounts, String host, int port, EventLoopGroup group) throws Exception {
        status = "sprawdzam serwer";
        InetSocketAddress address = new InetSocketAddress(host, port);
        BedrockCodec codec = Versions.forProtocol(Versions.ping(address));
        if (stopped) return;

        status = "logowanie";
        BedrockAuthManager auth = login(new File(accounts, name + ".json"), codec.getMinecraftVersion());
        String token = auth.getMinecraftMultiplayerToken().getUpToDate().getToken();
        if (stopped) return;

        // nick i XUID są zapisane w tokenie
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        JsonObject claims = JsonParser.parseString(payload).getAsJsonObject();
        String gamertag = claims.has("xname") ? claims.get("xname").getAsString() : name;

        status = "łączenie jako " + gamertag;
        Bootstrap bootstrap = new Bootstrap()
                .channelFactory(RakChannelFactory.client(NioDatagramChannel.class))
                .group(group)
                .option(RakChannelOption.RAK_PROTOCOL_VERSION, codec.getRaknetProtocolVersion())
                .handler(new BedrockClientInitializer() {
                    @Override
                    protected void initSession(BedrockClientSession s) {
                        session = s;
                        s.setCodec(Versions.minimal(codec));
                        s.setPacketHandler(new Handler(Bot.this, s, codec, auth, token, gamertag, host + ":" + port));
                    }
                });
        channel = bootstrap.connect(address).sync().channel();
        if (stopped) { channel.close(); return; }

        // handler wysyła pierwszy pakiet dopiero, gdy sesja istnieje
        for (int i = 0; i < 100 && session == null && !stopped; i++) Thread.sleep(100);
        if (session == null) { if (!stopped) end("serwer nie odpowiada"); channel.close(); return; }
        Handler.hello(session, codec);
    }

    private BedrockAuthManager login(File file, String gameVersion) throws Exception {
        BedrockAuthManager auth = null;
        if (file.exists()) {
            JsonObject json = JsonParser.parseString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)).getAsJsonObject();
            auth = BedrockAuthManager.fromJson(MinecraftAuth.createHttpClient("BociarkaBots/1.0"), gameVersion, json);
            try {
                auth.getMinecraftMultiplayerToken().getUpToDate();
            } catch (Exception e) {
                auth = null; // sesja wygasła, logujemy od nowa
            }
        }
        if (auth == null) {
            Consumer<MsaDeviceCode> onCode = code -> {
                status = "zaloguj konto, kod: " + code.getUserCode();
                loginUrl = code.getDirectVerificationUri();
            };
            auth = BedrockAuthManager.create(MinecraftAuth.createHttpClient("BociarkaBots/1.0"), gameVersion)
                    .login(DeviceCodeMsaAuthService::new, onCode);
            loginUrl = null;
        }
        auth.getMinecraftMultiplayerToken().getUpToDate();
        Files.write(file.toPath(), BedrockAuthManager.toJson(auth).toString().getBytes(StandardCharsets.UTF_8));
        return auth;
    }

    synchronized void log(String line) {
        chatLog.append(line).append('\n');
        if (chatLog.length() > 4000) chatLog.delete(0, chatLog.length() - 3000);
    }

    synchronized String logText() { return chatLog.toString(); }

    boolean say(String message) {
        Handler h = handler;
        if (h == null || finished) return false;
        h.say(message);
        return true;
    }

    void end(String why) {
        if (finished) return;
        log(why);
        finished = true;
        loginUrl = null;
        status = why;
        Channel c = channel;
        if (c != null) c.close();
    }

    void stop() {
        stopped = true;
        finished = true;
        if (thread != null) thread.interrupt();
        BedrockClientSession s = session;
        Channel c = channel;
        if (s != null && s.isConnected()) s.disconnect();
        else if (c != null) c.close();
    }
}
