package net.cit2ai.avatar;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

public final class AvatarEventBus {
    private final int capacity;
    private final List<AvatarEvent> events = new ArrayList<>();
    private final AtomicLong nextId = new AtomicLong(1);

    public AvatarEventBus(int capacity) {
        this.capacity = Math.max(16, capacity);
    }

    public synchronized AvatarEvent publish(String type, Map<String, String> data) {
        AvatarEvent event = AvatarEvent.of(nextId.getAndIncrement(), type, data);
        events.add(event);
        while (events.size() > capacity) {
            events.removeFirst();
        }
        return event;
    }

    public synchronized List<AvatarEvent> after(long afterId) {
        List<AvatarEvent> out = new ArrayList<>();
        for (AvatarEvent event : events) {
            if (event.id() > afterId) {
                out.add(event);
            }
        }
        return out;
    }

    public synchronized long latestId() {
        return events.isEmpty() ? 0L : events.getLast().id();
    }
}
