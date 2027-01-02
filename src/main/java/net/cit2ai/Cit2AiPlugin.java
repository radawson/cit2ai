package net.cit2ai;

import net.cit2ai.action.SafeNpcActionExecutor;
import net.cit2ai.api.AiBrainProvider;
import net.cit2ai.api.MemoryStore;
import net.cit2ai.api.NpcActionExecutor;
import net.cit2ai.avatar.AvatarInventoryService;
import net.cit2ai.avatar.PluginChunkTickets;
import net.cit2ai.avatar.AvatarInventorySettings;
import net.cit2ai.avatar.AvatarInventoryStore;
import net.cit2ai.avatar.AvatarRestServer;
import net.cit2ai.avatar.AvatarService;
import net.cit2ai.avatar.AvatarSettings;
import net.cit2ai.avatar.AvatarStateStore;
import net.cit2ai.citizens.AvatarTrait;
import net.cit2ai.citizens.Cit2AiTrait;
import net.cit2ai.citizens.CompanionTrait;
import net.cit2ai.citizens.NpcMotionController;
import net.cit2ai.command.AskCommand;
import net.cit2ai.command.Cit2AiCommand;
import net.cit2ai.command.TalkCommand;
import net.cit2ai.companion.CompanionService;
import net.cit2ai.companion.CompanionSettings;
import net.cit2ai.companion.CompanionStore;
import net.cit2ai.config.PluginSettings;
import net.cit2ai.conversation.ConversationRegistry;
import net.cit2ai.conversation.ConversationService;
import net.cit2ai.conversation.DelayMessageResolver;
import net.cit2ai.conversation.DelayMessageSet;
import net.cit2ai.listener.AvatarListener;
import net.cit2ai.listener.CompanionListener;
import net.cit2ai.listener.ConversationChatListener;
import net.cit2ai.listener.PlayerSessionListener;
import net.cit2ai.memory.MemorySummarizer;
import net.cit2ai.ollama.OllamaBrainProvider;
import net.cit2ai.personality.NpcBinding;
import net.cit2ai.personality.NpcBindingStore;
import net.cit2ai.personality.NpcProfile;
import net.cit2ai.personality.Personality;
import net.cit2ai.personality.PersonalityLibrary;
import net.cit2ai.safety.FilePermissionAudit;
import net.cit2ai.safety.PromptGuard;
import net.cit2ai.safety.PromptGuardSettings;
import net.cit2ai.safety.TrustedManifest;
import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.DelegatingMemoryStore;
import net.cit2ai.storage.LegacyMigrator;
import net.cit2ai.storage.SchemaInstaller;
import net.cit2ai.storage.SqlMemoryStore;
import net.cit2ai.storage.StorageExecutor;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.trait.TraitInfo;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

public final class Cit2AiPlugin extends JavaPlugin {
    private PluginSettings settings;
    private PromptGuardSettings promptGuardSettings;
    private PromptGuard promptGuard;
    private PersonalityLibrary personalities;
    private NpcBindingStore bindings;
    private SqlMemoryStore memory;
    private final DelegatingMemoryStore memoryService = new DelegatingMemoryStore();
    private DatabasePool pool;
    private StorageExecutor storage;
    private OllamaBrainProvider brain;
    private ConversationRegistry sessions;
    private ConversationService conversations;
    private NpcMotionController motion;
    private SafeNpcActionExecutor actions;
    private MemorySummarizer summarizer;
    private AvatarSettings avatarSettings;
    private AvatarService avatar;
    private AvatarInventoryService inventory;
    private AvatarRestServer avatarRest;
    private CompanionSettings companionSettings;
    private CompanionService companions;
    private PluginChunkTickets chunkTickets;
    private final AtomicBoolean storageReady = new AtomicBoolean(false);
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    private final List<String> pendingPersonalityAlerts = new java.util.concurrent.CopyOnWriteArrayList<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.settings = PluginSettings.from(getConfig());
        this.avatarSettings = AvatarSettings.from(getConfig());
        this.companionSettings = CompanionSettings.from(getConfig(), settings);
        this.promptGuardSettings = PromptGuardSettings.from(getConfig(), getLogger());
        this.promptGuard = new PromptGuard(promptGuardSettings);
        Path data = getDataFolder().toPath();
        try {
            Files.createDirectories(data.resolve("personalities"));
            Files.createDirectories(data.resolve(avatarSettings.snapshotFolder()));
            copyDefaultPersonality("personalities/blacksmith.txt");
            copyDefaultPersonality("personalities/tavernkeeper.md");
            copyDefaultPersonality("personalities/companion.md");
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to prepare cit2ai data folders", ex);
        }

