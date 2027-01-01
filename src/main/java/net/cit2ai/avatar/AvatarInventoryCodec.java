package net.cit2ai.avatar;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Versioned envelope around Paper {@code ItemStack} bytes so storage slots and
 * equipment survive SQL round-trips without dropping components.
 */
public final class AvatarInventoryCodec {
    private static final byte[] MAGIC = "CIT2INV1".getBytes(StandardCharsets.US_ASCII);

    private AvatarInventoryCodec() {
    }

    public record StoredItem(int slot, String equipmentSlot, byte[] payload) {
        public StoredItem {
            payload = payload == null ? new byte[0] : payload.clone();
            equipmentSlot = equipmentSlot == null ? "" : equipmentSlot;
        }
    }

    public record Snapshot(List<StoredItem> storage, Map<String, byte[]> equipment) {
        public Snapshot {
            storage = storage == null ? List.of() : List.copyOf(storage);
            equipment = equipment == null ? Map.of() : Map.copyOf(equipment);
        }

        public static Snapshot empty() {
            return new Snapshot(List.of(), Map.of());
        }

        public boolean isEmpty() {
            return storage.isEmpty() && equipment.isEmpty();
        }
    }

    public static byte[] encode(Snapshot snapshot) {
        Snapshot safe = snapshot == null ? Snapshot.empty() : snapshot;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.write(MAGIC);
            List<StoredItem> storage = new ArrayList<>();
            for (StoredItem item : safe.storage()) {
                if (item != null && item.payload().length > 0 && item.slot() >= 0
                        && item.slot() < AvatarInventoryCapacity.STORAGE_SLOTS) {
                    storage.add(item);
                }
            }
            out.writeInt(storage.size());
            for (StoredItem item : storage) {
                out.writeInt(item.slot());
                writeBytes(out, item.payload());
            }
            Map<String, byte[]> equipment = new LinkedHashMap<>();
            for (Map.Entry<String, byte[]> entry : safe.equipment().entrySet()) {
                String slot = AvatarEquipSlots.parse(entry.getKey()).orElse("");
                if (!slot.isBlank() && entry.getValue() != null && entry.getValue().length > 0) {
                    equipment.put(slot, entry.getValue());
                }
            }
            out.writeInt(equipment.size());
            for (Map.Entry<String, byte[]> entry : equipment.entrySet()) {
                writeUtf(out, entry.getKey());
                writeBytes(out, entry.getValue());
            }
            out.flush();
            return bytes.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to encode avatar inventory", ex);
        }
    }

    public static Snapshot decode(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return Snapshot.empty();
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw))) {
            byte[] magic = in.readNBytes(MAGIC.length);
            if (magic.length != MAGIC.length || !java.util.Arrays.equals(magic, MAGIC)) {
                throw new IllegalArgumentException("Unknown avatar inventory encoding");
            }
            int storageCount = in.readInt();
            if (storageCount < 0 || storageCount > AvatarInventoryCapacity.STORAGE_SLOTS) {
                throw new IllegalArgumentException("Invalid avatar inventory slot count");
            }
            List<StoredItem> storage = new ArrayList<>();
            for (int i = 0; i < storageCount; i++) {
                int slot = in.readInt();
                byte[] payload = readBytes(in);
                if (slot >= 0 && slot < AvatarInventoryCapacity.STORAGE_SLOTS && payload.length > 0) {
                    storage.add(new StoredItem(slot, "", payload));
                }
            }
            int equipmentCount = in.readInt();
            if (equipmentCount < 0 || equipmentCount > 8) {
                throw new IllegalArgumentException("Invalid avatar equipment count");
            }
            Map<String, byte[]> equipment = new LinkedHashMap<>();
            for (int i = 0; i < equipmentCount; i++) {
                String slot = AvatarEquipSlots.parse(readUtf(in)).orElse("");
                byte[] payload = readBytes(in);
                if (!slot.isBlank() && payload.length > 0) {
                    equipment.put(slot, payload);
                }
            }
            return new Snapshot(storage, equipment);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Unable to decode avatar inventory", ex);
        }
    }

    private static void writeBytes(DataOutputStream out, byte[] payload) throws IOException {
        out.writeInt(payload.length);
        out.write(payload);
    }

    private static byte[] readBytes(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > 1_048_576) {
            throw new IOException("Invalid item payload length");
        }
        byte[] payload = in.readNBytes(length);
        if (payload.length != length) {
            throw new IOException("Truncated item payload");
        }
        return payload;
    }

    private static void writeUtf(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readUtf(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > 64) {
            throw new IOException("Invalid slot name");
        }
        return new String(in.readNBytes(length), StandardCharsets.UTF_8);
    }
}
