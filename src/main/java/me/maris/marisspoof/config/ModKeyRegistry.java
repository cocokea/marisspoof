package me.maris.marisspoof.config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import me.maris.marisspoof.MarisSpoofPlugin;

public record ModKeyRegistry(List<ModKeyDefinition> definitions) {
    public static ModKeyRegistry load(MarisSpoofPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "modules/translatable-keys.yml");
        Map<String, ModKeyDefinition> definitions = new LinkedHashMap<>();
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            boolean inMods = false;
            String currentKey = null;
            String currentLabel = null;
            boolean currentAlert = true;
            boolean currentPunish = false;
            ModCheckMethod currentMethod = ModCheckMethod.SIGN;

            for (String rawLine : lines) {
                String line = stripBom(rawLine);
                if (!inMods) {
                    if (line.trim().equals("mods:")) {
                        inMods = true;
                    }
                    continue;
                }

                if (!line.startsWith("  ")) {
                    break;
                }

                if (line.startsWith("  ") && !line.startsWith("    ")) {
                    if (currentKey != null) {
                        definitions.put(currentKey, new ModKeyDefinition(currentKey, currentLabel != null ? currentLabel : currentKey, currentAlert, currentPunish, currentMethod));
                    }
                    currentKey = unquote(trimSuffix(line.trim(), ":"));
                    currentLabel = currentKey;
                    currentAlert = true;
                    currentPunish = false;
                    currentMethod = ModCheckMethod.SIGN;
                    continue;
                }

                if (currentKey == null) {
                    continue;
                }

                String trimmed = line.trim();
                if (trimmed.startsWith("label:")) {
                    currentLabel = unquote(trimmed.substring("label:".length()).trim());
                    continue;
                }
                if (trimmed.startsWith("alert:")) {
                    currentAlert = Boolean.parseBoolean(trimmed.substring("alert:".length()).trim());
                    continue;
                }
                if (trimmed.startsWith("punish:")) {
                    currentPunish = Boolean.parseBoolean(trimmed.substring("punish:".length()).trim());
                    continue;
                }
                if (trimmed.startsWith("method:")) {
                    String methodValue = trimmed.substring("method:".length()).trim().toUpperCase();
                    currentMethod = ModCheckMethod.SIGN;
                }
            }

            if (currentKey != null) {
                definitions.put(currentKey, new ModKeyDefinition(currentKey, currentLabel != null ? currentLabel : currentKey, currentAlert, currentPunish, currentMethod));
            }
        } catch (IOException exception) {
            plugin.getLogger().warning("Failed to load modules/translatable-keys.yml: " + exception.getMessage());
        }
        return new ModKeyRegistry(new ArrayList<>(definitions.values()));
    }

    private static String trimSuffix(String value, String suffix) {
        return value.endsWith(suffix) ? value.substring(0, value.length() - suffix.length()) : value;
    }

    private static String unquote(String value) {
        String result = value;
        if ((result.startsWith("'") && result.endsWith("'")) || (result.startsWith("\"") && result.endsWith("\""))) {
            result = result.substring(1, result.length() - 1);
        }
        return result.replace("''", "'");
    }

    private static String stripBom(String value) {
        return value != null && !value.isEmpty() && value.charAt(0) == '\uFEFF' ? value.substring(1) : value;
    }
}
