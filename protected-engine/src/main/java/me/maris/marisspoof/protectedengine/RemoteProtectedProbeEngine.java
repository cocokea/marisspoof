package me.maris.marisspoof.protectedengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import me.maris.marisspoof.engine.AnalysisResult;
import me.maris.marisspoof.engine.DetectionType;
import me.maris.marisspoof.engine.ProbeAnalyzer;
import me.maris.marisspoof.engine.ProbeDefinition;
import me.maris.marisspoof.engine.RawProbeResponse;

public final class RemoteProtectedProbeEngine implements ProbeAnalyzer {
    private static final int SIGN_LINE_COUNT = 4;
    private static final String FABRIC_API_CANARY_KEY = "pack.source.fabricmod";
    private static final String OPSEC_TRANSLATION_SHIELD_LABEL = "OpSec / Key Translation Spoofer";
    private static final String CLIENT_SPOOFER_LABEL = "ClientSpoofer";
    private static final int OPSEC_MIN_RAW_KEYS = 500;
    private static final int OPSEC_MAX_TRANSLATED_KEYS = 25;
    private static final int CLIENT_SPOOFER_MIN_RAW_KEYS = 500;
    private static final int CLIENT_SPOOFER_MAX_TRANSLATED_KEYS = 25;
    private static final String CLIENT_SPOOFER_KEY = "clientspoofer.options.title";
    private static final String CLIENT_SPOOFER_TOAST_KEY = "clientspoofer.toast.server_attempted_reading_mods";

    @Override
    public AnalysisResult analyze(RawProbeResponse response) {
        if (response == null || response.lines() == null || response.definitions() == null) {
            return new AnalysisResult(List.of(), DetectionType.NONE);
        }

        boolean fabricApiCanaryWasProbed = false;
        boolean fabricApiCanaryStayedRaw = false;
        boolean fabricApiCanaryTranslated = false;
        boolean clientSpooferKeyTranslated = false;
        int rawKeyCount = 0;
        int translatedKeyCount = 0;
        Set<String> detectedLabels = new LinkedHashSet<>();

        List<List<ProbeDefinition>> lineDefinitions = partitionDefinitions(response.definitions());
        for (int lineIndex = 0; lineIndex < Math.min(response.lines().length, lineDefinitions.size()); lineIndex++) {
            String got = normalize(response.lines()[lineIndex]);
            if (got.isEmpty()) {
                continue;
            }
            for (ProbeDefinition definition : lineDefinitions.get(lineIndex)) {
                boolean stayedRaw = containsRawTranslationKey(got, definition.translationKey());
                if (FABRIC_API_CANARY_KEY.equalsIgnoreCase(definition.translationKey())) {
                    fabricApiCanaryWasProbed = true;
                    if (stayedRaw) {
                        fabricApiCanaryStayedRaw = true;
                    } else {
                        fabricApiCanaryTranslated = true;
                    }
                }
                if (CLIENT_SPOOFER_KEY.equalsIgnoreCase(definition.translationKey()) || CLIENT_SPOOFER_TOAST_KEY.equalsIgnoreCase(definition.translationKey())) {
                    if (!stayedRaw) {
                        clientSpooferKeyTranslated = true;
                    }
                }
                if (stayedRaw) {
                    rawKeyCount++;
                } else {
                    translatedKeyCount++;
                    detectedLabels.add(definition.label());
                }
            }
        }

        boolean canaryShield = fabricApiCanaryWasProbed && fabricApiCanaryStayedRaw && !fabricApiCanaryTranslated;
        boolean ratioShield = rawKeyCount >= OPSEC_MIN_RAW_KEYS && translatedKeyCount <= OPSEC_MAX_TRANSLATED_KEYS;
        String rawBrand = response.rawBrand() == null ? "" : response.rawBrand();
        boolean moddedBrand = isModdedBrand(rawBrand);
        boolean vanillaBrand = isVanillaBrand(rawBrand);
        boolean strictVanillaSpoofShape = response.clientSpooferGuard()
                && vanillaBrand
                && rawKeyCount >= CLIENT_SPOOFER_MIN_RAW_KEYS
                && translatedKeyCount <= CLIENT_SPOOFER_MAX_TRANSLATED_KEYS;
        boolean clientSpooferShape = clientSpooferKeyTranslated || strictVanillaSpoofShape;
        if (clientSpooferShape) {
            detectedLabels.add(CLIENT_SPOOFER_LABEL);
            return new AnalysisResult(List.copyOf(detectedLabels), DetectionType.CLIENT_SPOOFER);
        }
        if (response.opsecDetector() && moddedBrand && (canaryShield || ratioShield)) {
            detectedLabels.add(OPSEC_TRANSLATION_SHIELD_LABEL);
            return new AnalysisResult(List.copyOf(detectedLabels), DetectionType.OPSEC);
        }
        if (!detectedLabels.isEmpty()) {
            return new AnalysisResult(List.copyOf(detectedLabels), DetectionType.MOD);
        }
        return new AnalysisResult(List.of(), DetectionType.NONE);
    }

