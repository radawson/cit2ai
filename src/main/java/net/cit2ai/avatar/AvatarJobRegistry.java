package net.cit2ai.avatar;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class AvatarJobRegistry {
    private final Map<String, AvatarJob> jobs = new ConcurrentHashMap<>();
    private volatile String activeId;

    public AvatarJob start(AvatarJob job) {
        AvatarJob previous = active();
        if (previous != null && !previous.status().terminal()) {
            previous.transition(AvatarJob.Status.CANCELLED, "replaced by " + job.id());
        }
        jobs.put(job.id(), job);
        activeId = job.id();
        job.transition(AvatarJob.Status.RUNNING, "started");
        trim();
        return job;
    }

    public Optional<AvatarJob> find(String id) {
        if (id == null || id.isBlank()) {
            return Optional.ofNullable(active());
        }
        return Optional.ofNullable(jobs.get(id.trim()));
    }

    public AvatarJob active() {
        String id = activeId;
        return id == null ? null : jobs.get(id);
    }

    public void cancelActive(String reason) {
        AvatarJob job = active();
        if (job != null) {
            job.transition(AvatarJob.Status.CANCELLED, reason);
        }
    }

    public List<AvatarJob> recent() {
        return new ArrayList<>(jobs.values());
    }

    private void trim() {
        if (jobs.size() <= 64) {
            return;
        }
        jobs.entrySet().removeIf(entry -> entry.getValue().status().terminal() && !entry.getKey().equals(activeId));
    }
}
