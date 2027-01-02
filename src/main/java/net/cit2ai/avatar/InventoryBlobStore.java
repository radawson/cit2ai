package net.cit2ai.avatar;

import java.util.Optional;

public interface InventoryBlobStore {
    void save(AvatarInventoryCodec.Snapshot snapshot);

    Optional<AvatarInventoryCodec.Snapshot> load();
}