    public Map<String, Object> analyzeMap(Map<String, Object> payload) {
        RawProbeResponse response = fromMap(payload);
        AnalysisResult result = analyze(response);
        Map<String, Object> out = new HashMap<>();
        out.put("detectedLabels", result.detectedLabels());
        out.put("type", result.type().name());
        return out;
    }

    private List<List<ProbeDefinition>> partitionDefinitions(List<ProbeDefinition> definitions) {
        List<List<ProbeDefinition>> lines = new ArrayList<>();
        for (int i = 0; i < SIGN_LINE_COUNT; i++) {
            lines.add(new ArrayList<>());
        }
        for (int i = 0; i < definitions.size(); i++) {
            lines.get(i % SIGN_LINE_COUNT).add(definitions.get(i));
        }
        return lines;
    }

    private String normalize(String input) {
        return input == null ? "" : input.trim();
    }

    private boolean containsRawTranslationKey(String got, String translationKey) {
        String lower = got.toLowerCase(Locale.ROOT);
        String keyLower = translationKey.toLowerCase(Locale.ROOT);
        return lower.contains(keyLower) || lower.contains("\"translate\":\"" + keyLower + "\"");
    }

    private boolean isVanillaBrand(String brand) {
        if (brand == null || brand.isBlank()) {
            return true;
        }
        String lower = brand.toLowerCase(Locale.ROOT);
        return lower.equals("vanilla") || lower.equals("unknown");
    }

    private boolean isModdedBrand(String brand) {
        if (brand == null) {
            return false;
        }
        String lower = brand.toLowerCase(Locale.ROOT);
        return lower.contains("fabric")
                || lower.contains("quilt")
                || lower.contains("forge")
                || lower.contains("neoforge")
                || lower.contains("modded");
    }

    @SuppressWarnings("unchecked")
    private RawProbeResponse fromMap(Map<String, Object> payload) {
        String[] lines = toStringArray(payload.get("lines"));
        String baseline = stringValue(payload.get("baseline"));
        String token = stringValue(payload.get("token"));
        String rawBrand = stringValue(payload.get("rawBrand"));
        boolean opsecDetector = booleanValue(payload.get("opsecDetector"));
        boolean clientSpooferGuard = booleanValue(payload.get("clientSpooferGuard"));
        List<ProbeDefinition> definitions = new ArrayList<>();
        Object definitionsValue = payload.get("definitions");
        if (definitionsValue instanceof List<?> list) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> definitionMap) {
                    definitions.add(new ProbeDefinition(
                            stringValue(definitionMap.get("translationKey")),
                            stringValue(definitionMap.get("label")),
                            booleanValue(definitionMap.get("alert")),
                            booleanValue(definitionMap.get("punish")),
                            stringValue(definitionMap.get("method"))
                    ));
                }
            }
        }
        return new RawProbeResponse(lines, baseline, token, rawBrand, definitions, opsecDetector, clientSpooferGuard);
    }

    private String[] toStringArray(Object value) {
        if (value instanceof String[] strings) {
            return strings;
        }
        if (value instanceof List<?> list) {
            String[] out = new String[list.size()];
            for (int i = 0; i < list.size(); i++) {
                out[i] = stringValue(list.get(i));
            }
            return out;
        }
        return new String[0];
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return Boolean.parseBoolean(stringValue(value));
    }
}
