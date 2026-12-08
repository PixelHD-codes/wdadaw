package com.example.pixbot;

import com.google.common.collect.ImmutableMultimap;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.fabricmc.loader.api.FabricLoader;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Verwaltet den Bot-Skin (standardmaessig der eingebettete Test-Subject-003 Skin aus assets/pixbot/textures/entity/bot_skin.png).
 * Laedt ueber MineSkin oder Mojang Sessionserver eine offiziell von Mojang signierte Skin-Property (value + signature),
 * damit ALLE Spieler auf dem Server (auch reine Vanilla-Clients!) den Skin in 3D sehen.
 */
public final class PixBotSkinManager {
    private static final String EMBEDDED_SKIN_PATH = "/assets/pixbot/textures/entity/bot_skin.png";
    private static final HttpClient HTTP = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    private static volatile String cachedValue = "";
    private static volatile String cachedSignature = "";
    private static volatile String cachedSource = "test-subject-003";
    private static volatile String mineskinApiKey = "";
    private static volatile boolean uploadAttempted = false;

    private PixBotSkinManager() {}

    public static Path getSkinCachePath() {
        return FabricLoader.getInstance().getConfigDir().resolve("pixbot_skin.json");
    }

    public static boolean hasSignedSkin() {
        return cachedValue != null && !cachedValue.isEmpty()
            && cachedSignature != null && !cachedSignature.isEmpty();
    }

    public static String getSkinSource() {
        return cachedSource;
    }

    public static void initAsync(Runnable onReady) {
        loadCacheFile();
        if (hasSignedSkin()) {
            if (onReady != null) onReady.run();
            return;
        }
        if (uploadAttempted) {
            return;
        }
        uploadAttempted = true;
        Thread t = new Thread(() -> {
            if (uploadEmbeddedSkinToMineSkin()) {
                saveCacheFile();
                if (onReady != null) onReady.run();
            }
        }, "PixBot-SkinLoader");
        t.setDaemon(true);
        t.start();
    }

    public static void loadCacheFile() {
        try {
            Path p = getSkinCachePath();
            if (!Files.exists(p)) {
                JsonObject init = new JsonObject();
                init.addProperty("value", "");
                init.addProperty("signature", "");
                init.addProperty("source", "test-subject-003");
                init.addProperty("mineskin_api_key", "");
                Files.createDirectories(p.getParent());
                Files.writeString(p, init.toString(), StandardCharsets.UTF_8);
                return;
            }
            JsonObject obj = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
            if (obj.has("value") && !obj.get("value").isJsonNull()) {
                cachedValue = obj.get("value").getAsString().trim();
            }
            if (obj.has("signature") && !obj.get("signature").isJsonNull()) {
                cachedSignature = obj.get("signature").getAsString().trim();
            }
            if (obj.has("source") && !obj.get("source").isJsonNull()) {
                cachedSource = obj.get("source").getAsString().trim();
            }
            if (obj.has("mineskin_api_key") && !obj.get("mineskin_api_key").isJsonNull()) {
                mineskinApiKey = obj.get("mineskin_api_key").getAsString().trim();
            }
        } catch (Exception ignored) {
        }
    }

