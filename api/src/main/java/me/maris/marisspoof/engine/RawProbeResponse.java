package me.maris.marisspoof.engine;

import java.util.List;

public record RawProbeResponse(
        String[] lines,
        String baseline,
        String token,
        String rawBrand,
        List<ProbeDefinition> definitions,
        boolean opsecDetector,
        boolean clientSpooferGuard
) {
}