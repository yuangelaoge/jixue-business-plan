package com.jixue.backend.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;

/** Loads literal KEY=VALUE configuration before Spring resolves its placeholders. */
public final class EnvFileLoader {
    private static final String ENV_FILE = "JIXUE_ENV_FILE";
    private static final Pattern KEY_PATTERN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private EnvFileLoader() {
    }

    public static Optional<Path> load() {
        return load(Path.of(""), System.getenv(), System.getProperties());
    }

    static Optional<Path> load(Path workingDirectory, Map<String, String> environment, Properties properties) {
        Path cwd = workingDirectory.toAbsolutePath().normalize();
        String explicit = properties.getProperty(ENV_FILE);
        if (explicit == null || explicit.isBlank()) {
            explicit = environment.get(ENV_FILE);
        }

        Path selected;
        if (explicit != null && !explicit.isBlank()) {
            selected = cwd.resolve(explicit.trim()).normalize();
            if (!Files.isRegularFile(selected)) {
                throw new IllegalStateException("Configured environment file is missing: " + selected);
            }
        } else if (Files.isRegularFile(cwd.resolve(".env.local"))) {
            selected = cwd.resolve(".env.local");
        } else if (Files.isRegularFile(cwd.resolve("backend/.env.local"))) {
            selected = cwd.resolve("backend/.env.local");
        } else {
            return Optional.empty();
        }

        Map<String, String> values;
        try {
            values = parse(Files.readAllLines(selected, StandardCharsets.UTF_8), selected);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read environment file: " + selected, ex);
        }
        values.forEach((key, value) -> {
            if (!environment.containsKey(key) && !properties.containsKey(key)) {
                properties.setProperty(key, value);
            }
        });
        return Optional.of(selected);
    }

    private static Map<String, String> parse(List<String> lines, Path source) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (i == 0 && line.startsWith("\uFEFF")) {
                line = line.substring(1);
            }
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("export") && line.length() > 6 && Character.isWhitespace(line.charAt(6))) {
                line = line.substring(7).stripLeading();
            }
            int separator = line.indexOf('=');
            if (separator < 1) {
                throw invalid(source, i + 1);
            }
            String key = line.substring(0, separator).strip();
            if (!KEY_PATTERN.matcher(key).matches()) {
                throw invalid(source, i + 1);
            }
            String value = value(line.substring(separator + 1).strip(), source, i + 1);
            if (value.indexOf('\0') >= 0) {
                throw invalid(source, i + 1);
            }
            values.put(key, value);
        }
        return values;
    }

    private static String value(String raw, Path source, int lineNumber) {
        if (raw.isEmpty()) {
            return "";
        }
        char quote = raw.charAt(0);
        if (quote == '\'' || quote == '"') {
            int end = -1;
            for (int i = 1; i < raw.length(); i++) {
                if (quote == '"' && raw.charAt(i) == '\\') {
                    i++;
                    continue;
                }
                if (raw.charAt(i) == quote) {
                    end = i;
                    break;
                }
            }
            if (end < 0) {
                throw invalid(source, lineNumber);
            }
            String suffix = raw.substring(end + 1).strip();
            if (!suffix.isEmpty() && !suffix.startsWith("#")) {
                throw invalid(source, lineNumber);
            }
            String content = raw.substring(1, end);
            return quote == '"' ? unescapeDoubleQuoted(content) : content;
        }
        for (int i = 0; i < raw.length(); i++) {
            if (raw.charAt(i) == '#' && (i == 0 || Character.isWhitespace(raw.charAt(i - 1)))) {
                return raw.substring(0, i).stripTrailing();
            }
        }
        return raw;
    }

    private static String unescapeDoubleQuoted(String content) {
        StringBuilder decoded = new StringBuilder(content.length());
        for (int i = 0; i < content.length(); i++) {
            char current = content.charAt(i);
            if (current == '\\' && i + 1 < content.length()) {
                char next = content.charAt(i + 1);
                if (next == '\\' || next == '"') {
                    decoded.append(next);
                    i++;
                    continue;
                }
            }
            // Other escapes and shell syntax stay literal; no interpolation or command execution.
            decoded.append(current);
        }
        return decoded.toString();
    }

    private static IllegalStateException invalid(Path source, int lineNumber) {
        // Values can contain secrets; never include the source line in diagnostics.
        return new IllegalStateException("Invalid KEY=VALUE entry in " + source + " at line " + lineNumber);
    }
}
