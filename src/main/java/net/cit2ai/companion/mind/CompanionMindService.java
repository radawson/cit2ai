package net.cit2ai.companion.mind;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.cit2ai.api.ChatTurn;
import net.cit2ai.companion.CompanionMemory;
import net.cit2ai.ollama.OllamaClient;
import net.cit2ai.safety.PromptGuard;
import net.cit2ai.safety.ScanMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class CompanionMindService {
    public record PairKey(UUID companionId, UUID playerId) {
    }

    public record ReplyContext(List<ChatTurn> history, MindLayer layer, long generation) {
    }

    private final CompanionMindStore store;
    private final Logger logger;
    private final PromptGuard guard;
    private CompanionMindSettings settings;
    private OllamaClient chatClient;
    private OllamaClient embedClient;
    private final Map<PairKey, CompanionMemory> histories = new ConcurrentHashMap<>();
    private final Map<PairKey, List<Episode>> episodeCache = new ConcurrentHashMap<>();
    private final Map<PairKey, Long> lastActivity = new ConcurrentHashMap<>();
    private final Map<PairKey, Long> lastReflection = new ConcurrentHashMap<>();
    private final Map<PairKey, Boolean> dirty = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> forgotten = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicLong> companionGenerations = new ConcurrentHashMap<>();
    private final Map<PairKey, AtomicLong> pairGenerations = new ConcurrentHashMap<>();
    private final AtomicBoolean ticking = new AtomicBoolean(false);

    public CompanionMindService(
            CompanionMindStore store,
            CompanionMindSettings settings,
            OllamaClient chatClient,
            OllamaClient embedClient,
            PromptGuard guard,
            Logger logger
    ) {
        this.store = store;
        this.settings = settings;
        this.chatClient = chatClient;
        this.embedClient = embedClient;
        this.guard = guard;
        this.logger = logger == null ? Logger.getLogger("cit2ai") : logger;
    }

    public void reload(CompanionMindSettings settings, OllamaClient chatClient, OllamaClient embedClient) {
        this.settings = settings;
        this.chatClient = chatClient;
        this.embedClient = embedClient;
        histories.clear();
    }

    public CompanionMindSettings settings() {
        return settings;
    }

    public PersonalityState ensurePersonality(UUID companionId, String personalityName, String personalityRaw) {
        List<TraitSpec> starter = settings.seededTraits(personalityRaw);
        String fingerprint = TraitDeriver.fingerprint(personalityName, personalityRaw);
        PersonalityState stored = store.loadPersonality(companionId, starter, settings.maxStep()).orElse(null);
        if (stored == null) {
            TraitSet traits = TraitSet.seeded(starter, settings.maxStep());
            PersonalityState created = new PersonalityState(
                    companionId, traits, traits.selfDescription(), fingerprint, System.currentTimeMillis()
            );
            store.savePersonality(created);
            return created;
        }
        if (!fingerprint.equals(stored.seededFrom())) {
            TraitSet traits = TraitSet.seeded(starter, settings.maxStep());
            PersonalityState reseeded = stored.reseeded(traits, fingerprint, System.currentTimeMillis());
            store.savePersonality(reseeded);
            return reseeded;
        }
        TraitSet aligned = new TraitSet(starter, stored.traits() == null ? Map.of() : stored.traits().values(), settings.maxStep());
        if (stored.traits() == null || !aligned.values().equals(stored.traits().values())) {
            PersonalityState updated = stored.withTraits(aligned, System.currentTimeMillis());
            store.savePersonality(updated);
            return updated;
        }
        return stored.withTraits(aligned, stored.updatedAt());
    }

    public ReplyContext prepare(UUID companionId, UUID playerId, String query, String personalityName, String personalityRaw) {
        List<ChatTurn> history = history(companionId, playerId);
        long generation = generation(companionId, playerId);
        if (!settings.memoryEnabled() && !settings.personalityEnabled()) {
            return new ReplyContext(history, MindLayer.empty(), generation);
        }
        PersonalityState personality = settings.personalityEnabled()
                ? ensurePersonality(companionId, personalityName, personalityRaw)
                : null;
        RelationshipProfile relationship = settings.memoryEnabled()
                ? store.loadRelationship(companionId, playerId).orElse(RelationshipProfile.empty(companionId, playerId))
                : RelationshipProfile.empty(companionId, playerId);
        List<String> memories = List.of();
        if (settings.memoryEnabled()) {
            memories = retrieve(companionId, playerId, query);
        }
        MindLayer layer = new MindLayer(
                personality == null ? "" : personality.selfDescription(),
                personality == null || personality.traits() == null ? "" : personality.traits().display(),
                relationship.promptText(),
                memories,
                settings
        );
        touch(companionId, playerId);
        return new ReplyContext(history, layer, generation);
    }

    public long generation(UUID companionId, UUID playerId) {
        long companion = companionId == null ? 0L : companionGenerations.computeIfAbsent(companionId, ignored -> new AtomicLong()).get();
        long pair = companionId == null || playerId == null
                ? 0L
                : pairGenerations.computeIfAbsent(new PairKey(companionId, playerId), ignored -> new AtomicLong()).get();
        return companion * 1_000_000_007L + pair;
    }

    public void recordTurn(UUID companionId, UUID playerId, UUID npcId, String role, String content) {
        recordTurn(companionId, playerId, npcId, role, content, generation(companionId, playerId));
    }

    public void recordTurn(UUID companionId, UUID playerId, UUID npcId, String role, String content, long generation) {
        if (!current(companionId, playerId, generation)) {
            return;
        }
        memory(companionId, playerId).append(npcId, playerId, role, content);
        if (store != null && settings.memoryEnabled()) {
            store.appendTurn(companionId, playerId, role, content, settings.maxHistoryTurns());
        }
        touch(companionId, playerId);
        if (settings.memoryEnabled() || settings.personalityEnabled()) {
            dirty.put(new PairKey(companionId, playerId), Boolean.TRUE);
        }
    }

    public List<ChatTurn> history(UUID companionId, UUID playerId) {
        CompanionMemory memory = memory(companionId, playerId);
        if (memory.size() == 0 && store != null && settings.memoryEnabled()) {
            memory.replace(store.recentTurns(companionId, playerId, settings.maxHistoryTurns()));
        }
        return memory.recent();
    }

    public void afterExchange(UUID companionId, UUID playerId, String playerText, String reply) {
        afterExchange(companionId, playerId, playerText, reply, generation(companionId, playerId));
    }

    public void afterExchange(UUID companionId, UUID playerId, String playerText, String reply, long generation) {
        if (!settings.memoryEnabled() || store == null || !current(companionId, playerId, generation)) {
            return;
        }
        JsonObject payload = new JsonObject();
        payload.addProperty("player", playerText == null ? "" : playerText);
        payload.addProperty("reply", reply == null ? "" : reply);
        payload.addProperty("generation", generation);
        MindJob job = new MindJob(0L, companionId, playerId, MindJob.EXTRACT, payload.toString(), 0, System.currentTimeMillis(), System.currentTimeMillis());
        long id = store.enqueue(job);
        runJob(new MindJob(id, companionId, playerId, MindJob.EXTRACT, payload.toString(), 0, job.nextAttemptAt(), job.createdAt()));
    }

    public void endSession(UUID companionId, UUID playerId) {
        if (companionId == null || playerId == null) {
            return;
        }
        PairKey key = new PairKey(companionId, playerId);
        if (!Boolean.TRUE.equals(dirty.get(key))) {
            return;
        }
        queueReflection(companionId, playerId);
    }

    public void endCompanionSessions(UUID companionId) {
        for (PairKey key : List.copyOf(dirty.keySet())) {
            if (key.companionId().equals(companionId)) {
                endSession(key.companionId(), key.playerId());
            }
        }
    }

    public void tick() {
        if (store == null || !ticking.compareAndSet(false, true)) {
            return;
        }
        try {
            long now = System.currentTimeMillis();
            long idleMs = settings.idleTimeoutSeconds() * 1000L;
            for (Map.Entry<PairKey, Long> entry : lastActivity.entrySet()) {
                if (now - entry.getValue() >= idleMs) {
                    endSession(entry.getKey().companionId(), entry.getKey().playerId());
                }
            }
            for (MindJob job : store.dueJobs(now, 4)) {
                runJob(job);
            }
        } catch (RuntimeException ex) {
            logger.log(Level.WARNING, "Companion mind tick failed", ex);
        } finally {
            ticking.set(false);
        }
    }

    public String describe(UUID companionId, UUID playerId, String personalityName, String personalityRaw) {
        PersonalityState personality = ensurePersonality(companionId, personalityName, personalityRaw);
        RelationshipProfile relationship = store.loadRelationship(companionId, playerId)
                .orElse(RelationshipProfile.empty(companionId, playerId));
        List<Episode> episodes = store.listEpisodes(companionId, playerId);
        List<Episode> top = settings.scorer().retrieve(episodes, new float[0], Math.min(5, settings.topK()), System.currentTimeMillis());
        StringBuilder out = new StringBuilder();
        out.append("Starter personality: ").append(personalityName == null ? "companion" : personalityName);
        out.append("\nTraits: ").append(personality.traits().display());
        out.append("\nManner: ").append(personality.selfDescription());
        if (!relationship.blank()) {
            out.append("\nRelationship: ").append(relationship.promptText());
        } else {
            out.append("\nRelationship: still forming.");
        }
        if (top.isEmpty()) {
            out.append("\nMemories: none yet.");
        } else {
            out.append("\nMemories:");
            for (Episode episode : top) {
                out.append("\n- ").append(episode.content());
            }
        }
        return out.toString();
    }

    public String traits(UUID companionId, String personalityName, String personalityRaw) {
        PersonalityState personality = ensurePersonality(companionId, personalityName, personalityRaw);
        return "Starter personality: " + (personalityName == null ? "companion" : personalityName)
                + "\nTraits: " + personality.traits().display()
                + "\nManner: " + personality.selfDescription();
    }

    public void forget(UUID companionId, UUID playerId) {
        bumpPair(companionId, playerId);
        store.forgetPair(companionId, playerId);
        PairKey key = new PairKey(companionId, playerId);
        histories.remove(key);
        episodeCache.remove(key);
        lastActivity.remove(key);
        lastReflection.remove(key);
        dirty.remove(key);
    }

    public void forgetAll(UUID companionId) {
        for (UUID playerId : store.playersFor(companionId)) {
            forget(companionId, playerId);
        }
    }

    public void resetToStarter(UUID companionId, String personalityName, String personalityRaw) {
        bumpCompanion(companionId);
        forgetAll(companionId);
        store.resetPersonality(companionId);
        ensurePersonality(companionId, personalityName, personalityRaw);
    }

    public void deleteCompanion(UUID companionId) {
        if (companionId != null) {
            forgotten.put(companionId, Boolean.TRUE);
            bumpCompanion(companionId);
        }
        forgetAll(companionId);
        store.forgetCompanion(companionId);
    }

    private List<String> retrieve(UUID companionId, UUID playerId, String query) {
        PairKey key = new PairKey(companionId, playerId);
        List<Episode> episodes = episodeCache.computeIfAbsent(key, ignored -> store.listEpisodes(companionId, playerId));
        if (episodes.isEmpty()) {
            return List.of();
        }
        float[] embedding = embed(query);
        List<Episode> top = settings.scorer().retrieve(episodes, embedding, settings.topK(), System.currentTimeMillis());
        List<Long> ids = top.stream().map(Episode::id).toList();
        store.touchEpisodes(ids, System.currentTimeMillis());
        episodeCache.put(key, store.listEpisodes(companionId, playerId));
        List<String> texts = new ArrayList<>();
        for (Episode episode : top) {
            texts.add(episode.content());
        }
        return texts;
    }

    private void runJob(MindJob job) {
        if (job == null || store == null || forgotten(job.companionId())) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!store.claimJob(job.id(), now, now + 60_000L)) {
            return;
        }
        try {
            boolean done = switch (job.kind()) {
                case MindJob.EXTRACT -> extract(job);
                case MindJob.EMBED -> embedEpisode(job);
                case MindJob.REFLECT -> reflect(job);
                default -> true;
            };
            if (!current(job.companionId(), job.playerId(), jobGeneration(job))) {
                store.deleteJob(job.id());
                return;
            }
            if (done) {
                store.deleteJob(job.id());
            } else {
                retry(job);
            }
        } catch (RuntimeException ex) {
            logger.log(Level.INFO, "Companion mind job " + job.kind() + " will retry", ex);
            retry(job);
        }
    }

    private boolean extract(MindJob job) {
        JsonObject payload = parse(job.payload());
        String player = text(payload, "player");
        String reply = text(payload, "reply");
        String prompt = """
                Extract notable memories from this companion conversation.
                Return JSON only: {"memories":[{"text":"...","importance":1-10,"kind":"fact|event|preference|joke"}]}
                Keep only facts about the player, shared events, preferences, or in-jokes.
                If nothing is worth keeping, return {"memories":[]}.
                Player: %s
                Companion: %s
                """.formatted(player, reply);
        String raw = chat(prompt);
        if (raw == null) {
            return false;
        }
        if (!current(job.companionId(), job.playerId(), jobGeneration(job))) {
            return true;
        }
        List<MindJson.ExtractedMemory> extracted = MindJson.parseExtract(raw);
        long now = System.currentTimeMillis();
        List<Episode> existing = new ArrayList<>(store.listEpisodes(job.companionId(), job.playerId()));
        for (MindJson.ExtractedMemory memory : extracted) {
            String clean = sanitize(memory.text());
            if (clean.isBlank()) {
                continue;
            }
            float[] embedding = embed(clean);
            if (!current(job.companionId(), job.playerId(), jobGeneration(job))) {
                return true;
            }
            Episode duplicate = settings.scorer().findDuplicate(existing, clean, embedding, settings.dedupeThreshold());
            if (duplicate != null) {
                Episode merged = duplicate.merged(clean.length() >= duplicate.content().length() ? clean : duplicate.content(),
                        memory.importance(), embedding, now);
                store.updateEpisode(merged);
                if (embedding.length == 0) {
                    enqueueEmbed(job.companionId(), job.playerId(), duplicate.id(), merged.content(), now);
                }
                continue;
            }
            Episode episode = new Episode(0L, job.companionId(), job.playerId(), clean, memory.importance(), embedding, now, now, 0.0);
            long id = store.insertEpisode(episode);
            Episode stored = new Episode(id, episode.companionId(), episode.playerId(), episode.content(),
                    episode.importance(), episode.embedding(), episode.createdAt(), episode.lastAccessedAt(), 0.0);
            existing.add(stored);
            if (embedding.length == 0) {
                enqueueEmbed(job.companionId(), job.playerId(), id, clean, now);
            }
        }
        if (!current(job.companionId(), job.playerId(), jobGeneration(job))) {
            return true;
        }
        prune(job.companionId(), job.playerId());
        episodeCache.remove(new PairKey(job.companionId(), job.playerId()));
        return true;
    }

    private boolean embedEpisode(MindJob job) {
        JsonObject payload = parse(job.payload());
        long id = payload.has("id") ? payload.get("id").getAsLong() : 0L;
        String text = text(payload, "text");
        if (!current(job.companionId(), job.playerId(), jobGeneration(job))) {
            return true;
        }
        float[] embedding = embed(text);
        if (embedding.length == 0) {
            return false;
        }
        for (Episode episode : store.listEpisodes(job.companionId(), job.playerId())) {
            if (episode.id() == id) {
                store.updateEpisode(episode.withEmbedding(embedding));
                episodeCache.remove(new PairKey(job.companionId(), job.playerId()));
                return true;
            }
        }
        return true;
    }

    private boolean reflect(MindJob job) {
        PairKey key = new PairKey(job.companionId(), job.playerId());
        long now = System.currentTimeMillis();
        Long last = lastReflection.get(key);
        if (last != null && now - last < settings.reflectionIntervalSeconds() * 1000L) {
            return false;
        }
        List<ChatTurn> history = settings.memoryEnabled()
                ? store.recentTurns(job.companionId(), job.playerId(), settings.maxHistoryTurns())
                : history(job.companionId(), job.playerId());
        List<Episode> episodes = store.listEpisodes(job.companionId(), job.playerId());
        RelationshipProfile relationship = store.loadRelationship(job.companionId(), job.playerId())
                .orElse(RelationshipProfile.empty(job.companionId(), job.playerId()));
        PersonalityState personality = store.loadPersonality(job.companionId(), settings.traits(), settings.maxStep()).orElse(null);
        StringBuilder transcript = new StringBuilder();
        for (ChatTurn turn : history) {
            transcript.append(turn.role()).append(": ").append(turn.content()).append('\n');
        }
        StringBuilder memoryLines = new StringBuilder();
        for (Episode episode : episodes) {
            memoryLines.append(episode.id()).append(": ").append(episode.content()).append('\n');
        }
        String prompt = """
                Update this companion's relationship and personality from the latest conversation.
                Return JSON only:
                {"relationship":{"summary":"...","tone":"...","trust":0-1,"affinity":0-1},"traits":{"warmth":0.01},"memories":{"drop":[],"merge":[{"ids":[1,2],"text":"...","importance":5}]}}
                Trait values are small deltas, not replacements. Stay close to the starter personality.
                Current relationship: %s
                Current traits: %s
                Memories:
                %s
                Transcript:
                %s
                """.formatted(
                relationship.promptText(),
                personality == null || personality.traits() == null ? "" : personality.traits().display(),
                memoryLines,
                transcript
        );
        String raw = chat(prompt);
        if (raw == null) {
            return false;
        }
        if (!current(job.companionId(), job.playerId(), jobGeneration(job))) {
            return true;
        }
        MindJson.Reflection parsed = MindJson.parseReflection(raw);
        if (!parsed.usable()) {
            return false;
        }
        if (!current(job.companionId(), job.playerId(), jobGeneration(job))) {
            return true;
        }
        if (settings.memoryEnabled()
                && (!parsed.summary().isBlank() || parsed.trust() != null || parsed.affinity() != null || !parsed.tone().isBlank())) {
            store.saveRelationship(new RelationshipProfile(
                    job.companionId(),
                    job.playerId(),
                    parsed.summary().isBlank() ? relationship.summary() : sanitize(parsed.summary()),
                    parsed.tone().isBlank() ? relationship.tone() : sanitize(parsed.tone()),
                    parsed.trust() == null ? relationship.trust() : parsed.trust(),
                    parsed.affinity() == null ? relationship.affinity() : parsed.affinity(),
                    now
            ));
        }
        if (settings.personalityEnabled() && personality != null && personality.traits() != null && !parsed.traitDeltas().isEmpty()) {
            TraitSet next = personality.traits().applyDeltas(parsed.traitDeltas());
            store.savePersonality(personality.withTraits(next, now));
        }
        if (settings.memoryEnabled() && !parsed.dropIds().isEmpty()) {
            store.deleteEpisodes(job.companionId(), job.playerId(), parsed.dropIds());
        }
        if (settings.memoryEnabled()) {
            for (MindJson.MergeDraft merge : parsed.merges()) {
                mergeMemories(job.companionId(), job.playerId(), merge, now);
            }
            prune(job.companionId(), job.playerId());
        }
        episodeCache.remove(key);
        lastReflection.put(key, now);
        dirty.remove(key);
        return true;
    }

    private void mergeMemories(UUID companionId, UUID playerId, MindJson.MergeDraft merge, long now) {
        List<Episode> episodes = store.listEpisodes(companionId, playerId);
        Episode keep = null;
        List<Long> drop = new ArrayList<>();
        for (Episode episode : episodes) {
            if (!merge.ids().contains(episode.id())) {
                continue;
            }
            if (keep == null) {
                keep = episode;
            } else {
                drop.add(episode.id());
            }
        }
        if (keep == null) {
            return;
        }
        String clean = sanitize(merge.text());
        float[] embedding = embed(clean);
        Episode merged = keep.merged(clean, merge.importance(), embedding, now);
        store.updateEpisode(merged);
        if (embedding.length == 0) {
            enqueueEmbed(companionId, playerId, keep.id(), merged.content(), now);
        }
        store.deleteEpisodes(companionId, playerId, drop);
    }

    private void prune(UUID companionId, UUID playerId) {
        List<Episode> episodes = store.listEpisodes(companionId, playerId);
        List<Episode> kept = settings.scorer().prune(episodes, settings.maxMemories(), System.currentTimeMillis());
        if (kept.size() == episodes.size()) {
            return;
        }
        List<Long> drop = new ArrayList<>();
        for (Episode episode : episodes) {
            if (kept.stream().noneMatch(item -> item.id() == episode.id())) {
                drop.add(episode.id());
            }
        }
        store.deleteEpisodes(companionId, playerId, drop);
    }

    private void queueReflection(UUID companionId, UUID playerId) {
        if (store == null || forgotten(companionId) || (!settings.memoryEnabled() && !settings.personalityEnabled())) {
            return;
        }
        if (store.hasPendingJob(companionId, playerId, MindJob.REFLECT)) {
            return;
        }
        JsonObject payload = new JsonObject();
        payload.addProperty("player", playerId.toString());
        payload.addProperty("generation", generation(companionId, playerId));
        long now = System.currentTimeMillis();
        MindJob job = new MindJob(0L, companionId, playerId, MindJob.REFLECT, payload.toString(), 0, now, now);
        long id = store.enqueue(job);
        runJob(new MindJob(id, companionId, playerId, MindJob.REFLECT, payload.toString(), 0, now, now));
    }

    private boolean forgotten(UUID companionId) {
        return companionId != null && Boolean.TRUE.equals(forgotten.get(companionId));
    }

    private boolean current(UUID companionId, UUID playerId, long generation) {
        return !forgotten(companionId) && generation(companionId, playerId) == generation;
    }

    private long jobGeneration(MindJob job) {
        JsonObject payload = parse(job.payload());
        if (payload.has("generation")) {
            return payload.get("generation").getAsLong();
        }
        return generation(job.companionId(), job.playerId());
    }

    private void bumpPair(UUID companionId, UUID playerId) {
        if (companionId == null || playerId == null) {
            return;
        }
        pairGenerations.computeIfAbsent(new PairKey(companionId, playerId), ignored -> new AtomicLong()).incrementAndGet();
    }

    private void bumpCompanion(UUID companionId) {
        if (companionId == null) {
            return;
        }
        companionGenerations.computeIfAbsent(companionId, ignored -> new AtomicLong()).incrementAndGet();
    }

    private void enqueueEmbed(UUID companionId, UUID playerId, long episodeId, String text, long now) {
        JsonObject embedPayload = new JsonObject();
        embedPayload.addProperty("id", episodeId);
        embedPayload.addProperty("text", text);
        embedPayload.addProperty("generation", generation(companionId, playerId));
        store.enqueue(new MindJob(0L, companionId, playerId, MindJob.EMBED, embedPayload.toString(), 0, now, now));
    }

    private void retry(MindJob job) {
        int attempts = job.attempts() + 1;
        long delay = Math.min(15 * 60_000L, 15_000L * (1L << Math.min(attempts, 6)));
        if (MindJob.REFLECT.equals(job.kind())) {
            delay = Math.max(delay, settings.reflectionIntervalSeconds() * 1000L);
        }
        store.markJobRetry(job.id(), attempts, System.currentTimeMillis() + delay);
    }

    private CompanionMemory memory(UUID companionId, UUID playerId) {
        return histories.computeIfAbsent(
                new PairKey(companionId, playerId),
                ignored -> new CompanionMemory(settings.maxHistoryTurns())
        );
    }

    private void touch(UUID companionId, UUID playerId) {
        lastActivity.put(new PairKey(companionId, playerId), System.currentTimeMillis());
    }

    private float[] embed(String text) {
        if (embedClient == null || text == null || text.isBlank()) {
            return new float[0];
        }
        try {
            float[] vector = embedClient.embedModern(text).get(20, TimeUnit.SECONDS);
            return vector == null ? new float[0] : vector;
        } catch (Exception ex) {
            return new float[0];
        }
    }

    private String chat(String prompt) {
        if (chatClient == null) {
            return null;
        }
        try {
            return chatClient.chatJson(List.of(
                    new OllamaClient.ChatMessage("system", "Return valid JSON only."),
                    new OllamaClient.ChatMessage("user", prompt)
            )).get(45, TimeUnit.SECONDS);
        } catch (Exception ex) {
            return null;
        }
    }

    private String sanitize(String text) {
        if (guard == null) {
            return text == null ? "" : text.trim();
        }
        return guard.sanitizeUntrusted(text, ScanMode.PLAYER, "companion-mind");
    }

    private static JsonObject parse(String raw) {
        try {
            return JsonParser.parseString(raw == null ? "{}" : raw).getAsJsonObject();
        } catch (RuntimeException ex) {
            return new JsonObject();
        }
    }

    private static String text(JsonObject object, String key) {
        return object != null && object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
    }
}
