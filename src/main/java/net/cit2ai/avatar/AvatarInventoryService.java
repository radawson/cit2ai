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
import java.util.concurrent.atomic.AtomicLong;

public final class AvatarInventoryService {
    public enum ChatDisposition {
        PASS,
        HANDLED,
        DEFER
    }

    private final Cit2AiPlugin plugin;
    private final InventoryHost host;
    private final Object lock = new Object();
    private final Object persistLock = new Object();
    private final AtomicLong persistSeq = new AtomicLong();
    private AvatarInventorySettings settings;
    private InventoryBlobStore store;
    private ItemStack[] storage = emptyStorage();
    private final Map<String, ItemStack> equipment = new LinkedHashMap<>();
    private AvatarInventoryCodec.Snapshot pending;
    private boolean loaded;
    private boolean loadFailed;
    private boolean applied;
    private String lastGivenLabel = "";

    public AvatarInventoryService(Cit2AiPlugin plugin, AvatarInventorySettings settings) {
        this(plugin, settings, new AvatarInventoryHost(plugin));
    }

    public AvatarInventoryService(Cit2AiPlugin plugin, AvatarInventorySettings settings, InventoryHost host) {
        this.plugin = plugin;
        this.host = host == null ? new AvatarInventoryHost(plugin) : host;
        this.settings = settings == null ? AvatarInventorySettings.defaults() : settings;
        for (String slot : List.of(
                AvatarEquipSlots.HAND, AvatarEquipSlots.OFFHAND, AvatarEquipSlots.HEAD,
                AvatarEquipSlots.CHEST, AvatarEquipSlots.LEGS, AvatarEquipSlots.FEET
        )) {
            equipment.put(slot, null);
        }
    }

    public void attachStore(InventoryBlobStore store) {
        this.store = store;
    }

    public void reload(AvatarInventorySettings settings) {
        this.settings = settings == null ? AvatarInventorySettings.defaults() : settings;
    }

    public AvatarInventorySettings settings() {
        return settings;
    }

    public void loadNow() {
        synchronized (lock) {
            if (store == null) {
                loaded = true;
                loadFailed = false;
                pending = null;
                return;
            }
            try {
                pending = store.load().orElse(AvatarInventoryCodec.Snapshot.empty());
                loadFailed = false;
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Unable to load " + host.noun() + " inventory: " + ex.getMessage());
                pending = null;
                loadFailed = true;
                loaded = false;
            }
        }
    }

