package me.maris.marisspoof.protectedengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class RemoteProtectedProbeEngine {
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

    public Map<String, Object> analyzeMap(Map<String, Object> payload) {
        if (payload == null) {
            return result(List.of(), "NONE");
        }
        String[] lines = toStringArray(payload.get("lines"));
        String rawBrand = stringValue(payload.get("rawBrand"));
        boolean opsecDetector = booleanValue(payload.get("opsecDetector"));
        boolean clientSpooferGuard = booleanValue(payload.get("clientSpooferGuard"));
        List<Map<String, Object>> definitions = toDefinitions(payload.get("definitions"));
        if (lines.length == 0 || definitions.isEmpty()) {
            return result(List.of(), "NONE");
        }

        boolean fabricApiCanaryWasProbed = false;
        boolean fabricApiCanaryStayedRaw = false;
        boolean fabricApiCanaryTranslated = false;
        boolean clientSpooferKeyTranslated = false;
        int rawKeyCount = 0;
        int translatedKeyCount = 0;
        Set<String> detectedLabels = new LinkedHashSet<>();

        List<List<Map<String, Object>>> lineDefinitions = partitionDefinitions(definitions);
        for (int lineIndex = 0; lineIndex < Math.min(lines.length, lineDefinitions.size()); lineIndex++) {
            String got = normalize(lines[lineIndex]);
            if (got.isEmpty()) {
                continue;
            }
            for (Map<String, Object> definition : lineDefinitions.get(lineIndex)) {
                String translationKey = stringValue(definition.get("translationKey"));
                String label = stringValue(definition.get("label"));
                boolean stayedRaw = containsRawTranslationKey(got, translationKey);
                if (FABRIC_API_CANARY_KEY.equalsIgnoreCase(translationKey)) {
                    fabricApiCanaryWasProbed = true;
                    if (stayedRaw) {
                        fabricApiCanaryStayedRaw = true;
                    } else {
                        fabricApiCanaryTranslated = true;
                    }
                }
                if (CLIENT_SPOOFER_KEY.equalsIgnoreCase(translationKey) || CLIENT_SPOOFER_TOAST_KEY.equalsIgnoreCase(translationKey)) {
                    if (!stayedRaw) {
                        clientSpooferKeyTranslated = true;
                    }
                }
                if (stayedRaw) {
                    rawKeyCount++;
                } else {
                    translatedKeyCount++;
                    detectedLabels.add(label);
                }
            }
        }

        boolean canaryShield = fabricApiCanaryWasProbed && fabricApiCanaryStayedRaw && !fabricApiCanaryTranslated;
        boolean ratioShield = rawKeyCount >= OPSEC_MIN_RAW_KEYS && translatedKeyCount <= OPSEC_MAX_TRANSLATED_KEYS;
        boolean moddedBrand = isModdedBrand(rawBrand);
        boolean vanillaBrand = isVanillaBrand(rawBrand);
        boolean strictVanillaSpoofShape = clientSpooferGuard
                && vanillaBrand
                && rawKeyCount >= CLIENT_SPOOFER_MIN_RAW_KEYS
                && translatedKeyCount <= CLIENT_SPOOFER_MAX_TRANSLATED_KEYS;
        boolean clientSpooferShape = clientSpooferKeyTranslated || strictVanillaSpoofShape;
        if (clientSpooferShape) {
            detectedLabels.add(CLIENT_SPOOFER_LABEL);
            return result(List.copyOf(detectedLabels), "CLIENT_SPOOFER");
        }
        if (opsecDetector && moddedBrand && (canaryShield || ratioShield)) {
            detectedLabels.add(OPSEC_TRANSLATION_SHIELD_LABEL);
            return result(List.copyOf(detectedLabels), "OPSEC");
        }
        if (!detectedLabels.isEmpty()) {
            return result(List.copyOf(detectedLabels), "MOD");
        }
        return result(List.of(), "NONE");
    }

    private Map<String, Object> result(List<String> detectedLabels, String type) {
        Map<String, Object> out = new HashMap<>();
        out.put("detectedLabels", detectedLabels);
        out.put("type", type);
        return out;
    }

    private List<List<Map<String, Object>>> partitionDefinitions(List<Map<String, Object>> definitions) {
        List<List<Map<String, Object>>> lines = new ArrayList<>();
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
    private List<Map<String, Object>> toDefinitions(Object definitionsValue) {
        List<Map<String, Object>> definitions = new ArrayList<>();
        if (definitionsValue instanceof List<?> list) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> definitionMap) {
                    Map<String, Object> normalized = new HashMap<>();
                    normalized.put("translationKey", stringValue(definitionMap.get("translationKey")));
                    normalized.put("label", stringValue(definitionMap.get("label")));
                    normalized.put("alert", booleanValue(definitionMap.get("alert")));
                    normalized.put("punish", booleanValue(definitionMap.get("punish")));
                    normalized.put("method", stringValue(definitionMap.get("method")));
                    definitions.add(normalized);
                }
            }
        }
        return definitions;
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
