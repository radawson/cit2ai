package net.cit2ai.avatar;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public final class AvatarJob {
    public enum Status {
        QUEUED,
        RUNNING,
        ARRIVED,
        BLOCKED,
        TIMED_OUT,
        CANCELLED,
        FAILED;

        public boolean terminal() {
            return this != QUEUED && this != RUNNING;
        }

        public String wireName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum Kind {
        WALK,
        FLY,
        FOLLOW,
        TELEPORT
    }

    private final String id;
    private final Kind kind;
    private final String world;
    private final double x;
    private final double y;
    private final double z;
    private final String followPlayer;
    private final Instant createdAt;
    private Status status;
    private String detail;
    private Instant updatedAt;

    public AvatarJob(Kind kind, String world, double x, double y, double z, String followPlayer) {
        this.id = UUID.randomUUID().toString().substring(0, 8);
        this.kind = kind;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.followPlayer = followPlayer;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        this.status = Status.QUEUED;
        this.detail = "queued";
    }

    public synchronized boolean transition(Status next, String detail) {
        if (status.terminal()) {
            return false;
        }
        if (next == Status.QUEUED) {
            return false;
        }
        if (status == Status.QUEUED && next != Status.RUNNING && !next.terminal()) {
            return false;
        }
        this.status = next;
        this.detail = detail == null ? next.wireName() : detail;
        this.updatedAt = Instant.now();
        return true;
    }

    public String id() { return id; }
    public Kind kind() { return kind; }
    public String world() { return world; }
    public double x() { return x; }
    public double y() { return y; }
    public double z() { return z; }
    public String followPlayer() { return followPlayer; }
    public Instant createdAt() { return createdAt; }

    public synchronized Status status() { return status; }
    public synchronized String detail() { return detail; }
    public synchronized Instant updatedAt() { return updatedAt; }

    public synchronized String summary() {
        StringBuilder out = new StringBuilder();
        out.append("job ").append(id)
                .append(" ").append(kind.name().toLowerCase(Locale.ROOT))
                .append(" ").append(status.wireName());
        if (kind == Kind.FOLLOW) {
            out.append(" player=").append(followPlayer);
        } else {
            out.append(" ").append(world)
                    .append(" ").append(format(x))
                    .append(" ").append(format(y))
                    .append(" ").append(format(z));
        }
        if (detail != null && !detail.isBlank()) {
            out.append(" (").append(detail).append(")");
        }
        return out.toString();
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