    public static void saveCacheFile() {
        try {
            Path p = getSkinCachePath();
            Files.createDirectories(p.getParent());
            JsonObject obj = new JsonObject();
            obj.addProperty("value", cachedValue == null ? "" : cachedValue);
            obj.addProperty("signature", cachedSignature == null ? "" : cachedSignature);
            obj.addProperty("source", cachedSource == null ? "test-subject-003" : cachedSource);
            obj.addProperty("mineskin_api_key", mineskinApiKey == null ? "" : mineskinApiKey);
            Files.writeString(p, obj.toString(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    public static void setRawSkin(String value, String signature, String sourceName) {
        cachedValue = value == null ? "" : value.trim();
        cachedSignature = signature == null ? "" : signature.trim();
        cachedSource = sourceName == null ? "custom" : sourceName;
        saveCacheFile();
    }

    public static void resetToEmbeddedSkinAsync(Consumer<Boolean> callback) {
        cachedValue = "";
        cachedSignature = "";
        cachedSource = "test-subject-003";
        uploadAttempted = false;
        saveCacheFile();

        Thread t = new Thread(() -> {
            boolean ok = uploadEmbeddedSkinToMineSkin();
            if (ok) {
                saveCacheFile();
            }
            if (callback != null) callback.accept(ok);
        }, "PixBot-SkinReset");
        t.setDaemon(true);
        t.start();
    }

    public static void fetchPlayerSkinAsync(String minecraftName, Consumer<Boolean> callback) {
        Thread t = new Thread(() -> {
            boolean ok = fetchMojangPlayerSkin(minecraftName);
            if (ok) {
                saveCacheFile();
            }
            if (callback != null) callback.accept(ok);
        }, "PixBot-MojangSkin");
        t.setDaemon(true);
        t.start();
    }

    private static boolean fetchMojangPlayerSkin(String playerName) {
        try {
            String enc = URLEncoder.encode(playerName.trim(), StandardCharsets.UTF_8);
            HttpRequest req1 = HttpRequest.newBuilder()
                .uri(URI.create("https://api.mojang.com/users/profiles/minecraft/" + enc))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "PixBotMod/1.0")
                .GET()
                .build();
            HttpResponse<String> resp1 = HTTP.send(req1, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp1.statusCode() != 200) return false;
            JsonObject prof = JsonParser.parseString(resp1.body()).getAsJsonObject();
            if (!prof.has("id")) return false;
            String uuid = prof.get("id").getAsString();

            HttpRequest req2 = HttpRequest.newBuilder()
                .uri(URI.create("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid + "?unsigned=false"))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "PixBotMod/1.0")
                .GET()
                .build();
            HttpResponse<String> resp2 = HTTP.send(req2, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp2.statusCode() != 200) return false;
            JsonObject sess = JsonParser.parseString(resp2.body()).getAsJsonObject();
            JsonArray props = sess.getAsJsonArray("properties");
            if (props == null) return false;
            for (JsonElement el : props) {
                JsonObject prop = el.getAsJsonObject();
                if ("textures".equals(prop.get("name").getAsString())
                    && prop.has("value") && prop.has("signature")) {
                    cachedValue = prop.get("value").getAsString();
                    cachedSignature = prop.get("signature").getAsString();
                    cachedSource = "player:" + playerName;
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static boolean uploadEmbeddedSkinToMineSkin() {
        try (InputStream in = PixBotSkinManager.class.getResourceAsStream(EMBEDDED_SKIN_PATH)) {
            if (in == null) return false;
            byte[] pngBytes = in.readAllBytes();
            if (pngBytes.length < 100) return false;

            String boundary = "----PixBotBoundary" + System.currentTimeMillis();
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            body.write("Content-Disposition: form-data; name=\"variant\"\r\n\r\nclassic\r\n".getBytes(StandardCharsets.UTF_8));
            body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            body.write("Content-Disposition: form-data; name=\"visibility\"\r\n\r\n1\r\n".getBytes(StandardCharsets.UTF_8));
            body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            body.write("Content-Disposition: form-data; name=\"file\"; filename=\"bot_skin.png\"\r\n".getBytes(StandardCharsets.UTF_8));
            body.write("Content-Type: image/png\r\n\r\n".getBytes(StandardCharsets.UTF_8));
            body.write(pngBytes);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            HttpRequest.Builder rb = HttpRequest.newBuilder()
                .uri(URI.create("https://api.mineskin.org/generate/upload"))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "PixBotServerMod/1.0")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));

            if (mineskinApiKey != null && !mineskinApiKey.isEmpty()) {
                rb.header("Authorization", "Bearer " + mineskinApiKey);
            }

            HttpResponse<String> resp = HTTP.send(rb.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                return false;
            }
            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            JsonObject data = root.has("data") ? root.getAsJsonObject("data") : null;
            JsonObject texture = (data != null && data.has("texture")) ? data.getAsJsonObject("texture") : null;
            if (texture != null && texture.has("value") && texture.has("signature")) {
                cachedValue = texture.get("value").getAsString();
                cachedSignature = texture.get("signature").getAsString();
                cachedSource = "test-subject-003";
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Erstellt ein GameProfile mit signierter Skin-Property — 100% kompatibel mit
     * Authlib 6 (mutable PropertyMap) UND Authlib 7 / MC 26.2 & 26.3 (immutable record GameProfile).
     */
    public static GameProfile createBotProfile(UUID uuid, String botName) {
        if (!hasSignedSkin()) {
            return new GameProfile(uuid, botName);
        }
        Property prop = new Property("textures", cachedValue, cachedSignature);

        // 1. Authlib 7 (MC 26.2 / 26.3): GameProfile(UUID, String, PropertyMap) mit ImmutableMultimap
        try {
            ImmutableMultimap<String, Property> mm = ImmutableMultimap.<String, Property>builder()
                .put("textures", prop)
                .build();
            PropertyMap map = null;
            for (Constructor<?> ctor : PropertyMap.class.getConstructors()) {
                Class<?>[] pts = ctor.getParameterTypes();
                if (pts.length == 1 && pts[0].isAssignableFrom(mm.getClass())) {
                    map = (PropertyMap) ctor.newInstance(mm);
                    break;
                }
            }
            if (map != null) {
                for (Constructor<?> ctor : GameProfile.class.getConstructors()) {
                    Class<?>[] pts = ctor.getParameterTypes();
                    if (pts.length == 3 && pts[0] == UUID.class && pts[1] == String.class && pts[2] == PropertyMap.class) {
                        return (GameProfile) ctor.newInstance(uuid, botName, map);
                    }
                }
            }
        } catch (Exception ignored) {
        }

        // 2. Fallback fuer Authlib 6: 2-Arg Konstruktor + getProperties().put(...)
        GameProfile profile = new GameProfile(uuid, botName);
        try {
            Method getProps = GameProfile.class.getMethod("getProperties");
            Object propMap = getProps.invoke(profile);
            Method put = propMap.getClass().getMethod("put", Object.class, Object.class);
            put.invoke(propMap, "textures", prop);
        } catch (Exception ignored) {
        }
        return profile;
    }
}
