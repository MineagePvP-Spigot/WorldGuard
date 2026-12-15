package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.bukkit.lang.Messages;

import com.sk89q.util.yaml.YAMLFormat;
import com.sk89q.util.yaml.YAMLNode;
import com.sk89q.util.yaml.YAMLProcessor;
import com.sk89q.worldguard.util.yaml.UniqueKeyConstructor;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.reader.UnicodeReader;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A WorldEdit configuration file that reports invalid YAML instead of applying defaults. */
final class WorldGuardConfigurationFile extends YAMLProcessor {
    private final boolean allowEmpty;

    WorldGuardConfigurationFile(File file, boolean allowEmpty) {
        super(file, true, YAMLFormat.EXTENDED);
        this.allowEmpty = allowEmpty;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void load() throws IOException {
        Object document;
        try (UnicodeReader reader = new UnicodeReader(Files.newInputStream(file.toPath()))) {
            document = new Yaml(new UniqueKeyConstructor()).load(reader);
        } catch (NoSuchFileException e) {
            if (!allowEmpty || !Files.notExists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                throw e;
            }
            document = null;
        } catch (RuntimeException e) {
            throw new IOException(Messages.text("console.configuration.invalid-yaml", "Invalid YAML in %1%: %2%", file, e.getMessage()), e);
        }
        if (document == null) {
            if (!allowEmpty) {
                throw new IOException(Messages.text("console.configuration.blank", "Configuration in %1% is blank. Use an explicit {} to load only defaults.", file));
            }
            root = new LinkedHashMap<String, Object>();
            return;
        }
        if (!(document instanceof Map)) {
            throw new IOException(Messages.text("console.configuration.mapping-required", "Expected a YAML mapping in %1%", file));
        }
        for (Object key : ((Map<?, ?>) document).keySet()) {
            if (!(key instanceof String)) {
                throw new IOException(Messages.text("console.configuration.text-key-required", "Expected a string configuration key in %1%", file));
            }
        }
        root = (Map<String, Object>) document;
    }

    @Override
    public Object getProperty(String path) {
        String[] parts = path.split("\\.");
        Map<?, ?> current = root;
        int length = 0;
        for (int i = 0; i < parts.length - 1; i++) {
            Object value = current.get(parts[i]);
            if (value == null && !current.containsKey(parts[i])) {
                return null;
            }
            length += parts[i].length();
            if (!(value instanceof Map)) {
                throw invalid(path.substring(0, length), Messages.text("console.configuration.expected.mapping", "a YAML mapping"));
            }
            current = (Map<?, ?>) value;
            length++;
        }
        return parts.length == 0 ? null : current.get(parts[parts.length - 1]);
    }

    @Override
    public boolean getBoolean(String path, boolean fallback) {
        requireType(path, Boolean.class, Messages.text("console.configuration.expected.boolean", "true or false"));
        return super.getBoolean(path, fallback);
    }

    @Override
    public int getInt(String path, int fallback) {
        Number value = (Number) requireType(path, Number.class, Messages.text("console.configuration.expected.integer", "an integer"));
        if (value != null && value.doubleValue() != value.intValue()) {
            throw invalid(path, Messages.text("console.configuration.expected.integer-in-range", "an integer in the supported range"));
        }
        return super.getInt(path, fallback);
    }

    @Override
    public String getString(String path) {
        Object value = getProperty(path);
        if (value instanceof Map || value instanceof Collection) {
            throw invalid(path, Messages.text("console.configuration.expected.scalar", "a scalar value"));
        }
        return super.getString(path);
    }

    @Override
    public List<Object> getList(String path) {
        requireType(path, List.class, Messages.text("console.configuration.expected.list", "a YAML list"));
        return super.getList(path);
    }

    @Override
    public YAMLNode getNode(String path) {
        requireType(path, Map.class, Messages.text("console.configuration.expected.mapping", "a YAML mapping"));
        return super.getNode(path);
    }

    @Override
    public List<String> getKeys(String path) {
        Map<?, ?> values = path == null ? root : (Map<?, ?>) requireType(path, Map.class,
                Messages.text("console.configuration.expected.mapping", "a YAML mapping"));
        if (values != null) {
            for (Object key : values.keySet()) {
                if (!(key instanceof String)) {
                    throw invalid(path, Messages.text("console.configuration.expected.text-keys", "string keys"));
                }
            }
        }
        return super.getKeys(path);
    }

    private Object requireType(String path, Class<?> type, String expected) {
        Object value = getProperty(path);
        if (value != null && !type.isInstance(value)) {
            throw invalid(path, expected);
        }
        return value;
    }

    File sourceFile() {
        return file;
    }

    private IllegalArgumentException invalid(String path, String expected) {
        return new IllegalArgumentException(Messages.text("console.configuration.invalid-value", "Expected %1% at '%2%' in %3%.", expected, path, file));
    }
}
