package com.sk89q.worldguard.bukkit.lang;

import com.sk89q.worldguard.util.yaml.UniqueKeyConstructor;
import org.bukkit.ChatColor;
import org.bukkit.plugin.java.JavaPlugin;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Loads and formats the server's WorldGuard message templates. */
public final class Messages {
    private static final Pattern PLACEHOLDER = Pattern.compile("%([1-9][0-9]{0,3})%");
    private static volatile Map<String, String> active = Collections.emptyMap();

    private Messages() {
    }

    public static Map<String, String> load(JavaPlugin plugin) throws IOException {
        Path file = plugin.getDataFolder().toPath().resolve("lang.yml");
        if (Files.notExists(file)) {
            try (InputStream defaults = plugin.getResource("defaults/lang.yml")) {
                if (defaults == null) {
                    throw new IOException(text("console.language.resource-missing", "The JAR is missing defaults/lang.yml."));
                }
                Files.copy(defaults, file);
            } catch (FileAlreadyExistsException ignored) {
                // A file created while opening the packaged defaults takes precedence.
            }
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Object document = new Yaml(new UniqueKeyConstructor()).load(reader);
            if (document == null) {
                return Collections.emptyMap();
            }
            if (!(document instanceof Map)) {
                throw new IOException(text("console.language.mapping-required", "lang.yml must contain a mapping of message keys."));
            }
            Map<String, String> result = new HashMap<String, String>();
            readSection((Map<?, ?>) document, "", result, 0);
            return Collections.unmodifiableMap(result);
        } catch (YAMLException e) {
            throw new IOException(text("console.language.invalid-yaml", "Invalid lang.yml: %1%", e.getMessage()), e);
        }
    }

    private static void readSection(Map<?, ?> section, String prefix, Map<String, String> result, int depth)
            throws IOException {
        if (depth > 32) {
            throw new IOException(text("console.language.too-deep", "lang.yml has too many nested sections at '%1%'.", prefix));
        }
        for (Map.Entry<?, ?> entry : section.entrySet()) {
            if (!(entry.getKey() instanceof String) || ((String) entry.getKey()).isEmpty()) {
                throw new IOException(text("console.language.text-key-required", "lang.yml requires nonempty text keys at '%1%'.", prefix));
            }
            String key = prefix + entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Map && !"Prefix".equals(key) && !"IncorrectUsage".equals(key)) {
                readSection((Map<?, ?>) value, key + ".", result, depth + 1);
            } else if (!(value instanceof String)) {
                throw new IOException(text("console.language.invalid-message", "lang.yml message '%1%' must be a quoted string.", key));
            } else if (result.put(key, (String) value) != null) {
                throw new IOException(text("console.language.duplicate-message", "lang.yml defines message '%1%' more than once.", key));
            }
        }
    }

    public static void use(Map<String, String> templates) {
        active = templates;
    }

    public static boolean isCustomized(String key, String fallback) {
        String template = active.get(key);
        return template != null && !template.equals(fallback);
    }

    public static String prefixed(String message) {
        if (message == null || message.isEmpty()) {
            return message;
        }
        String prefix = text("Prefix", "&8[&3World&6Guard&8]").trim();
        if (prefix.isEmpty()) {
            return message;
        }
        int lineStart = 0;
        for (int i = 0; i < message.length(); i++) {
            char c = message.charAt(i);
            if (c == '\n' || c == '\r') {
                lineStart = i + 1;
            } else if (c != ' ' && c != '\t') {
                return message.substring(0, lineStart) + prefix + ChatColor.RESET + " " + message.substring(i);
            }
        }
        return message;
    }

    public static String text(String key, String fallback, Object... arguments) {
        String template = active.get(key);
        return render(template != null ? template : fallback, arguments);
    }

    /** Reads usage from the grouped section, with support for older language files. */
    public static String usage(String key, String legacyKey, String fallback, Object... arguments) {
        return textWithLegacyKey("command-usage." + key, legacyKey, fallback, arguments);
    }

    public static String textWithLegacyKey(String key, String legacyKey, String fallback, Object... arguments) {
        Map<String, String> templates = active;
        String template = templates.get(key);
        if (template == null) {
            template = templates.get(legacyKey);
        }
        return render(template != null ? template : fallback, arguments);
    }

    private static String render(String template, Object... arguments) {
        String colored = ChatColor.translateAlternateColorCodes('&', template);
        if (arguments.length == 0) {
            return colored;
        }
        Matcher matcher = PLACEHOLDER.matcher(colored);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            int index = Integer.parseInt(matcher.group(1)) - 1;
            String replacement = index < arguments.length ? String.valueOf(arguments[index]) : matcher.group();
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
