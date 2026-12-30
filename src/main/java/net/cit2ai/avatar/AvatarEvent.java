package net.cit2ai.avatar;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

public record AvatarEvent(
        long id,
        String type,
        Instant at,
        Map<String, String> data
) {
    public static AvatarEvent of(long id, String type, Map<String, String> data) {
        return new AvatarEvent(id, type, Instant.now(), Map.copyOf(data));
    }

    public Map<String, Object> asMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("type", type);
        map.put("at", at.toString());
        map.put("data", data);
        return map;
    }
}
