package net.cit2ai.ollama;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.cit2ai.action.ActionParser;
import net.cit2ai.config.PluginSettings;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public final class OllamaClient {
    public record ChatMessage(String role, String content) {
    }

    private final HttpClient httpClient;
    private final PluginSettings settings;

    public OllamaClient(PluginSettings settings) {
        this(settings, HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(settings.connectTimeoutMs()))
                .build());
    }

    public OllamaClient(PluginSettings settings, HttpClient httpClient) {
        this.settings = settings;
        this.httpClient = httpClient;
    }

    public CompletableFuture<String> chat(List<ChatMessage> messages) {
        JsonObject body = new JsonObject();
        body.addProperty("model", settings.chatModel());
        body.addProperty("stream", false);
        body.addProperty("think", settings.think());
        body.addProperty("keep_alive", settings.keepAlive());
        body.add("format", JsonParser.parseString(ActionParser.schemaJson()));
        JsonArray messageArray = new JsonArray();
        for (ChatMessage message : messages) {
            JsonObject item = new JsonObject();
            item.addProperty("role", message.role());
            item.addProperty("content", message.content());
            messageArray.add(item);
        }
        body.add("messages", messageArray);
        JsonObject options = new JsonObject();
        options.addProperty("temperature", settings.temperature());
        options.addProperty("num_predict", settings.maxOutputTokens());
        options.addProperty("num_ctx", settings.maxContextTokens());
        body.add("options", options);
        return post("/api/chat", body.toString()).thenApply(this::readChatContent);
    }

    public CompletableFuture<String> chatPlain(List<ChatMessage> messages) {
        JsonObject body = new JsonObject();
        body.addProperty("model", settings.chatModel());
        body.addProperty("stream", false);
        body.addProperty("think", settings.think());
        body.addProperty("keep_alive", settings.keepAlive());
        JsonArray messageArray = new JsonArray();
        for (ChatMessage message : messages) {
            JsonObject item = new JsonObject();
            item.addProperty("role", message.role());
            item.addProperty("content", message.content());
            messageArray.add(item);
        }
        body.add("messages", messageArray);
        JsonObject options = new JsonObject();
        options.addProperty("temperature", 0.2);
        options.addProperty("num_predict", settings.maxOutputTokens());
        options.addProperty("num_ctx", settings.maxContextTokens());
        body.add("options", options);
        return post("/api/chat", body.toString()).thenApply(this::readChatContent);
    }

    public CompletableFuture<String> chatJson(List<ChatMessage> messages) {
        JsonObject body = new JsonObject();
        body.addProperty("model", settings.chatModel());
        body.addProperty("stream", false);
        body.addProperty("think", settings.think());
        body.addProperty("keep_alive", settings.keepAlive());
        body.addProperty("format", "json");
        JsonArray messageArray = new JsonArray();
        for (ChatMessage message : messages) {
            JsonObject item = new JsonObject();
            item.addProperty("role", message.role());
            item.addProperty("content", message.content());
            messageArray.add(item);
        }
        body.add("messages", messageArray);
        JsonObject options = new JsonObject();
        options.addProperty("temperature", 0.1);
        options.addProperty("num_predict", Math.max(settings.maxOutputTokens(), 512));
        options.addProperty("num_ctx", settings.maxContextTokens());
        body.add("options", options);
        return post("/api/chat", body.toString()).thenApply(this::readChatContent);
    }

    public CompletableFuture<float[]> embed(String text) {
        JsonObject body = new JsonObject();
        body.addProperty("model", settings.embeddingModel());
        body.addProperty("prompt", text == null ? "" : text);
        return post("/api/embeddings", body.toString()).thenApply(this::readEmbedding);
    }

    public CompletableFuture<float[]> embedModern(String text) {
        JsonObject body = new JsonObject();
        body.addProperty("model", settings.embeddingModel());
        body.addProperty("input", text == null ? "" : text);
        return post("/api/embed", body.toString()).thenApply(this::readModernEmbedding)
                .exceptionallyCompose(ignored -> embed(text));
    }

    public CompletableFuture<Boolean> ping() {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(settings.ollamaBaseUrl() + "/api/tags"))
                .timeout(Duration.ofMillis(settings.connectTimeoutMs()))
                .GET()
                .build();
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> response.statusCode() >= 200 && response.statusCode() < 300)
                .exceptionally(ex -> false);
    }

    public CompletableFuture<Boolean> chatModelLoaded() {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(settings.ollamaBaseUrl() + "/api/ps"))
                .timeout(Duration.ofMillis(settings.connectTimeoutMs()))
                .GET()
                .build();
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new CompletionException(new IOException(
                                "Ollama /api/ps returned HTTP " + response.statusCode()
                        ));
                    }
                    return readChatModelLoaded(response.body(), settings.chatModel());
                });
    }

    public CompletableFuture<Void> warmupChatModel() {
        JsonObject body = new JsonObject();
        body.addProperty("model", settings.chatModel());
        body.addProperty("prompt", "");
        body.addProperty("stream", false);
        body.addProperty("keep_alive", settings.keepAlive());
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(settings.ollamaBaseUrl() + "/api/generate"))
                .timeout(Duration.ofMillis(settings.warmupTimeoutMs()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new CompletionException(new IOException(
                                "Ollama /api/generate warmup returned HTTP " + response.statusCode() + ": " + response.body()
                        ));
                    }
                    return null;
                });
    }

    private CompletableFuture<String> post(String path, String json) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(settings.ollamaBaseUrl() + path))
                .timeout(Duration.ofMillis(settings.requestTimeoutMs()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new CompletionException(new IOException(
                                "Ollama " + path + " returned HTTP " + response.statusCode() + ": " + response.body()
                        ));
                    }
                    return response.body();
                });
    }

    static boolean readChatModelLoaded(String body, String chatModel) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray models = root.getAsJsonArray("models");
        if (models == null || chatModel == null || chatModel.isBlank()) {
            return false;
        }
        for (JsonElement element : models) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject model = element.getAsJsonObject();
            if (modelNameMatches(text(model, "name"), chatModel) || modelNameMatches(text(model, "model"), chatModel)) {
                return true;
            }
        }
        return false;
    }

    static boolean modelNameMatches(String loaded, String requested) {
        if (loaded == null || requested == null || loaded.isBlank() || requested.isBlank()) {
            return false;
        }
        if (loaded.equalsIgnoreCase(requested)) {
            return true;
        }
        String loadedBase = stripLatest(loaded);
        String requestedBase = stripLatest(requested);
        return loadedBase.equalsIgnoreCase(requestedBase);
    }

    private static String stripLatest(String name) {
        String trimmed = name.trim();
        if (trimmed.toLowerCase().endsWith(":latest")) {
            return trimmed.substring(0, trimmed.length() - 7);
        }
        return trimmed;
    }

    private static String text(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
    }

    String readChatContent(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonObject message = root.getAsJsonObject("message");
        if (message == null || !message.has("content")) {
            throw new CompletionException(new IOException("Ollama chat response missing message.content"));
        }
        return message.get("content").getAsString();
    }

    float[] readEmbedding(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray embedding = root.getAsJsonArray("embedding");
        if (embedding == null) {
            throw new CompletionException(new IOException("Ollama embeddings response missing embedding"));
        }
        float[] vector = new float[embedding.size()];
        int i = 0;
        for (JsonElement element : embedding) {
            vector[i++] = element.getAsFloat();
        }
        return vector;
    }

    float[] readModernEmbedding(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray embeddings = root.getAsJsonArray("embeddings");
        if (embeddings != null && !embeddings.isEmpty() && embeddings.get(0).isJsonArray()) {
            JsonArray first = embeddings.get(0).getAsJsonArray();
            float[] vector = new float[first.size()];
            int i = 0;
            for (JsonElement element : first) {
                vector[i++] = element.getAsFloat();
            }
            return vector;
        }
        return readEmbedding(body);
    }
}
