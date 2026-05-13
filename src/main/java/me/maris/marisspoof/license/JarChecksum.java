package me.maris.marisspoof.license;

import java.io.InputStream;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.Locale;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import me.maris.marisspoof.MarisSpoofPlugin;

final class JarChecksum {
    private JarChecksum() {
    }

    static String compute(MarisSpoofPlugin plugin) {
        try {
            Path jarPath = resolveJarPath(plugin);
            if (jarPath == null || !Files.isRegularFile(jarPath)) {
                return "";
            }
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(jarPath)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) > 0) {
                    digest.update(buffer, 0, read);
                }
            }
            return toHex(digest.digest());
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static Path resolveJarPath(MarisSpoofPlugin plugin) {
        Path runtime = codeSourcePath(MarisSpoofPlugin.class);
        if (runtime == null) {
            return null;
        }
        Path parent = runtime.getParent();
        if (parent != null && ".paper-remapped".equalsIgnoreCase(parent.getFileName().toString())) {
            Path pluginsDir = parent.getParent();
            Path original = findOriginalPluginJar(plugin, pluginsDir);
            if (original != null) {
                return original;
            }
        }
        return runtime;
    }

    private static Path codeSourcePath(Class<?> type) {
        try {
            CodeSource source = type.getProtectionDomain().getCodeSource();
            if (source == null) {
                return null;
            }
            URI uri = source.getLocation().toURI();
            return Paths.get(uri);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Path findOriginalPluginJar(MarisSpoofPlugin plugin, Path pluginsDir) {
        if (pluginsDir == null || !Files.isDirectory(pluginsDir)) {
            return null;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(pluginsDir, "*.jar")) {
            return java.util.stream.StreamSupport.stream(stream.spliterator(), false)
                    .filter(path -> matchesFileName(path, plugin))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString().length()))
                    .findFirst()
                    .orElse(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean matchesFileName(Path path, MarisSpoofPlugin plugin) {
        String fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
        String pluginName = plugin.getName().toLowerCase(Locale.ROOT);
        if (fileName.startsWith(pluginName + "-") || fileName.equals(pluginName + ".jar")) {
            return true;
        }
        try (JarFile jar = new JarFile(path.toFile())) {
            JarEntry entry = jar.getJarEntry("plugin.yml");
            if (entry == null) {
                return false;
            }
            try (InputStream input = jar.getInputStream(entry)) {
                String text = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                return text.toLowerCase(Locale.ROOT).contains(("name: " + pluginName).toLowerCase(Locale.ROOT));
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String toHex(byte[] data) {
        StringBuilder out = new StringBuilder(data.length * 2);
        for (byte value : data) {
            out.append(Character.forDigit((value >> 4) & 0xF, 16));
            out.append(Character.forDigit(value & 0xF, 16));
        }
        return out.toString();
    }
}
