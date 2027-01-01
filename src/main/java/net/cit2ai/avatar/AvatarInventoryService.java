package net.cit2ai.avatar;

import net.cit2ai.Cit2AiPlugin;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.trait.trait.Equipment;
import net.citizensnpcs.api.trait.trait.Inventory;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class AvatarInventoryService {
    public enum ChatDisposition {
        PASS,
        HANDLED,
        DEFER
    }

    private final Cit2AiPlugin plugin;
    private AvatarInventorySettings settings;
    private AvatarInventoryStore store;
    private ItemStack[] storage = emptyStorage();
    private final Map<String, ItemStack> equipment = new LinkedHashMap<>();
    private boolean loaded;

    public AvatarInventoryService(Cit2AiPlugin plugin, AvatarInventorySettings settings) {
        this.plugin = plugin;
        this.settings = settings == null ? AvatarInventorySettings.defaults() : settings;
        for (String slot : List.of(
                AvatarEquipSlots.HAND, AvatarEquipSlots.OFFHAND, AvatarEquipSlots.HEAD,
                AvatarEquipSlots.CHEST, AvatarEquipSlots.LEGS, AvatarEquipSlots.FEET
        )) {
            equipment.put(slot, null);
        }
    }

    public void attachStore(AvatarInventoryStore store) {
        this.store = store;
    }

    public void reload(AvatarInventorySettings settings) {
        this.settings = settings == null ? AvatarInventorySettings.defaults() : settings;
    }

    public AvatarInventorySettings settings() {
        return settings;
    }

    public void loadNow() {
        if (store == null) {
            loaded = true;
            return;
        }
        try {
            AvatarInventoryCodec.Snapshot snapshot = store.load().orElse(AvatarInventoryCodec.Snapshot.empty());
            applySnapshot(snapshot);
            loaded = true;
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Unable to load avatar inventory: " + ex.getMessage());
            loaded = true;
        }
    }

    public void applyToNpc(NPC npc) {
        if (npc == null || !settings.enabled()) {
            return;
        }
        ensureTraits(npc);
        Inventory inventory = npc.getOrAddTrait(Inventory.class);
        ItemStack[] contents = inventory.getContents();
        if (contents == null || contents.length < AvatarInventoryCapacity.STORAGE_SLOTS) {
            contents = new ItemStack[Math.max(AvatarInventoryCapacity.STORAGE_SLOTS, contents == null ? 0 : contents.length)];
        }
        for (int i = 0; i < AvatarInventoryCapacity.STORAGE_SLOTS; i++) {
            contents[i] = cloneOrNull(storage[i]);
        }
        inventory.setContents(contents);
        Equipment gear = npc.getOrAddTrait(Equipment.class);
        for (Map.Entry<String, ItemStack> entry : equipment.entrySet()) {
            gear.set(citizensSlot(entry.getKey()), cloneOrNull(entry.getValue()));
        }
    }

    public void captureFromNpc(NPC npc) {
        if (npc == null) {
            return;
        }
        if (npc.hasTrait(Inventory.class)) {
            ItemStack[] contents = npc.getOrAddTrait(Inventory.class).getContents();
            if (contents != null) {
                for (int i = 0; i < AvatarInventoryCapacity.STORAGE_SLOTS; i++) {
                    storage[i] = i < contents.length ? cloneOrNull(contents[i]) : null;
                }
            }
        }
        if (npc.hasTrait(Equipment.class)) {
            Equipment gear = npc.getOrAddTrait(Equipment.class);
            for (String slot : equipment.keySet()) {
                equipment.put(slot, cloneOrNull(gear.get(citizensSlot(slot))));
            }
        }
    }

    public void persistSoon() {
        persist(false);
    }

    public void persist(boolean sync) {
        if (store == null || (!sync && !plugin.storageReady())) {
            return;
        }
        AvatarInventoryCodec.Snapshot snapshot = snapshot();
        if (sync) {
            try {
                store.save(snapshot);
            } catch (RuntimeException ex) {
                plugin.getLogger().severe("Failed to save avatar inventory: " + ex.getMessage());
            }
            return;
        }
        plugin.storageRunLogged("save avatar inventory", () -> store.save(snapshot));
    }

    public String giveHeld(Player player, boolean sneaking) {
        if (!settings.enabled()) {
            return "Avatar inventory is disabled.";
        }
        if (player == null || !player.isOnline()) {
            return "Player is not online.";
        }
        if (!canGive(player)) {
            return "You cannot give items to the avatar.";
        }
        if (!inGiveRange(player)) {
            return "You are too far away to give items to the avatar.";
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (isEmpty(held)) {
            return "Hold an item to give it to the avatar.";
        }
        boolean whole = settings.giveWholeStack(sneaking);
        int amount = whole ? held.getAmount() : 1;
        ItemStack offered = held.clone();
        offered.setAmount(amount);
        if (!canAccept(offered)) {
            speak(player, "My inventory is full. I cannot take that.");
            return "Avatar inventory is full.";
        }
        ItemStack leftoverHeld = held.clone();
        leftoverHeld.setAmount(held.getAmount() - amount);
        player.getInventory().setItemInMainHand(leftoverHeld.getAmount() <= 0 ? ItemStack.empty() : leftoverHeld);
        if (!insert(offered)) {
            player.getInventory().setItemInMainHand(held);
            speak(player, "My inventory is full. I cannot take that.");
            return "Avatar inventory is full.";
        }
        applyLive();
        persistSoon();
        String label = label(offered);
        publish("item_received", Map.of(
                "player", player.getName(),
                "item", label,
                "amount", Integer.toString(offered.getAmount())
        ));
        speak(player, "Thank you. I will keep the " + label + ".");
        return "Gave " + offered.getAmount() + " " + label + " to the avatar.";
    }

    public String take(Player player, String query) {
        if (!settings.enabled()) {
            return "Avatar inventory is disabled.";
        }
        if (player == null || !player.isOnline()) {
            return "Player is not online.";
        }
        if (!canTake(player)) {
            return "You cannot take items from the avatar.";
        }
        String wanted = query == null ? "" : query.trim();
        if (wanted.isBlank()) {
            return "Usage: /cit2ai avatar take <item|slot|all>";
        }
        List<ItemStack> returning = new ArrayList<>();
        if (wanted.equalsIgnoreCase("all")) {
            returning.addAll(drainAll());
        } else {
            ItemStack found = removeMatch(wanted);
            if (found != null) {
                returning.add(found);
            }
        }
        if (returning.isEmpty()) {
            return "The avatar is not carrying that.";
        }
        for (ItemStack item : returning) {
            giveToPlayer(player, item);
        }
        applyLive();
        persistSoon();
        String summary = summarize(returning);
        publish("item_returned", Map.of(
                "player", player.getName(),
                "item", summary
        ));
        speak(player, "Here you are.");
        return "Returned " + summary + ".";
    }

    public String describe(Player viewer) {
        if (viewer != null && !canView(viewer)) {
            return "You cannot view the avatar inventory.";
        }
        StringBuilder out = new StringBuilder("Avatar inventory:");
        boolean any = false;
        for (int i = 0; i < storage.length; i++) {
            if (!isEmpty(storage[i])) {
                out.append("\n").append(i).append(": ").append(storage[i].getAmount()).append(" ").append(label(storage[i]));
                any = true;
            }
        }
        for (Map.Entry<String, ItemStack> entry : equipment.entrySet()) {
            if (!isEmpty(entry.getValue())) {
                out.append("\n").append(entry.getKey()).append(": ")
                        .append(entry.getValue().getAmount()).append(" ").append(label(entry.getValue()));
                any = true;
            }
        }
        if (!any) {
            return "Avatar inventory is empty.";
        }
        return out.toString();
    }

    public String openGui(Player player) {
        if (player == null) {
            return describe(null);
        }
        if (!settings.gui()) {
            player.sendMessage(describe(player));
            return describe(player);
        }
        if (!canView(player)) {
            return "You cannot view the avatar inventory.";
        }
        AvatarInventoryHolder holder = new AvatarInventoryHolder();
        org.bukkit.inventory.Inventory gui = Bukkit.createInventory(holder, 54, Component.text("Avatar inventory"));
        holder.attach(gui);
        for (int i = 0; i < AvatarInventoryCapacity.STORAGE_SLOTS; i++) {
            gui.setItem(i, cloneOrNull(storage[i]));
        }
        int index = 45;
        for (String slot : List.of(
                AvatarEquipSlots.HAND, AvatarEquipSlots.OFFHAND, AvatarEquipSlots.HEAD,
                AvatarEquipSlots.CHEST, AvatarEquipSlots.LEGS, AvatarEquipSlots.FEET
        )) {
            gui.setItem(index++, cloneOrNull(equipment.get(slot)));
        }
        player.openInventory(gui);
        return "Opened avatar inventory.";
    }

    public String equip(Player actor, String query, String requestedSlot) {
        if (!settings.enabled()) {
            return "Avatar inventory is disabled.";
        }
        if (actor != null && !canEquip(actor)) {
            return "You cannot change the avatar's equipment.";
        }
        if (query == null || query.isBlank()) {
            return "Usage: /cit2ai avatar equip <item name|slot> [hand|offhand|head|chest|legs|feet]";
        }
        ItemStack item = findAndRemove(query);
        if (item == null) {
            return "The avatar is not carrying that.";
        }
        String slot = AvatarEquipSlots.parse(requestedSlot).orElseGet(() -> autoSlot(item));
        ItemStack previous = equipment.get(slot);
        if (!isEmpty(previous) && !insert(previous)) {
            insert(item);
            return "Avatar inventory is full, so the current " + slot + " item cannot be stored.";
        }
        equipment.put(slot, item);
        applyLive();
        persistSoon();
        publish("equipped", Map.of(
                "item", label(item),
                "slot", slot,
                "player", actor == null ? "" : actor.getName()
        ));
        if (actor != null) {
            speak(actor, "I am wearing the " + label(item) + ".");
        }
        return "Equipped " + label(item) + " on " + slot + ".";
    }

    public String unequip(Player actor, String slotRaw) {
        if (!settings.enabled()) {
            return "Avatar inventory is disabled.";
        }
        if (actor != null && !canEquip(actor)) {
            return "You cannot change the avatar's equipment.";
        }
        String slot = AvatarEquipSlots.parse(slotRaw).orElse("");
        if (slot.isBlank()) {
            return "Usage: /cit2ai avatar unequip <hand|offhand|head|chest|legs|feet>";
        }
        ItemStack worn = equipment.get(slot);
        if (isEmpty(worn)) {
            return "The avatar is not wearing anything on " + slot + ".";
        }
        if (!insert(worn)) {
            return "Avatar inventory is full.";
        }
        equipment.put(slot, null);
        applyLive();
        persistSoon();
        publish("unequipped", Map.of(
                "item", label(worn),
                "slot", slot,
                "player", actor == null ? "" : actor.getName()
        ));
        if (actor != null) {
            speak(actor, "I took off the " + label(worn) + ".");
        }
        return "Unequipped " + slot + ".";
    }

    public ChatDisposition considerChat(Player player, String text, String rawMessage) {
        if (!settings.enabled() || player == null) {
            return ChatDisposition.PASS;
        }
        String safe = text == null ? "" : text;
        AvatarInventoryIntent.Intent intent = AvatarInventoryIntent.parse(safe);
        if (intent.matched()) {
            executeIntent(player, intent);
            return ChatDisposition.HANDLED;
        }
        if (settings.llmIntent() && AvatarInventoryIntent.looksLikeInventoryRequest(safe)
                && plugin.brain() != null && plugin.brain().isReachable()) {
            classifyWithModel(player, safe, rawMessage);
            return ChatDisposition.DEFER;
        }
        return ChatDisposition.PASS;
    }

    public boolean isInventoryView(org.bukkit.inventory.Inventory inventory) {
        return inventory != null && inventory.getHolder() instanceof AvatarInventoryHolder;
    }

    private void classifyWithModel(Player player, String text, String rawMessage) {
        plugin.brain().client().chatPlain(List.of(
                new net.cit2ai.ollama.OllamaClient.ChatMessage("system", AvatarInventoryIntent.modelPrompt("")),
                new net.cit2ai.ollama.OllamaClient.ChatMessage("user", text)
        )).whenComplete((raw, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            Optional<AvatarInventoryIntent.Intent> parsed = error == null
                    ? AvatarInventoryIntent.parseModel(plugin.promptGuard() == null
                    ? raw
                    : plugin.promptGuard().filterOutput(raw == null ? "" : raw))
                    : Optional.empty();
            if (parsed.isPresent() && parsed.get().matched()) {
                executeIntent(player, parsed.get());
                return;
            }
            plugin.avatar().publishAddressedChat(player, text, rawMessage);
        }));
    }

    private void executeIntent(Player player, AvatarInventoryIntent.Intent intent) {
        String result = switch (intent.action()) {
            case INVENTORY -> describe(player);
            case GIVE -> giveHeld(player, player.isSneaking());
            case TAKE -> take(player, intent.item().isBlank() ? "all" : intent.item());
            case EQUIP -> equipFromChat(player, intent);
            case UNEQUIP -> unequip(player, intent.slot().isBlank() ? intent.item() : intent.slot());
            case NONE -> "";
        };
        if (intent.action() == AvatarInventoryIntent.Action.INVENTORY) {
            player.sendMessage(result);
        }
    }

    private String equipFromChat(Player player, AvatarInventoryIntent.Intent intent) {
        if (intent.heldItem()) {
            String given = giveHeld(player, true);
            if (given.contains("full") || given.contains("cannot") || given.contains("Hold")) {
                return given;
            }
        }
        String query = intent.item().isBlank() ? firstStoredOrHeldName() : intent.item();
        String result = equip(player, query, intent.slot());
        if (result.contains("not carrying") && intent.heldItem()) {
            String given = giveHeld(player, true);
            if (!given.contains("Gave")) {
                return given;
            }
            return equip(player, query.isBlank() ? firstStoredOrHeldName() : query, intent.slot());
        }
        return result;
    }

    private String firstStoredOrHeldName() {
        for (ItemStack item : storage) {
            if (!isEmpty(item)) {
                return label(item);
            }
        }
        return "";
    }

    private boolean canGive(Player player) {
        return AvatarInventoryAccess.canGive(
                settings.giveScope(),
                isCompanion(player),
                player.hasPermission("cit2ai.avatar.give"),
                isAdmin(player),
                player.getName(),
                settings.giveList()
        );
    }

    private boolean canTake(Player player) {
        return AvatarInventoryAccess.canTake(
                isCompanion(player),
                player.hasPermission("cit2ai.avatar.take"),
                isAdmin(player)
        );
    }

    private boolean canView(Player player) {
        return AvatarInventoryAccess.canView(
                isCompanion(player),
                player.hasPermission("cit2ai.avatar.inventory"),
                isAdmin(player)
        );
    }

    private boolean canEquip(Player player) {
        return AvatarInventoryAccess.canEquip(
                isCompanion(player),
                player.hasPermission("cit2ai.avatar.equip"),
                isAdmin(player)
        );
    }

    private boolean isAdmin(Player player) {
        return player.isOp() && player.hasPermission("cit2ai.admin.avatar");
    }

    private boolean isCompanion(Player player) {
        return plugin.avatar() != null
                && plugin.avatar().companionActive()
                && player.getName().equalsIgnoreCase(plugin.avatar().companionPlayerName());
    }

    private boolean inGiveRange(Player player) {
        NPC npc = plugin.avatar() == null ? null : plugin.avatar().npc();
        if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
            return false;
        }
        if (player.getWorld() != npc.getEntity().getWorld()) {
            return false;
        }
        Location origin = npc.getEntity().getLocation();
        return player.getLocation().distance(origin) <= settings.giveRange();
    }

    private boolean canAccept(ItemStack incoming) {
        return AvatarInventoryCapacity.canAccept(capacityView(), capacitySlot(incoming));
    }

    private boolean insert(ItemStack incoming) {
        if (isEmpty(incoming) || !canAccept(incoming)) {
            return false;
        }
        ItemStack remaining = incoming.clone();
        for (int i = 0; i < storage.length && remaining.getAmount() > 0; i++) {
            ItemStack slot = storage[i];
            if (!isEmpty(slot) && slot.isSimilar(remaining) && slot.getAmount() < slot.getMaxStackSize()) {
                int moved = Math.min(slot.getMaxStackSize() - slot.getAmount(), remaining.getAmount());
                slot.setAmount(slot.getAmount() + moved);
                remaining.setAmount(remaining.getAmount() - moved);
            }
        }
        for (int i = 0; i < storage.length && remaining.getAmount() > 0; i++) {
            if (isEmpty(storage[i])) {
                int moved = Math.min(remaining.getMaxStackSize(), remaining.getAmount());
                ItemStack placed = remaining.clone();
                placed.setAmount(moved);
                storage[i] = placed;
                remaining.setAmount(remaining.getAmount() - moved);
            }
        }
        return remaining.getAmount() <= 0;
    }

    private ItemStack findAndRemove(String query) {
        Integer slot = parseSlot(query);
        if (slot != null) {
            ItemStack item = storage[slot];
            storage[slot] = null;
            return cloneOrNull(item);
        }
        for (int i = 0; i < storage.length; i++) {
            if (matches(storage[i], query)) {
                ItemStack item = storage[i];
                storage[i] = null;
                return item;
            }
        }
        for (Map.Entry<String, ItemStack> entry : equipment.entrySet()) {
            if (matches(entry.getValue(), query) || entry.getKey().equalsIgnoreCase(query)) {
                ItemStack item = entry.getValue();
                equipment.put(entry.getKey(), null);
                return item;
            }
        }
        return null;
    }

    private ItemStack removeMatch(String query) {
        return findAndRemove(query);
    }

    private List<ItemStack> drainAll() {
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < storage.length; i++) {
            if (!isEmpty(storage[i])) {
                items.add(storage[i]);
                storage[i] = null;
            }
        }
        for (String slot : List.copyOf(equipment.keySet())) {
            ItemStack worn = equipment.get(slot);
            if (!isEmpty(worn)) {
                items.add(worn);
                equipment.put(slot, null);
            }
        }
        return items;
    }

    private void giveToPlayer(Player player, ItemStack item) {
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(item);
        Location dropAt = player.getLocation();
        for (ItemStack extra : leftover.values()) {
            player.getWorld().dropItemNaturally(dropAt, extra);
        }
    }

    private void applyLive() {
        NPC npc = plugin.avatar() == null ? null : plugin.avatar().npc();
        if (npc != null && npc.isSpawned()) {
            applyToNpc(npc);
        }
    }

    private void applySnapshot(AvatarInventoryCodec.Snapshot snapshot) {
        storage = emptyStorage();
        for (String slot : List.copyOf(equipment.keySet())) {
            equipment.put(slot, null);
        }
        if (snapshot == null) {
            return;
        }
        for (AvatarInventoryCodec.StoredItem item : snapshot.storage()) {
            ItemStack stack = decodeItem(item.payload());
            if (!isEmpty(stack) && item.slot() >= 0 && item.slot() < storage.length) {
                storage[item.slot()] = stack;
            }
        }
        for (Map.Entry<String, byte[]> entry : snapshot.equipment().entrySet()) {
            equipment.put(entry.getKey(), decodeItem(entry.getValue()));
        }
    }

    private AvatarInventoryCodec.Snapshot snapshot() {
        List<AvatarInventoryCodec.StoredItem> items = new ArrayList<>();
        for (int i = 0; i < storage.length; i++) {
            if (!isEmpty(storage[i])) {
                items.add(new AvatarInventoryCodec.StoredItem(i, "", storage[i].serializeAsBytes()));
            }
        }
        Map<String, byte[]> worn = new LinkedHashMap<>();
        for (Map.Entry<String, ItemStack> entry : equipment.entrySet()) {
            if (!isEmpty(entry.getValue())) {
                worn.put(entry.getKey(), entry.getValue().serializeAsBytes());
            }
        }
        return new AvatarInventoryCodec.Snapshot(items, worn);
    }

    private List<AvatarInventoryCapacity.Slot> capacityView() {
        List<AvatarInventoryCapacity.Slot> slots = AvatarInventoryCapacity.emptyStorage();
        for (int i = 0; i < storage.length; i++) {
            ItemStack item = storage[i];
            if (!isEmpty(item)) {
                slots.set(i, capacitySlot(item));
            }
        }
        return slots;
    }

    private static AvatarInventoryCapacity.Slot capacitySlot(ItemStack item) {
        if (isEmpty(item)) {
            return new AvatarInventoryCapacity.Slot("", 0, 64);
        }
        return new AvatarInventoryCapacity.Slot(itemKey(item), item.getAmount(), item.getMaxStackSize());
    }

    private static String itemKey(ItemStack item) {
        ItemStack copy = item.clone();
        copy.setAmount(1);
        return copy.getType().name() + ":" + java.util.Arrays.hashCode(copy.serializeAsBytes());
    }

    private static ItemStack decodeItem(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return null;
        }
        try {
            return ItemStack.deserializeBytes(payload);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private void ensureTraits(NPC npc) {
        npc.getOrAddTrait(Inventory.class);
        npc.getOrAddTrait(Equipment.class);
        npc.data().setPersistent(NPC.Metadata.DROPS_ITEMS, false);
        npc.data().setPersistent(NPC.Metadata.PICKUP_ITEMS, false);
    }

    private void speak(Player player, String message) {
        if (plugin.avatar() == null) {
            return;
        }
        String name = plugin.avatar().npc() == null ? plugin.avatarSettings().defaultName() : plugin.avatar().npc().getName();
        String line = name + ": " + message;
        if (player != null && player.isOnline()) {
            player.sendMessage(line);
        }
    }

    private void publish(String type, Map<String, String> data) {
        if (plugin.avatar() != null) {
            plugin.avatar().events().publish(type, data);
        }
    }

    private static boolean matches(ItemStack item, String query) {
        if (isEmpty(item) || query == null || query.isBlank()) {
            return false;
        }
        String needle = query.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        String material = item.getType().name().toLowerCase(Locale.ROOT);
        if (material.equals(needle) || material.contains(needle) || needle.contains(material)) {
            return true;
        }
        String label = label(item).toLowerCase(Locale.ROOT).replace(' ', '_');
        return label.contains(needle) || needle.contains(label);
    }

    private static String label(ItemStack item) {
        if (isEmpty(item)) {
            return "item";
        }
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName() && meta.displayName() != null) {
            String custom = PlainTextComponentSerializer.plainText().serialize(meta.displayName());
            if (!custom.isBlank()) {
                return custom;
            }
        }
        return item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String summarize(List<ItemStack> items) {
        List<String> parts = new ArrayList<>();
        for (ItemStack item : items) {
            parts.add(item.getAmount() + " " + label(item));
        }
        return String.join(", ", parts);
    }

    private static Integer parseSlot(String query) {
        try {
            int slot = Integer.parseInt(query.trim());
            if (slot >= 0 && slot < AvatarInventoryCapacity.STORAGE_SLOTS) {
                return slot;
            }
        } catch (NumberFormatException ignored) {
        }
        return null;
    }

    private static String autoSlot(ItemStack item) {
        if (isEmpty(item)) {
            return AvatarEquipSlots.HAND;
        }
        Material material = item.getType();
        try {
            org.bukkit.inventory.EquipmentSlot slot = material.getEquipmentSlot();
            if (slot != null && slot.isArmor()) {
                return switch (slot) {
                    case HEAD -> AvatarEquipSlots.HEAD;
                    case CHEST -> AvatarEquipSlots.CHEST;
                    case LEGS -> AvatarEquipSlots.LEGS;
                    case FEET -> AvatarEquipSlots.FEET;
                    default -> AvatarEquipSlots.autoSlot(material.name());
                };
            }
        } catch (RuntimeException ignored) {
        }
        return AvatarEquipSlots.autoSlot(material.name());
    }

    private static Equipment.EquipmentSlot citizensSlot(String slot) {
        return Equipment.EquipmentSlot.valueOf(AvatarEquipSlots.citizensSlot(slot));
    }

    private static ItemStack[] emptyStorage() {
        return new ItemStack[AvatarInventoryCapacity.STORAGE_SLOTS];
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.getType().isAir() || item.getAmount() <= 0;
    }

    private static ItemStack cloneOrNull(ItemStack item) {
        return isEmpty(item) ? null : item.clone();
    }

    public boolean loaded() {
        return loaded;
    }
}
