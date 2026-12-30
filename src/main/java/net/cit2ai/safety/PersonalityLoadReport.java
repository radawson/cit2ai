package net.cit2ai.safety;

import java.util.ArrayList;
import java.util.List;

public final class PersonalityLoadReport {
    private final List<String> alerts = new ArrayList<>();
    private final List<PersonaStatus> statuses = new ArrayList<>();
    private boolean firstRunTrust;

    public void alert(String message) {
        if (message != null && !message.isBlank()) {
            alerts.add(message);
        }
    }

    public void status(PersonaStatus status) {
        if (status != null) {
            statuses.add(status);
        }
    }

    public void firstRunTrust(boolean value) {
        this.firstRunTrust = value;
    }

    public List<String> alerts() {
        return List.copyOf(alerts);
    }

    public List<PersonaStatus> statuses() {
        return List.copyOf(statuses);
    }

    public boolean firstRunTrust() {
        return firstRunTrust;
    }
}
