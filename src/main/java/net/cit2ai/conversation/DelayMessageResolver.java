package net.cit2ai.conversation;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Resolves delay lines from NPC, personality, and server levels, then fills
 * placeholders. Each list is chosen independently so an NPC can override only
 * the considering line and still inherit the rest.
 */
public final class DelayMessageResolver {
    private DelayMessageResolver() {
    }

    public static DelayMessageSet resolve(
            DelayMessageSet npc,
            DelayMessageSet personalityFile,
            DelayMessageSet personalityConfig,
            DelayMessageSet server
    ) {
        DelayMessageSet npcLevel = npc == null ? DelayMessageSet.empty() : npc;
        DelayMessageSet fileLevel = personalityFile == null ? DelayMessageSet.empty() : personalityFile;
        DelayMessageSet configLevel = personalityConfig == null ? DelayMessageSet.empty() : personalityConfig;
        DelayMessageSet serverLevel = server == null ? DelayMessageSet.empty() : server;
        return new DelayMessageSet(
                firstNonEmpty(npcLevel.considering(), fileLevel.considering(), configLevel.considering(), serverLevel.considering()),
                firstNonEmpty(npcLevel.thinking(), fileLevel.thinking(), configLevel.thinking(), serverLevel.thinking()),
                firstNonEmpty(npcLevel.fallback(), fileLevel.fallback(), configLevel.fallback(), serverLevel.fallback())
        );
    }

    public static String pick(List<String> messages, String previous) {
        if (messages == null || messages.isEmpty()) {
            return "";
        }
        if (messages.size() == 1) {
            return messages.getFirst();
        }
        int index = ThreadLocalRandom.current().nextInt(messages.size());
        String chosen = messages.get(index);
        if (previous != null && previous.equals(chosen)) {
            chosen = messages.get((index + 1) % messages.size());
        }
        return chosen;
    }

    public static String render(String template, String npcName, String playerName) {
        if (template == null) {
            return "";
        }
        String name = npcName == null ? "" : npcName;
        String player = playerName == null ? "" : playerName;
        return template
                .replace("{name}", name)
                .replace("{npc}", name)
                .replace("{player}", player);
    }

    @SafeVarargs
    private static List<String> firstNonEmpty(List<String>... levels) {
        for (List<String> level : levels) {
            if (level != null && !level.isEmpty()) {
                return level;
            }
        }
        return List.of();
    }
}