    public void loadAsync() {
        if (store == null) {
            loadNow();
            applyLoaded();
            return;
        }
        plugin.storageCall(() -> store.load().orElse(AvatarInventoryCodec.Snapshot.empty()))
                .whenComplete((snapshot, error) -> org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> {
                    synchronized (lock) {
                        if (error != null) {
                            plugin.getLogger().warning("Unable to load " + host.noun() + " inventory: " + error.getMessage());
                            pending = null;
                            loadFailed = true;
                            loaded = false;
                        } else {
                            pending = snapshot;
                            loadFailed = false;
                        }
                    }
                    applyLoaded();
                }));
    }

    public void applyLoaded() {
        synchronized (lock) {
            if (loaded || loadFailed) {
                return;
            }
            if (pending != null) {
                applySnapshot(pending);
                pending = null;
            }
            loaded = true;
        }
        applyLive();
    }

    public void applyToNpc(NPC npc) {
        synchronized (lock) {
            if (npc == null || !settings.enabled() || !loaded || loadFailed) {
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
            // Citizens copies HAND into player inventory slot 0. When nothing is
            // equipped in the hand, put storage slot 0 back after that mirror write.
            if (isEmpty(equipment.get(AvatarEquipSlots.HAND))) {
                inventory.setItem(0, cloneOrNull(storage[0]));
            }
            applied = true;
        }
    }

    public void captureFromNpc(NPC npc) {
        synchronized (lock) {
            if (npc == null || !applied) {
                return;
            }
            ItemStack previousSlotZero = cloneOrNull(storage[0]);
            ItemStack previousHand = cloneOrNull(equipment.get(AvatarEquipSlots.HAND));
            ItemStack[] contents = null;
            if (npc.hasTrait(Inventory.class)) {
                contents = npc.getOrAddTrait(Inventory.class).getContents();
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
            ItemStack capturedHand = equipment.get(AvatarEquipSlots.HAND);
            ItemStack capturedZero = contents != null && contents.length > 0 ? contents[0] : null;
            if (!isEmpty(capturedHand) && similar(capturedZero, capturedHand)) {
                storage[0] = previousSlotZero;
                if (isEmpty(previousHand)) {
                    equipment.put(AvatarEquipSlots.HAND, null);
                }
            }
            applied = false;
        }
    }

    public void persistSoon() {
        persist(false);
    }

    public void persist(boolean sync) {
        if (store == null || (!sync && !plugin.storageReady())) {
            return;
        }
        AvatarInventoryCodec.Snapshot snapshot;
        long seq;
        synchronized (lock) {
            if (!loaded || loadFailed) {
                return;
            }
            snapshot = snapshot();
            seq = persistSeq.incrementAndGet();
        }
        if (sync) {
            synchronized (persistLock) {
                try {
                    store.save(snapshot);
                } catch (RuntimeException ex) {
                    plugin.getLogger().severe("Failed to save " + host.noun() + " inventory: " + ex.getMessage());
                }
            }
            return;
        }
        plugin.storageRunLogged("save " + host.noun() + " inventory", () -> writeIfCurrent(snapshot, seq));
    }

    public String giveHeld(Player player, boolean sneaking) {
        synchronized (lock) {
            String blocked = notReady();
            if (blocked != null) {
                return blocked;
            }
            if (!settings.enabled()) {
                return nounTitle() + " inventory is disabled.";
            }
            if (player == null || !player.isOnline()) {
                return "Player is not online.";
            }
            if (!canGive(player)) {
                return "You cannot give items to the " + host.noun() + ".";
            }
            if (!inGiveRange(player)) {
                return "You are too far away to give items to the " + host.noun() + ".";
            }
            ItemStack held = player.getInventory().getItemInMainHand();
            if (isEmpty(held)) {
                return "Hold an item to give it to the " + host.noun() + ".";
            }
            boolean whole = settings.giveWholeStack(sneaking);
            int amount = whole ? held.getAmount() : 1;
            ItemStack offered = held.clone();
            offered.setAmount(amount);
            if (!canAccept(offered)) {
                speak(player, "My inventory is full. I cannot take that.");
                return nounTitle() + " inventory is full.";
            }
            ItemStack leftoverHeld = held.clone();
            leftoverHeld.setAmount(held.getAmount() - amount);
            player.getInventory().setItemInMainHand(leftoverHeld.getAmount() <= 0 ? ItemStack.empty() : leftoverHeld);
            if (!insert(offered)) {
                player.getInventory().setItemInMainHand(held);
                speak(player, "My inventory is full. I cannot take that.");
                return nounTitle() + " inventory is full.";
            }
            lastGivenLabel = label(offered);
            applyLiveUnlocked();
            persistSoonUnlocked();
            String givenLabel = lastGivenLabel;
            publish("item_received", Map.of(
                    "player", player.getName(),
                    "item", givenLabel,
                    "amount", Integer.toString(offered.getAmount())
            ));
            speak(player, "Thank you. I will keep the " + givenLabel + ".");
            return "Gave " + offered.getAmount() + " " + givenLabel + " to the " + host.noun() + ".";
        }
    }

    public String take(Player player, String query) {
        synchronized (lock) {
            String blocked = notReady();
            if (blocked != null) {
                return blocked;
            }
            if (!settings.enabled()) {
                return nounTitle() + " inventory is disabled.";
            }
            if (player == null || !player.isOnline()) {
                return "Player is not online.";
            }
            if (!canTake(player)) {
                return "You cannot take items from the " + host.noun() + ".";
            }
            String wanted = query == null ? "" : query.trim();
            if (wanted.isBlank()) {
                return "Usage: /cit2ai " + host.noun() + " take <item|slot|all>";
            }
            List<ItemStack> returning = new ArrayList<>();
            if (wanted.equalsIgnoreCase("all")) {
                returning.addAll(drainAll());
            } else {
                Lookup found = lookup(wanted, true);
                if (found.ambiguous) {
                    return "More than one item matches that. Use a slot number.";
                }
                if (found.item != null) {
                    returning.add(found.item);
                }
            }
            if (returning.isEmpty()) {
                return "The " + host.noun() + " is not carrying that.";
            }
            for (ItemStack item : returning) {
                giveToPlayer(player, item);
            }
            applyLiveUnlocked();
            persistSoonUnlocked();
            String summary = summarize(returning);
            publish("item_returned", Map.of(
                    "player", player.getName(),
                    "item", summary
            ));
            speak(player, "Here you are.");
            return "Returned " + summary + ".";
        }
    }

    public String describe(Player viewer) {
        synchronized (lock) {
            String blocked = notReady();
            if (blocked != null) {
                return blocked;
            }
            if (viewer != null && !canView(viewer)) {
                return "You cannot view the " + host.noun() + " inventory.";
            }
            StringBuilder out = new StringBuilder(nounTitle() + " inventory:");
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
                return nounTitle() + " inventory is empty.";
            }
            return out.toString();
        }
    }

    public String openGui(Player player) {
        if (player == null) {
            return describe(null);
        }
        synchronized (lock) {
            String blocked = notReady();
            if (blocked != null) {
                return blocked;
            }
            if (!settings.gui()) {
                String listing = describeUnlocked(player);
                player.sendMessage(listing);
                return listing;
            }
            if (!canView(player)) {
                return "You cannot view the " + host.noun() + " inventory.";
            }
            AvatarInventoryHolder holder = new AvatarInventoryHolder();
            org.bukkit.inventory.Inventory gui = Bukkit.createInventory(holder, 54, Component.text(nounTitle() + " inventory"));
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
            return "Opened " + host.noun() + " inventory.";
        }
    }

    public String equip(Player actor, String query, String requestedSlot) {
        synchronized (lock) {
            String blocked = notReady();
            if (blocked != null) {
                return blocked;
            }
            if (!settings.enabled()) {
                return nounTitle() + " inventory is disabled.";
            }
            if (actor != null && !canEquip(actor)) {
                return "You cannot change the " + host.noun() + "'s equipment.";
            }
            if (query == null || query.isBlank()) {
                return "Usage: /cit2ai " + host.noun() + " equip <item name|slot> [hand|offhand|head|chest|legs|feet]";
            }
            Lookup found = lookup(query, true);
            if (found.ambiguous) {
                return "More than one item matches that. Use a slot number.";
            }
            ItemStack item = found.item;
            if (item == null) {
                return "The " + host.noun() + " is not carrying that.";
            }
            String slot = AvatarEquipSlots.parse(requestedSlot).orElseGet(() -> autoSlot(item));
            ItemStack previous = equipment.get(slot);
            if (!isEmpty(previous) && !insert(previous)) {
                restore(found);
                return nounTitle() + " inventory is full, so the current " + slot + " item cannot be stored.";
            }
            equipment.put(slot, item);
            applyLiveUnlocked();
            persistSoonUnlocked();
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
    }

    public String unequip(Player actor, String slotRaw) {
        synchronized (lock) {
            String blocked = notReady();
            if (blocked != null) {
                return blocked;
            }
            if (!settings.enabled()) {
                return nounTitle() + " inventory is disabled.";
            }
            if (actor != null && !canEquip(actor)) {
                return "You cannot change the " + host.noun() + "'s equipment.";
            }
            String slot = AvatarEquipSlots.parse(slotRaw).orElse("");
            if (slot.isBlank()) {
                return "Usage: /cit2ai " + host.noun() + " unequip <hand|offhand|head|chest|legs|feet>";
            }
            ItemStack worn = equipment.get(slot);
            if (isEmpty(worn)) {
                return "The " + host.noun() + " is not wearing anything on " + slot + ".";
            }
            if (!insert(worn)) {
                return nounTitle() + " inventory is full.";
            }
            equipment.put(slot, null);
            applyLiveUnlocked();
            persistSoonUnlocked();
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
    }

    public ChatDisposition considerChat(Player player, String text, String rawMessage) {
        if (!settings.enabled() || player == null) {
            return ChatDisposition.PASS;
        }
        String safe = text == null ? "" : text;
        AvatarInventoryIntent.Intent intent = AvatarInventoryIntent.parse(safe);
        if (intent.matched()) {
            if (!loaded()) {
                player.sendMessage(notReadyMessage());
                return ChatDisposition.HANDLED;
            }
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
            host.onUnhandledChat(player, text, rawMessage);
        }));
    }

    private void executeIntent(Player player, AvatarInventoryIntent.Intent intent) {
        String result = switch (intent.action()) {
            case INVENTORY -> describe(player);
            case GIVE -> giveHeld(player, player.isSneaking());
            case TAKE -> take(player, intent.item().isBlank() ? intent.slot() : intent.item());
            case EQUIP -> equipFromChat(player, intent);
            case UNEQUIP -> unequip(player, intent.slot().isBlank() ? intent.item() : intent.slot());
            case NONE -> "";
        };
        if (result != null && !result.isBlank()) {
            player.sendMessage(result);
        }
    }

    private String equipFromChat(Player player, AvatarInventoryIntent.Intent intent) {
        String query = intent.item();
        if (intent.heldItem() && !canEquip(player)) {
            return "You cannot change the " + host.noun() + "'s equipment.";
        }
        if (intent.heldItem()) {
            String given = giveHeld(player, player.isSneaking());
            if (!given.startsWith("Gave ")) {
                return given;
            }
            if (query == null || query.isBlank() || query.equals("this")) {
                query = lastGivenLabel;
            }
        }
        if (query == null || query.isBlank()) {
            return "Tell me which item to equip.";
        }
        return equip(player, query, intent.slot());
    }

    private boolean canGive(Player player) {
        return AvatarInventoryAccess.canGive(
                settings.giveScope(),
                isCompanion(player),
                player.hasPermission(givePermission()),
                isAdmin(player),
                player.getName(),
                settings.giveList()
        );
    }

    private boolean canTake(Player player) {
        return AvatarInventoryAccess.canTake(
                isCompanion(player),
                player.hasPermission(takePermission()),
                isAdmin(player)
        );
    }

    private boolean canView(Player player) {
        return AvatarInventoryAccess.canView(
                isCompanion(player),
                player.hasPermission(viewPermission()),
                isAdmin(player)
        );
    }

    private boolean canEquip(Player player) {
        return AvatarInventoryAccess.canEquip(
                isCompanion(player),
                player.hasPermission(equipPermission()),
                isAdmin(player)
        );
    }

    private boolean isAdmin(Player player) {
        if ("companion".equals(host.noun())) {
            return player.hasPermission("cit2ai.companion.admin") || player.hasPermission("cit2ai.admin");
        }
        return player.isOp() && player.hasPermission("cit2ai.admin.avatar");
    }

    private boolean isCompanion(Player player) {
        return host.privilegedHolder(player);
    }

    private String givePermission() {
        return "companion".equals(host.noun()) ? "cit2ai.companion.use" : "cit2ai.avatar.give";
    }

    private String takePermission() {
        return "companion".equals(host.noun()) ? "cit2ai.companion.take" : "cit2ai.avatar.take";
    }

    private String viewPermission() {
        return "companion".equals(host.noun()) ? "cit2ai.companion.use" : "cit2ai.avatar.inventory";
    }

    private String equipPermission() {
        return "companion".equals(host.noun()) ? "cit2ai.companion.use" : "cit2ai.avatar.equip";
    }

    private String nounTitle() {
        String noun = host.noun();
        if (noun == null || noun.isBlank()) {
            return "Avatar";
        }
        return Character.toUpperCase(noun.charAt(0)) + noun.substring(1);
    }

    private boolean inGiveRange(Player player) {
        NPC npc = host.npc();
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

    private Lookup lookup(String query, boolean remove) {
        Integer slot = parseSlot(query);
        if (slot != null) {
            ItemStack item = storage[slot];
            if (isEmpty(item)) {
                return Lookup.missing();
            }
            if (remove) {
                storage[slot] = null;
            }
            return Lookup.found(item, slot, null);
        }
        int best = AvatarItemQuery.NONE;
        int count = 0;
        int bestIndex = -1;
        String bestEquip = null;
        for (int i = 0; i < storage.length; i++) {
            int rank = rankOf(storage[i], query);
            if (rank == AvatarItemQuery.NONE) {
                continue;
            }
            if (rank > best) {
                best = rank;
                count = 1;
                bestIndex = i;
                bestEquip = null;
            } else if (rank == best) {
                count++;
            }
        }
        for (Map.Entry<String, ItemStack> entry : equipment.entrySet()) {
            int rank = rankOf(entry.getValue(), query);
            if (entry.getKey().equalsIgnoreCase(query)) {
                rank = Math.max(rank, AvatarItemQuery.EXACT);
            }
            if (rank == AvatarItemQuery.NONE) {
                continue;
            }
            if (rank > best) {
                best = rank;
                count = 1;
                bestIndex = -1;
                bestEquip = entry.getKey();
            } else if (rank == best) {
                count++;
                if (bestIndex < 0 && bestEquip == null) {
                    bestEquip = entry.getKey();
                }
            }
        }
        if (count > 1) {
            return Lookup.ambiguous();
        }
        if (bestIndex >= 0) {
            ItemStack item = storage[bestIndex];
            if (remove) {
                storage[bestIndex] = null;
            }
            return Lookup.found(item, bestIndex, null);
        }
        if (bestEquip != null) {
            ItemStack item = equipment.get(bestEquip);
            if (remove) {
                equipment.put(bestEquip, null);
            }
            return Lookup.found(item, -1, bestEquip);
        }
        return Lookup.missing();
    }

    private void restore(Lookup found) {
        if (found == null || isEmpty(found.item)) {
            return;
        }
        if (found.storageSlot >= 0) {
            storage[found.storageSlot] = found.item;
            return;
        }
        if (found.equipSlot != null) {
            equipment.put(found.equipSlot, found.item);
        }
    }

    private static boolean similar(ItemStack left, ItemStack right) {
        if (isEmpty(left) || isEmpty(right)) {
            return false;
        }
        return left.isSimilar(right) && left.getAmount() == right.getAmount();
    }

    private static int rankOf(ItemStack item, String query) {
        if (isEmpty(item)) {
            return AvatarItemQuery.NONE;
        }
        return AvatarItemQuery.rank(item.getType().name(), label(item), query);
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
        synchronized (lock) {
            applyLiveUnlocked();
        }
    }

    private void applyLiveUnlocked() {
        NPC npc = host.npc();
        if (npc != null && npc.isSpawned()) {
            applyToNpc(npc);
        }
    }

    private void persistSoonUnlocked() {
        persistSoon();
    }

    private void writeIfCurrent(AvatarInventoryCodec.Snapshot snapshot, long seq) {
        synchronized (persistLock) {
            if (seq != persistSeq.get()) {
                return;
            }
            store.save(snapshot);
        }
    }

    private String describeUnlocked(Player viewer) {
        if (viewer != null && !canView(viewer)) {
            return "You cannot view the " + host.noun() + " inventory.";
        }
        StringBuilder out = new StringBuilder(nounTitle() + " inventory:");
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
            return nounTitle() + " inventory is empty.";
        }
        return out.toString();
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
        host.speak(player, message);
    }

    private void publish(String type, Map<String, String> data) {
        host.publish(type, data);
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

    private String notReady() {
        if (loadFailed) {
            return nounTitle() + " inventory failed to load.";
        }
        if (!loaded) {
            return nounTitle() + " inventory is still loading.";
        }
        return null;
    }

    private String notReadyMessage() {
        String blocked = notReady();
        return blocked == null ? nounTitle() + " inventory is still loading." : blocked;
    }

    public boolean loaded() {
        synchronized (lock) {
            return loaded && !loadFailed;
        }
    }

    private static final class Lookup {
        private final ItemStack item;
        private final boolean ambiguous;
        private final int storageSlot;
        private final String equipSlot;

        private Lookup(ItemStack item, boolean ambiguous, int storageSlot, String equipSlot) {
            this.item = item;
            this.ambiguous = ambiguous;
            this.storageSlot = storageSlot;
            this.equipSlot = equipSlot;
        }

        private static Lookup found(ItemStack item, int storageSlot, String equipSlot) {
            return new Lookup(item, false, storageSlot, equipSlot);
        }

        private static Lookup missing() {
            return new Lookup(null, false, -1, null);
        }

        private static Lookup ambiguous() {
            return new Lookup(null, true, -1, null);
        }
    }
}