        this.personalities = new PersonalityLibrary(data.resolve("personalities"));
        attachPersonalityProtection();
        this.personalities.reload();
        afterPersonalityLoad();
        this.storage = new StorageExecutor();
        this.brain = new OllamaBrainProvider(settings);
        this.brain.setPromptGuard(promptGuard);
        this.sessions = new ConversationRegistry(Clock.systemUTC(), Duration.ofSeconds(settings.conversationTimeoutSeconds()));
        this.motion = new NpcMotionController(settings);
        this.actions = new SafeNpcActionExecutor(this);
        this.conversations = new ConversationService(this);
        this.chunkTickets = new PluginChunkTickets(this);
        this.avatar = new AvatarService(this, avatarSettings);
        this.inventory = new AvatarInventoryService(this, AvatarInventorySettings.from(getConfig()));
        this.companions = new CompanionService(this, companionSettings);
        this.avatarRest = new AvatarRestServer(this);

        Bukkit.getServicesManager().register(AiBrainProvider.class, brain, this, ServicePriority.Normal);
        Bukkit.getServicesManager().register(MemoryStore.class, memoryService, this, ServicePriority.Normal);
        Bukkit.getServicesManager().register(NpcActionExecutor.class, actions, this, ServicePriority.Normal);

        if (CitizensAPI.hasImplementation()) {
            CitizensAPI.getTraitFactory().registerTrait(TraitInfo.create(Cit2AiTrait.class).withName("cit2ai"));
            CitizensAPI.getTraitFactory().registerTrait(TraitInfo.create(AvatarTrait.class).withName("cit2aiavatar"));
            CitizensAPI.getTraitFactory().registerTrait(TraitInfo.create(CompanionTrait.class).withName("cit2aicompanion"));
        } else {
            getLogger().severe("Citizens is not available. cit2ai cannot start.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        Cit2AiCommand cit2aiCommand = new Cit2AiCommand(this);
        getCommand("cit2ai").setExecutor(cit2aiCommand);
        getCommand("cit2ai").setTabCompleter(cit2aiCommand);
        getCommand("talk").setExecutor(new TalkCommand(this));
        getCommand("ask").setExecutor(new AskCommand(this));

        Bukkit.getPluginManager().registerEvents(new ConversationChatListener(this), this);
        Bukkit.getPluginManager().registerEvents(new PlayerSessionListener(this), this);
        Bukkit.getPluginManager().registerEvents(new AvatarListener(this), this);
        Bukkit.getPluginManager().registerEvents(new CompanionListener(this), this);

        Bukkit.getScheduler().runTaskTimer(this, () -> conversations.tick(), 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, () -> avatar.tick(), 5L, 5L);
        Bukkit.getScheduler().runTaskTimer(this, () -> companions.tick(), 5L, 5L);
        avatarRest.start(avatarSettings);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> brain.refreshReachable(), 20L, 20L * 30);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> brain.modelLoad().refreshIfStale(), 40L, 40L);
        if (settings.delayFeedback().warmupOnEnable()) {
            Bukkit.getScheduler().runTaskAsynchronously(this, () -> brain.warmupChatModel());
        }

        storage.execute(() -> startStorage(data));

