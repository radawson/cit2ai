package net.cit2ai.avatar;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.camera.SnapshotFiles;
import org.bukkit.Bukkit;
import org.bukkit.Location;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class AvatarRestServer {
    private static final Gson GSON = new Gson();

    private final Cit2AiPlugin plugin;
    private HttpServer server;
    private ExecutorService executor;

    public AvatarRestServer(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    public synchronized void start(AvatarSettings settings) {
        stop();
        if (!settings.restEnabled()) {
            return;
        }
        if (!AvatarSafety.restBindAllowed(settings.restBind()) || !settings.restBindIsLoopback()) {
            plugin.getLogger().warning("Avatar REST API refused to bind to " + settings.restBind() + ". Use 127.0.0.1.");
            return;
        }
        if (!AvatarSafety.restTokenPresent(settings.restToken())) {
            plugin.getLogger().warning("Avatar REST API is enabled but avatar.rest.token is missing or shorter than 16 characters.");
            return;
        }
        try {
            server = HttpServer.create(new InetSocketAddress(settings.restBind(), settings.restPort()), 0);
            server.createContext("/v1/avatar", this::handle);
            executor = Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "cit2ai-avatar-rest");
                thread.setDaemon(true);
                return thread;
            });
            server.setExecutor(executor);
            server.start();
            plugin.getLogger().info("Avatar REST API listening on " + settings.restBind() + ":" + settings.restPort());
        } catch (IOException ex) {
            plugin.getLogger().warning("Unable to start avatar REST API: " + ex.getMessage());
            server = null;
        }
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            if (!authorized(exchange)) {
                write(exchange, 401, Map.of("error", "unauthorized"));
                return;
            }
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            if (path.equals("/v1/avatar") && method.equals("GET")) {
                write(exchange, 200, Map.of("where", sync(() -> plugin.avatar().where())));
                return;
            }
            if (path.equals("/v1/avatar/where") && method.equals("GET")) {
                write(exchange, 200, Map.of("where", sync(() -> plugin.avatar().where())));
                return;
            }
            if (path.equals("/v1/avatar/inventory") && method.equals("GET")) {
                write(exchange, 200, Map.of("inventory", sync(() -> plugin.inventory().describe(null))));
                return;
            }
            if (path.equals("/v1/avatar/abilities") && method.equals("GET")) {
                write(exchange, 200, Map.of("abilities", sync(() -> plugin.avatar().abilities().describe(
                        plugin.inventory() != null && plugin.inventory().settings().enabled()
                ))));
                return;
            }
            if (path.equals("/v1/avatar/events") && method.equals("GET")) {
                long after = queryLong(exchange, "after", 0L);
                List<Map<String, Object>> events = plugin.avatar().events().after(after).stream()
                        .map(AvatarEvent::asMap)
                        .toList();
                write(exchange, 200, Map.of("events", events, "latest", plugin.avatar().events().latestId()));
                return;
            }
            if (path.startsWith("/v1/avatar/jobs/") && method.equals("GET")) {
                String id = path.substring("/v1/avatar/jobs/".length());
                write(exchange, 200, Map.of("job", sync(() -> plugin.avatar().jobStatus(id))));
                return;
            }
            if (path.startsWith("/v1/avatar/snapshots/") && method.equals("GET")) {
                serveSnapshot(exchange, path.substring("/v1/avatar/snapshots/".length()));
                return;
            }
            if (!method.equals("POST")) {
                write(exchange, 405, Map.of("error", "method not allowed"));
                return;
            }
            JsonObject body = readBody(exchange);
            String result = dispatch(path, body);
            if (result == null) {
                write(exchange, 404, Map.of("error", "unknown endpoint"));
                return;
            }
            write(exchange, 200, Map.of("result", result));
        } catch (Exception ex) {
            write(exchange, 500, Map.of("error", ex.getMessage() == null ? "error" : ex.getMessage()));
        }
    }

    private String dispatch(String path, JsonObject body) throws Exception {
        return switch (path) {
            case "/v1/avatar/spawn" -> sync(() -> plugin.avatar().spawn(location(body, false), string(body, "name")));
            case "/v1/avatar/despawn" -> sync(() -> plugin.avatar().despawn());
            case "/v1/avatar/walk" -> sync(() -> plugin.avatar().walk(location(body, false)));
            case "/v1/avatar/fly" -> sync(() -> plugin.avatar().fly(location(body, false)));
            case "/v1/avatar/tp" -> sync(() -> plugin.avatar().teleport(location(body, true)));
            case "/v1/avatar/look" -> sync(() -> plugin.avatar().look(lookTarget(body)));
            case "/v1/avatar/follow" -> sync(() -> plugin.avatar().follow(string(body, "player")));
            case "/v1/avatar/companion" -> sync(() -> {
                String player = string(body, "player");
                if (player == null || player.isBlank() || player.equalsIgnoreCase("off")) {
                    return plugin.avatar().companionOff();
                }
                return plugin.avatar().companion(player);
            });
            case "/v1/avatar/say" -> sync(() -> plugin.avatar().say(string(body, "message")));
            case "/v1/avatar/tell" -> sync(() -> plugin.avatar().tell(string(body, "player"), string(body, "message")));
            case "/v1/avatar/stop" -> sync(() -> plugin.avatar().stop("rest"));
            case "/v1/avatar/equip" -> sync(() -> plugin.inventory().equip(null, string(body, "item"), string(body, "slot")));
            case "/v1/avatar/unequip" -> sync(() -> plugin.inventory().unequip(null, string(body, "slot")));
            case "/v1/avatar/snap" -> sync(() -> plugin.avatar().snap(snapTarget(body))).get(60, TimeUnit.SECONDS);
            default -> null;
        };
    }

    private Location location(JsonObject body, boolean look) {
        String world = string(body, "world");
        LocationParser.Target target = new LocationParser.Target(
                world,
                number(body, "x"),
                number(body, "y"),
                number(body, "z"),
                look ? floatNumber(body, "yaw") : null,
                look ? floatNumber(body, "pitch") : null,
                null
        );
        return plugin.avatar().resolveLocation(target, false);
    }

    private LocationParser.Target lookTarget(JsonObject body) {
        if (body.has("yaw") && body.has("pitch") && !body.has("x")) {
            return new LocationParser.Target(string(body, "world"), null, null, null,
                    floatNumber(body, "yaw"), floatNumber(body, "pitch"), null);
        }
        return new LocationParser.Target(
                string(body, "world"),
                number(body, "x"),
                number(body, "y"),
                number(body, "z"),
                null,
                null,
                null
        );
    }

    private LocationParser.Target snapTarget(JsonObject body) {
        if (body == null || !body.has("x")) {
            return null;
        }
        return new LocationParser.Target(
                string(body, "world"),
                number(body, "x"),
                number(body, "y"),
                number(body, "z"),
                floatNumber(body, "yaw"),
                floatNumber(body, "pitch"),
                null
        );
    }

    private void serveSnapshot(HttpExchange exchange, String fileName) throws IOException {
        Path folder = plugin.avatar().snapshots().snapshotFolder();
        Path file = SnapshotFiles.resolveSafe(folder, fileName);
        if (file == null || !Files.isRegularFile(file)) {
            write(exchange, 404, Map.of("error", "snapshot not found"));
            return;
        }
        byte[] bytes = Files.readAllBytes(file);
        String type = fileName.endsWith(".json") ? "application/json" : "image/png";
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private boolean authorized(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        String token = plugin.avatarSettings().restToken();
        if (header == null || !header.startsWith("Bearer ")) {
            return false;
        }
        byte[] left = header.substring("Bearer ".length()).trim().getBytes(StandardCharsets.UTF_8);
        byte[] right = token.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(left, right);
    }

    private <T> T sync(Callable<T> task) throws Exception {
        if (Bukkit.isPrimaryThread()) {
            return task.call();
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                future.complete(task.call());
            } catch (Exception ex) {
                future.completeExceptionally(ex);
            }
        });
        return future.get(15, TimeUnit.SECONDS);
    }

    private JsonObject readBody(HttpExchange exchange) throws IOException {
        String raw = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return new JsonObject();
        }
        return JsonParser.parseString(raw).getAsJsonObject();
    }

    private void write(HttpExchange exchange, int status, Map<String, ?> body) throws IOException {
        byte[] bytes = GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String string(JsonObject body, String key) {
        return body != null && body.has(key) && !body.get(key).isJsonNull() ? body.get(key).getAsString() : null;
    }

    private static Double number(JsonObject body, String key) {
        return body != null && body.has(key) && !body.get(key).isJsonNull() ? body.get(key).getAsDouble() : null;
    }

    private static Float floatNumber(JsonObject body, String key) {
        Double value = number(body, key);
        return value == null ? null : value.floatValue();
    }

    private static long queryLong(HttpExchange exchange, String key, long fallback) {
        String query = exchange.getRequestURI().getQuery();
        if (query == null) {
            return fallback;
        }
        for (String part : query.split("&")) {
            String[] pair = part.split("=", 2);
            if (pair.length == 2 && pair[0].equals(key)) {
                try {
                    return Long.parseLong(pair[1]);
                } catch (NumberFormatException ignored) {
                    return fallback;
                }
            }
        }
        return fallback;
    }
}
