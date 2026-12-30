package net.cit2ai.safety;

import java.util.List;

public record ScanResult(
        String text,
        boolean blocked,
        List<PromptFinding> findings
) {
    public ScanResult {
        text = text == null ? "" : text;
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public boolean clean() {
        return findings.isEmpty();
    }
}
