package net.cit2ai.ollama;

import com.sun.net.httpserver.HttpServer;
import net.cit2ai.TestSettings;
import net.cit2ai.api.BrainRequest;
import net.cit2ai.api.BrainResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OllamaClientTest {
    private HttpServer server;
    private String baseUrl;
    private volatile String lastChatBody;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/tags", exchange -> write(exchange, 200, "{\"models\":[]}"));
        server.createContext("/api/chat", exchange -> {
            lastChatBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            write(exchange, 200, """
                    {"message":{"role":"assistant","content":"{\\"say\\":\\"Welcome.\\",\\"action\\":\\"look_at_player\\",\\"target\\":\\"\\",\\"memory\\":{\\"player_note\\":\\"Greeted the smith\\",\\"world_fact\\":\\"\\"}}"}}
                    """);
        });
        server.createContext("/api/embeddings", exchange -> write(exchange, 200, "{\"embedding\":[0.1,0.2,0.3]}"));
        server.createContext("/api/embed", exchange -> write(exchange, 200, "{\"embeddings\":[[0.4,0.5,0.6]]}"));
        server.createContext("/api/ps", exchange -> write(exchange, 200, """
                {"models":[{"name":"qwen3:14b","model":"qwen3:14b"}]}
                """));
        server.createContext("/api/generate", exchange -> {
            lastChatBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            write(exchange, 200, "{\"model\":\"qwen3:14b\",\"response\":\"\",\"done\":true}");
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void chatAndEmbeddingsUseMockedHttp() throws Exception {
        OllamaClient client = new OllamaClient(TestSettings.create(baseUrl));
        String content = client.chat(List.of(new OllamaClient.ChatMessage("user", "Hello"))).get(3, TimeUnit.SECONDS);
        assertTrue(content.contains("Welcome."));
        assertTrue(lastChatBody.contains("\"think\":false"));
        assertTrue(lastChatBody.contains("\"format\""));
        assertTrue(lastChatBody.contains("qwen3:14b"));

        float[] embedding = client.embed("forge").get(3, TimeUnit.SECONDS);
        assertEquals(3, embedding.length);
        assertEquals(0.2f, embedding[1], 0.0001);
        float[] modern = client.embedModern("forge").get(3, TimeUnit.SECONDS);
        assertEquals(3, modern.length);
        assertEquals(0.5f, modern[1], 0.0001);
        assertTrue(client.ping().get(3, TimeUnit.SECONDS));
        assertTrue(client.chatModelLoaded().get(3, TimeUnit.SECONDS));
        client.warmupChatModel().get(3, TimeUnit.SECONDS);
        assertTrue(lastChatBody.contains("\"prompt\":\"\""));
        assertTrue(lastChatBody.contains("\"keep_alive\":\"1m\""));
        assertFalse(OllamaClient.readChatModelLoaded("{\"models\":[]}", "qwen3:14b"));
        assertTrue(OllamaClient.modelNameMatches("qwen3:latest", "qwen3"));
    }

    @Test
    void brainProviderFallsBackWhenServerIsDown() throws Exception {
        server.stop(0);
        var settings = TestSettings.create(baseUrl);
        try (OllamaBrainProvider provider = new OllamaBrainProvider(settings)) {
            BrainResponse response = provider.complete(new BrainRequest(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    "Steve",
                    "Borin",
                    "Hello",
                    "You are a smith.",
                    List.of(),
                    List.of(),
                    ""
            )).get(5, TimeUnit.SECONDS);
            assertTrue(response.fallback());
            assertFalse(response.say().isBlank());
        }
    }

    private static void write(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
