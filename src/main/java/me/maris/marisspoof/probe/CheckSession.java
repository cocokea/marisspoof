package me.maris.marisspoof.probe;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import me.maris.marisspoof.config.ModKeyDefinition;

public final class CheckSession {
    private final UUID targetId;
    private final boolean alertMode;
    private final String baseline;
    private final String token;
    private final ProbePayload payload;
    private final Set<String> detectedMods = new LinkedHashSet<>();
    private final Set<String> punishableMods = new LinkedHashSet<>();
    private final Map<String, ProbePayload> activeSignPayloads = new HashMap<>();
    private final Set<String> expiredSignPayloads = new LinkedHashSet<>();
    private final Map<Integer, String> pendingPings = new HashMap<>();
    private int responseCount;
    private int signAttempts;
    private boolean dispatched;
    private boolean finished;
    private boolean kicked;

    public CheckSession(UUID targetId, boolean alertMode, String baseline, String token, ProbePayload payload) {
        this.targetId = targetId;
        this.alertMode = alertMode;
        this.baseline = baseline;
        this.token = token;
        this.payload = payload;
    }

    public UUID targetId() {
        return this.targetId;
    }

    public boolean alertMode() {
        return this.alertMode;
    }

    public String baseline() {
        return this.baseline;
    }

    public String token() {
        return this.token;
    }

    public ProbePayload payload() {
        return this.payload;
    }

    public void detect(ModKeyDefinition definition) {
        if (definition.alert()) {
            this.detectedMods.add(definition.label());
        }
        if (definition.punish()) {
            this.punishableMods.add(definition.label());
        }
    }

    public Set<String> detectedMods() {
        return this.detectedMods;
    }

    public Set<String> punishableMods() {
        return this.punishableMods;
    }

    public synchronized int responseCount() {
        return this.responseCount;
    }

    public synchronized void markResponse() {
        this.responseCount++;
    }

    public synchronized int signAttempts() {
        return this.signAttempts;
    }

    public synchronized int incrementSignAttempts() {
        return ++this.signAttempts;
    }

    public synchronized boolean dispatched() {
        return this.dispatched;
    }

    public synchronized void markDispatched() {
        this.dispatched = true;
    }

    public synchronized void markFinished() {
        this.finished = true;
    }

    public synchronized void bindSignPayload(String key, ProbePayload payload) {
        this.activeSignPayloads.put(key, payload);
    }

    public synchronized ProbePayload removeSignPayload(String key) {
        return this.activeSignPayloads.remove(key);
    }

    public synchronized void markExpiredSignPayload(String key) {
        this.expiredSignPayloads.add(key);
        while (this.expiredSignPayloads.size() > 8) {
            String first = this.expiredSignPayloads.iterator().next();
            this.expiredSignPayloads.remove(first);
        }
    }

    public synchronized boolean hasExpiredSignPayload(String key) {
        return this.expiredSignPayloads.contains(key);
    }

    public synchronized void clearExpiredSignPayloads() {
        this.expiredSignPayloads.clear();
    }

    public synchronized int activeSignPayloadCount() {
        return this.activeSignPayloads.size();
    }

    public synchronized boolean hasSignPayload(String key) {
        return this.activeSignPayloads.containsKey(key);
    }

    public synchronized void bindPing(int pingId, String positionKey) {
        this.pendingPings.put(pingId, positionKey);
    }

    public synchronized String removePing(int pingId) {
        return this.pendingPings.remove(pingId);
    }

    public synchronized int pendingPingCount() {
        return this.pendingPings.size();
    }

    public synchronized void clearPings() {
        this.pendingPings.clear();
    }

    public synchronized boolean kicked() {
        return this.kicked;
    }

    public synchronized void markKicked() {
        this.kicked = true;
    }

    public synchronized boolean isComplete() {
        return this.finished;
    }
}
