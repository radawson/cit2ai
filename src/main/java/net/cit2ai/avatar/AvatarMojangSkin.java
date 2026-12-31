package net.cit2ai.avatar;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Resolves a player-name avatar skin from Mojang profile APIs.
 * Live Bukkit player skins are never copied, so plugin-applied disguises stay off the avatar.
 */
public final class AvatarMojangSkin {
    public record Profile(String name, String uuid, String texture, String signature) {
        public boolean complete() {
            return texture != null && !texture.isBlank() && signature != null && !signature.isBlank();
        }
    }

    private final HttpClient httpClient;

    public AvatarMojangSkin() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    public AvatarMojangSkin(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    public CompletableFuture<Optional<Profile>> fetch(String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        String encoded = URLEncoder.encode(playerName.trim(), StandardCharsets.UTF_8);
        HttpRequest lookup = HttpRequest.newBuilder()
                .uri(URI.create("https://api.mojang.com/users/profiles/minecraft/" + encoded))
                .timeout(Duration.ofSeconds(8))
                .GET()
                .build();
        return httpClient.sendAsync(lookup, HttpResponse.BodyHandlers.ofString())
                .thenCompose(response -> lookupThenProfile(response.statusCode(), response.body()))
                .exceptionally(error -> Optional.<Profile>empty());
    }

    private CompletableFuture<Optional<Profile>> lookupThenProfile(int status, String body) {
        if (status != 200) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        Optional<Profile> identity = parseLookup(body);
        if (identity.isEmpty()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        Profile found = identity.get();
        return fetchProfile(found.uuid()).thenApply(profile -> {
            if (profile.isEmpty()) {
                return Optional.of(found);
            }
            Profile fetched = profile.get();
            String name = fetched.name() == null || fetched.name().isBlank() ? found.name() : fetched.name();
            return Optional.of(new Profile(name, found.uuid(), fetched.texture(), fetched.signature()));
        });
    }

    public CompletableFuture<Optional<Profile>> fetchProfile(String uuid) {
        if (uuid == null || uuid.isBlank()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        String compact = uuid.replace("-", "");
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://sessionserver.mojang.com/session/minecraft/profile/" + compact + "?unsigned=false"))
                .timeout(Duration.ofSeconds(8))
                .GET()
                .build();
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> response.statusCode() == 200 ? parseSession(response.body()) : Optional.<Profile>empty())
                .exceptionally(error -> Optional.<Profile>empty());
    }

    public static Optional<Profile> parseLookup(String json) {
        JsonObject object = parseObject(json);
        if (object == null || !object.has("id")) {
            return Optional.empty();
        }
        String id = object.get("id").getAsString();
        String name = object.has("name") ? object.get("name").getAsString() : "";
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new Profile(name, id, "", ""));
    }

    public static Optional<Profile> parseSession(String json) {
        JsonObject object = parseObject(json);
        if (object == null || !object.has("properties") || !object.get("properties").isJsonArray()) {
            return Optional.empty();
        }
        String id = object.has("id") ? object.get("id").getAsString() : "";
        String name = object.has("name") ? object.get("name").getAsString() : "";
        JsonArray properties = object.getAsJsonArray("properties");
        for (JsonElement element : properties) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject property = element.getAsJsonObject();
            String propertyName = property.has("name") ? property.get("name").getAsString() : "";
            if (!"textures".equalsIgnoreCase(propertyName)) {
                continue;
            }
            String value = property.has("value") ? property.get("value").getAsString() : "";
            String signature = property.has("signature") ? property.get("signature").getAsString() : "";
            if (value.isBlank() || signature.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new Profile(name, id, value, signature));
        }
        return Optional.empty();
    }

    public static AvatarSkin resolve(AvatarSkin requested, AvatarSkin cached, Profile fetched) {
        AvatarSkin want = requested == null ? AvatarSkin.defaults() : requested;
        if (want.kind() != AvatarSkin.Kind.PLAYER) {
            return want;
        }
        if (fetched != null && fetched.complete()
                && (fetched.name() == null || fetched.name().isBlank()
                || fetched.name().equalsIgnoreCase(want.playerName()))) {
            return want.withCache(fetched.texture(), fetched.signature());
        }
        if (cached != null && cached.samePlayer(want.playerName()) && cached.hasCachedTexture()) {
            return cached.withCache(cached.texture(), cached.signature());
        }
        if (want.hasCachedTexture()) {
            return want;
        }
        return want.withoutCache();
    }

    public static boolean usesLivePlayerSkin() {
        return false;
    }

    private static JsonObject parseObject(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonElement element = JsonParser.parseString(json);
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    static String normalizeName(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }
}
