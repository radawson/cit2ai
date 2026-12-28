package net.cit2ai;

import net.cit2ai.action.SafeNpcActionExecutor;
import net.cit2ai.api.AiBrainProvider;
import net.cit2ai.api.MemoryStore;
import net.cit2ai.api.NpcActionExecutor;
import net.cit2ai.citizens.Cit2AiTrait;
import net.cit2ai.citizens.NpcMotionController;
import net.cit2ai.command.Cit2AiCommand;
import net.cit2ai.command.TalkCommand;
import net.cit2ai.config.PluginSettings;
import net.cit2ai.conversation.ConversationRegistry;
import net.cit2ai.conversation.ConversationService;
import net.cit2ai.listener.ConversationChatListener;
import net.cit2ai.listener.PlayerSessionListener;
import net.cit2ai.memory.MemorySummarizer;
import net.cit2ai.memory.SqliteMemoryStore;
import net.cit2ai.ollama.OllamaBrainProvider;
import net.cit2ai.personality.NpcBinding;
import net.cit2ai.personality.NpcBindingStore;
import net.cit2ai.personality.NpcProfile;
import net.cit2ai.personality.Personality;
import net.cit2ai.personality.PersonalityLibrary;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.trait.TraitInfo;
import org.bukkit.Bukkit;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;

public final class Cit2AiPlugin extends JavaPlugin {
    private PluginSettings settings;
    private PersonalityLibrary personalities;
    private NpcBindingStore bindings;
    private SqliteMemoryStore memory;
    private OllamaBrainProvider brain;
    private ConversationRegistry sessions;
    private ConversationService conversations;
    private NpcMotionController motion;
    private SafeNpcActionExecutor actions;
    private MemorySummarizer summarizer;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.settings = PluginSettings.from(getConfig());
        Path data = getDataFolder().toPath();
        try {
            Files.createDirectories(data.resolve("personalities"));
            Files.createDirectories(data.resolve("npcs"));
            copyDefaultPersonality("personalities/blacksmith.txt");
            copyDefaultPersonality("personalities/tavernkeeper.md");
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to prepare cit2ai data folders", ex);
        }

        this.personalities = new PersonalityLibrary(data.resolve("personalities"));
        this.personalities.reload();
        this.bindings = new NpcBindingStore(data.resolve("npcs"));
        this.bindings.reload();
        this.memory = new SqliteMemoryStore(data.resolve(settings.databaseFile()));
        this.brain = new OllamaBrainProvider(settings);
        this.sessions = new ConversationRegistry(Clock.systemUTC(), Duration.ofSeconds(settings.conversationTimeoutSeconds()));
        this.motion = new NpcMotionController(settings);
        this.actions = new SafeNpcActionExecutor(this);
        this.conversations = new ConversationService(this);
        this.summarizer = new MemorySummarizer(memory, brain, settings, getLogger());

        Bukkit.getServicesManager().register(AiBrainProvider.class, brain, this, ServicePriority.Normal);
        Bukkit.getServicesManager().register(MemoryStore.class, memory, this, ServicePriority.Normal);
        Bukkit.getServicesManager().register(NpcActionExecutor.class, actions, this, ServicePriority.Normal);

        if (CitizensAPI.hasImplementation()) {
            CitizensAPI.getTraitFactory().registerTrait(TraitInfo.create(Cit2AiTrait.class).withName("cit2ai"));
        } else {
            getLogger().severe("Citizens is not available. cit2ai cannot start.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        Cit2AiCommand cit2aiCommand = new Cit2AiCommand(this);
        getCommand("cit2ai").setExecutor(cit2aiCommand);
        getCommand("cit2ai").setTabCompleter(cit2aiCommand);
        getCommand("talk").setExecutor(new TalkCommand(this));

        Bukkit.getPluginManager().registerEvents(new ConversationChatListener(this), this);
        Bukkit.getPluginManager().registerEvents(new PlayerSessionListener(this), this);

        Bukkit.getScheduler().runTaskTimer(this, () -> conversations.tick(), 20L, 20L);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> brain.refreshReachable(), 20L, 20L * 30);
        Bukkit.getScheduler().runTaskTimerAsynchronously(
                this,
                () -> summarizer.tick(),
                20L * settings.summarizeIntervalSeconds(),
                20L * settings.summarizeIntervalSeconds()
        );

        getLogger().info("cit2ai enabled with chat model " + settings.chatModel()
                + " against " + settings.ollamaBaseUrl());
    }

    @Override
    public void onDisable() {
        if (conversations != null && sessions != null) {
            sessions.activeSessions().forEach(session -> conversations.endSession(session.playerId(), false));
        }
        Bukkit.getServicesManager().unregisterAll(this);
        if (brain != null) {
            brain.close();
        }
        if (memory != null) {
            memory.close();
        }
    }

    public void reloadPlugin() {
        reloadConfig();
        this.settings = PluginSettings.from(getConfig());
        personalities.reload();
        bindings.reload();
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (!npc.hasTrait(Cit2AiTrait.class)) {
                continue;
            }
            Cit2AiTrait trait = npc.getTraitNullable(Cit2AiTrait.class);
            NpcBinding binding = bindings.getOrCreate(npc.getUniqueId(), npc.getName());
            if ((binding.personality() == null || binding.personality().isBlank()) && trait != null) {
                binding.setPersonality(trait.personality());
                bindings.save(binding);
            } else if (trait != null && binding.personality() != null && !binding.personality().isBlank()) {
                trait.setPersonality(binding.personality());
            }
        }
    }

    public NpcProfile profileFor(NPC npc) {
        NpcBinding binding = bindings.find(npc.getUniqueId()).orElse(null);
        String personalityName = "";
        if (binding != null) {
            personalityName = binding.personality();
        }
        Cit2AiTrait trait = npc.getTraitNullable(Cit2AiTrait.class);
        if ((personalityName == null || personalityName.isBlank()) && trait != null) {
            personalityName = trait.personality();
        }
        Personality personality = personalities.find(personalityName).orElse(null);
        return NpcProfile.resolve(
                npc.getUniqueId(),
                npc.getName(),
                binding,
                personality,
                settings.defaultAllowedActions(),
                settings.defaultEmotes()
        );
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

    public PluginSettings settings() { return settings; }
    public PersonalityLibrary personalities() { return personalities; }
    public NpcBindingStore bindings() { return bindings; }
    public SqliteMemoryStore memory() { return memory; }
    public OllamaBrainProvider brain() { return brain; }
    public ConversationRegistry sessions() { return sessions; }
    public ConversationService conversations() { return conversations; }
    public NpcMotionController motion() { return motion; }
    public SafeNpcActionExecutor actions() { return actions; }
}