        getLogger().info("cit2ai enabling with chat model " + settings.chatModel()
                + " against " + settings.ollamaBaseUrl()
                + " using " + settings.database().describe());
    }

    private void startStorage(Path data) {
        try {
            this.pool = DatabasePool.open(settings.database(), data);
            SchemaInstaller.install(pool);
            new LegacyMigrator(pool, getLogger()).migrateIfNeeded(data);
            this.memory = new SqlMemoryStore(pool);
            this.bindings = new NpcBindingStore(pool);
            this.bindings.reload();
            AvatarStateStore avatarStore = new AvatarStateStore(pool);
            avatar.attachStore(avatarStore);
            AvatarInventoryStore inventoryStore = new AvatarInventoryStore(pool);
            inventory.attachStore(inventoryStore);
            inventory.loadNow();
            companions.attachStore(new CompanionStore(pool), pool);
            this.summarizer = new MemorySummarizer(memory, brain, settings, getLogger(), this::runStorageWrite);
            if (shuttingDown.get()) {
                memoryService.detach();
                return;
            }
            memoryService.attach(memory);
            storageReady.set(true);
            Bukkit.getScheduler().runTask(this, () -> {
                if (shuttingDown.get() || !isEnabled()) {
                    return;
                }
                inventory.applyLoaded();
                syncTraitsFromBindings();
                avatar.restoreIfNeeded();
                companions.restoreOnline();
                Bukkit.getScheduler().runTaskTimerAsynchronously(
                        this,
                        () -> storage.execute(() -> summarizer.tick()),
                        20L * settings.summarizeIntervalSeconds(),
                        20L * settings.summarizeIntervalSeconds()
                );
                getLogger().info("cit2ai storage ready: " + settings.database().describe());
            });
        } catch (RuntimeException ex) {
            getLogger().log(Level.SEVERE, "Unable to start cit2ai SQL storage", ex);
            if (!shuttingDown.get()) {
                Bukkit.getScheduler().runTask(this, () -> Bukkit.getPluginManager().disablePlugin(this));
            }
        }
    }

    @Override
    public void onDisable() {
        shuttingDown.set(true);
        if (conversations != null && sessions != null) {
            sessions.activeSessions().forEach(session -> conversations.endSession(session.playerId(), false));
        }
        if (avatarRest != null) {
            avatarRest.stop();
        }
        if (inventory != null) {
            if (avatar != null && avatar.npc() != null) {
                inventory.captureFromNpc(avatar.npc());
            }
            inventory.persist(true);
        }
        if (companions != null) {
            companions.shutdown();
        }
        if (avatar != null) {
            avatar.shutdown();
        }
        if (chunkTickets != null) {
            chunkTickets.releaseAll();
        }
        storageReady.set(false);
        memoryService.detach();
        if (brain != null) {
            brain.close();
        }
        if (storage != null) {
            storage.close();
        }
        Bukkit.getServicesManager().unregisterAll(this);
        memoryService.close();
        if (pool != null) {
            pool.close();
        }
    }

    public void reloadPlugin() {
        reloadConfig();
        this.settings = PluginSettings.from(getConfig());
        this.avatarSettings = AvatarSettings.from(getConfig());
        this.companionSettings = CompanionSettings.from(getConfig(), settings);
        if (avatar != null) {
            avatar.reload(avatarSettings);
        }
        if (inventory != null) {
            inventory.reload(AvatarInventorySettings.from(getConfig()));
        }
        if (companions != null) {
            companions.reload(companionSettings);
        }
        if (avatarRest != null) {
            avatarRest.start(avatarSettings);
        }
        this.promptGuardSettings = PromptGuardSettings.from(getConfig(), getLogger());
        this.promptGuard = new PromptGuard(promptGuardSettings);
        if (brain != null) {
            brain.setPromptGuard(promptGuard);
        }
        attachPersonalityProtection();
        personalities.reload();
        afterPersonalityLoad();
        if (!storageReady.get() || bindings == null) {
            return;
        }
        storage.execute(() -> {
            bindings.reload();
            Bukkit.getScheduler().runTask(this, this::syncTraitsFromBindings);
        });
    }

    public void saveBinding(NpcBinding binding) {
        bindings.remember(binding);
        storage.execute(() -> {
            try {
                bindings.persist(binding);
            } catch (RuntimeException ex) {
                getLogger().log(Level.SEVERE, "Failed to save NPC binding " + binding.npcId(), ex);
            }
        });
    }

    public void deleteBinding(java.util.UUID npcId) {
        if (bindings != null) {
            bindings.forget(npcId);
        }
        storage.execute(() -> {
            try {
                if (bindings != null) {
                    bindings.persistDelete(npcId);
                }
            } catch (RuntimeException ex) {
                getLogger().log(Level.SEVERE, "Failed to delete NPC binding " + npcId, ex);
            }
        });
    }

    public <T> CompletableFuture<T> storageCall(Callable<T> task) {
        return storage.submit(task);
    }

    public CompletableFuture<Void> storageRun(Runnable task) {
        return storage.run(task);
    }

    public void storageRunLogged(String action, Runnable task) {
        storageRun(task).whenComplete((ignored, error) -> {
            if (error != null) {
                getLogger().log(Level.SEVERE, "Failed to " + action, error);
            }
        });
    }

    private void runStorageWrite(Runnable task) {
        if (shuttingDown.get() || storage == null) {
            return;
        }
        try {
            storage.execute(() -> {
                if (shuttingDown.get()) {
                    return;
                }
                task.run();
            });
        } catch (RuntimeException ex) {
            getLogger().log(Level.SEVERE, "Unable to queue cit2ai storage write", ex);
        }
    }

    public void replyAsync(CommandSender sender, Callable<String> task) {
        storage.submit(task).whenComplete((message, error) -> Bukkit.getScheduler().runTask(this, () -> {
            if (error != null) {
                getLogger().log(Level.SEVERE, "cit2ai storage command failed", error);
                sender.sendMessage("cit2ai could not read storage. Check the console.");
                return;
            }
            if (message != null && !message.isBlank()) {
                sender.sendMessage(message);
            }
        }));
    }

    public boolean requireStorage(CommandSender sender) {
        if (storageReady.get() && memory != null && bindings != null) {
            return true;
        }
        sender.sendMessage("cit2ai storage is still starting. Try again in a moment.");
        return false;
    }

    public boolean storageReady() {
        return storageReady.get();
    }

    public NpcProfile profileFor(NPC npc) {
        NpcBinding binding = bindings == null ? null : bindings.find(npc.getUniqueId()).orElse(null);
        String personalityName = "";
        if (binding != null) {
            personalityName = binding.personality();
        }
        Cit2AiTrait trait = npc.getTraitNullable(Cit2AiTrait.class);
        if ((personalityName == null || personalityName.isBlank()) && trait != null) {
            personalityName = trait.personality();
        }
        Personality personality = personalities.find(personalityName).orElse(null);
        NpcProfile profile = NpcProfile.resolve(
                npc.getUniqueId(),
                npc.getName(),
                binding,
                personality,
                settings.defaultAllowedActions(),
                settings.defaultEmotes()
        );
        DelayMessageSet resolved = DelayMessageResolver.resolve(
                binding == null ? DelayMessageSet.empty() : binding.delayMessages(),
                personality == null ? DelayMessageSet.empty() : personality.delayMessages(),
                settings.delayFeedback().personalityMessages(profile.personalityName()),
                settings.delayFeedback().serverMessages()
        );
        if (promptGuard != null) {
            resolved = promptGuard.sanitizeDelayMessages(resolved, "delay-messages");
        }
        return profile.withDelayMessages(resolved);
    }

    public void warmupIfConfigured() {
        if (settings.delayFeedback().warmupOnApproach() && brain != null) {
            brain.warmupChatModel();
        }
    }

    private void syncTraitsFromBindings() {
        if (bindings == null) {
            return;
        }
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (!npc.hasTrait(Cit2AiTrait.class)) {
                continue;
            }
            Cit2AiTrait trait = npc.getTraitNullable(Cit2AiTrait.class);
            NpcBinding binding = bindings.getOrCreate(npc.getUniqueId(), npc.getName());
            if ((binding.personality() == null || binding.personality().isBlank()) && trait != null) {
                binding.setPersonality(trait.personality());
                saveBinding(binding);
            } else if (trait != null && binding.personality() != null && !binding.personality().isBlank()) {
                trait.setPersonality(binding.personality());
            }
        }
    }

    private void copyDefaultPersonality(String resource) throws IOException {
        Path target = getDataFolder().toPath().resolve(resource);
        if (Files.exists(target)) {
            return;
        }
        Files.createDirectories(target.getParent());
        try (InputStream in = getResource(resource)) {
            if (in != null) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private void attachPersonalityProtection() {
        Path folder = getDataFolder().toPath().resolve("personalities");
        TrustedManifest manifest = new TrustedManifest(folder.resolve(promptGuardSettings.manifestFileName()));
        personalities.attachProtection(promptGuard, manifest, promptGuardSettings, getLogger());
    }

    private void afterPersonalityLoad() {
        if (promptGuardSettings.checkFilePermissions()) {
            FilePermissionAudit.warn(personalities.folder(), getLogger());
        }
        List<String> safeFallbacks = new java.util.ArrayList<>();
        for (String line : settings.fallbackLines()) {
            String cleaned = promptGuard.sanitizePlayerFacing(line, "fallback-lines");
            if (!cleaned.isBlank()) {
                safeFallbacks.add(cleaned);
            }
        }
        if (safeFallbacks.size() != settings.fallbackLines().size()) {
            getLogger().warning("One or more fallback-lines were rewritten by the prompt guard.");
        }
        broadcastPersonalityAlerts();
    }

    public void broadcastPersonalityAlerts() {
        List<String> alerts = personalities.lastReport().alerts();
        pendingPersonalityAlerts.clear();
        pendingPersonalityAlerts.addAll(alerts);
        if (alerts.isEmpty()) {
            return;
        }
        Bukkit.getScheduler().runTask(this, () -> {
            for (org.bukkit.entity.Player player : Bukkit.getOnlinePlayers()) {
                deliverPendingPersonalityAlerts(player);
            }
        });
    }

    public void deliverPendingPersonalityAlerts(org.bukkit.entity.Player player) {
        if (player == null || pendingPersonalityAlerts.isEmpty() || !player.hasPermission("cit2ai.admin.notify")) {
            return;
        }
        for (String alert : pendingPersonalityAlerts) {
            player.sendMessage("[cit2ai] " + alert);
        }
    }

    public List<String> trustPersonas(String nameOrAll) {
        List<String> trusted = personalities.trust(nameOrAll);
        afterPersonalityLoad();
        return trusted;
    }

    public PluginSettings settings() { return settings; }
    public PromptGuardSettings promptGuardSettings() { return promptGuardSettings; }
    public PromptGuard promptGuard() { return promptGuard; }
    public PersonalityLibrary personalities() { return personalities; }
    public NpcBindingStore bindings() { return bindings; }
    public SqlMemoryStore memory() { return memory; }
    public OllamaBrainProvider brain() { return brain; }
    public ConversationRegistry sessions() { return sessions; }
    public ConversationService conversations() { return conversations; }
    public NpcMotionController motion() { return motion; }
    public SafeNpcActionExecutor actions() { return actions; }
    public AvatarSettings avatarSettings() { return avatarSettings; }
    public AvatarService avatar() { return avatar; }
    public AvatarInventoryService inventory() { return inventory; }
    public CompanionSettings companionSettings() { return companionSettings; }
    public CompanionService companions() { return companions; }
    public PluginChunkTickets chunkTickets() { return chunkTickets; }
}
