package com.bociarka.bots;

import net.raphimc.minecraftauth.bedrock.BedrockAuthManager;

import org.jose4j.json.JsonUtil;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jws.JsonWebSignature;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Dane klienta wysyłane przy logowaniu, z prostym jednokolorowym skinem. */
final class Skin {
    private static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    static String clientData(BedrockAuthManager auth, String gamertag, String server, String version) throws Exception {
        byte[] pixels = new byte[64 * 64 * 4];
        for (int i = 0; i < pixels.length; i += 4) {
            pixels[i] = 0x1F;
            pixels[i + 1] = (byte) 0x9D;
            pixels[i + 2] = 0x55;
            pixels[i + 3] = (byte) 0xFF;
        }
        UUID id = UUID.nameUUIDFromBytes(gamertag.getBytes(StandardCharsets.UTF_8));
        Map<String, Object> c = new HashMap<>();
        c.put("SkinId", id.toString());
        c.put("SkinData", Base64.getEncoder().encodeToString(pixels));
        c.put("SkinImageWidth", 64);
        c.put("SkinImageHeight", 64);
        c.put("SkinGeometryData", b64("null"));
        c.put("SkinGeometryDataEngineVersion", b64("0.0.0"));
        c.put("SkinResourcePatch", b64("{\"geometry\":{\"default\":\"geometry.humanoid.custom\"}}"));
        c.put("SkinAnimationData", "");
        c.put("SkinColor", "#0");
        c.put("ArmSize", "wide");
        for (String k : new String[]{"PremiumSkin", "PersonaSkin", "TrustedSkin", "OverrideSkin", "CapeOnClassicSkin",
                "IsEditorMode", "FilterProfanity", "CompatibleWithClientSideChunkGen", "ClientIsEditorCapable"}) c.put(k, false);
        for (String k : new String[]{"AnimatedImageData", "PersonaPieces", "PieceTintColors"}) c.put(k, new ArrayList<>());
        for (String k : new String[]{"CapeId", "CapeData", "PlatformOfflineId", "PlatformOnlineId", "ProfileHash"}) c.put(k, "");
        for (String k : new String[]{"CapeImageWidth", "CapeImageHeight", "PlatformType", "ClientEditorConnectionIntent", "GraphicsMode"}) c.put(k, 0);
        c.put("ServerAddress", server);
        c.put("ThirdPartyName", gamertag);
        c.put("GameVersion", version);
        c.put("LanguageCode", "pl_PL");
        c.put("GuiScale", 0);
        c.put("UIProfile", 1);
        c.put("ClientRandomId", id.getMostSignificantBits());
        c.put("SelfSignedId", id.toString());
        c.put("DeviceId", auth.getDeviceId().toString().replace("-", ""));
        c.put("DeviceModel", android.os.Build.MODEL);
        c.put("DeviceOS", 1); // Android
        c.put("CurrentInputMode", 2); // dotyk
        c.put("DefaultInputMode", 2);
        c.put("MemoryTier", 2);
        c.put("MaxViewDistance", 8);

        JsonWebSignature jws = new JsonWebSignature();
        jws.setPayload(JsonUtil.toJson(c));
        jws.setKey(auth.getSessionKeyPair().getPrivate());
        jws.setAlgorithmHeaderValue(AlgorithmIdentifiers.ECDSA_USING_P384_CURVE_AND_SHA384);
        jws.setHeader("x5u", Base64.getEncoder().encodeToString(auth.getSessionKeyPair().getPublic().getEncoded()));
        return jws.getCompactSerialization();
    }
}
