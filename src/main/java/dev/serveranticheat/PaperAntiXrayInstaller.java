package dev.serveranticheat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PaperAntiXrayInstaller {
    private static final List<String> HIDDEN_BLOCKS = List.of(
            "diamond_ore", "deepslate_diamond_ore",
            "emerald_ore", "deepslate_emerald_ore",
            "gold_ore", "deepslate_gold_ore",
            "iron_ore", "deepslate_iron_ore",
            "copper_ore", "deepslate_copper_ore",
            "coal_ore", "deepslate_coal_ore",
            "lapis_ore", "deepslate_lapis_ore",
            "redstone_ore", "deepslate_redstone_ore",
            "ancient_debris", "nether_gold_ore", "nether_quartz_ore");
    private static final List<String> REPLACEMENT_BLOCKS = List.of("stone", "deepslate", "netherrack");
    private PaperAntiXrayInstaller() {
    }

    static InstallResult install(Path paperWorldDefaults, int maxBlockHeight) throws IOException {
        if (!Files.isRegularFile(paperWorldDefaults)) {
            return new InstallResult(false, false, null,
                    "Paper's config/paper-world-defaults.yml was not found; no file was created.");
        }

        String original = Files.readString(paperWorldDefaults, StandardCharsets.UTF_8);
        String updated = merge(original, maxBlockHeight);
        if (updated.equals(original)) {
            return new InstallResult(true, false, null, "Paper Anti-Xray is already configured.");
        }

        Path backup = paperWorldDefaults.resolveSibling(paperWorldDefaults.getFileName() + ".aegis-backup");
        if (!Files.exists(backup)) {
            Files.copy(paperWorldDefaults, backup);
        }

        Path temporary = Files.createTempFile(paperWorldDefaults.getParent(), "aegis-antixray-", ".tmp");
        try {
            Files.writeString(temporary, updated, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, paperWorldDefaults, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, paperWorldDefaults, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        return new InstallResult(true, true, backup, "Paper Anti-Xray settings were updated.");
    }

    static String merge(String yaml, int configuredMaxBlockHeight) throws IOException {
        if (configuredMaxBlockHeight < 16 || configuredMaxBlockHeight % 16 != 0) {
            throw new IOException("xray.max-block-height must be a positive multiple of 16.");
        }

        String lineEnding = yaml.contains("\r\n") ? "\r\n" : "\n";
        String normalized = yaml.replace("\r\n", "\n");
        List<String> lines = new ArrayList<>(List.of(normalized.split("\\n", -1)));
        int antiCheatStart = findKey(lines, 0, lines.size(), "anticheat", 0);
        if (antiCheatStart < 0) {
            appendRootSection(lines, "anticheat");
            antiCheatStart = findKey(lines, 0, lines.size(), "anticheat", 0);
        }
        int antiCheatEnd = sectionEnd(lines, antiCheatStart, 0);

        int antiXrayStart = findKey(lines, antiCheatStart + 1, antiCheatEnd, "anti-xray", 2);
        if (antiXrayStart < 0) {
            insertLines(lines, antiCheatEnd, defaultAntiXray(configuredMaxBlockHeight));
            antiXrayStart = findKey(lines, antiCheatStart + 1, lines.size(), "anti-xray", 2);
        }

        setScalar(lines, antiXrayStart, "enabled", "true");
        setScalar(lines, antiXrayStart, "engine-mode", "2");
        setScalar(lines, antiXrayStart, "max-block-height",
                Integer.toString(configuredMaxBlockHeight));
        setScalar(lines, antiXrayStart, "update-radius", "2");
        setScalar(lines, antiXrayStart, "use-permission", "false");
        int antiXrayEnd = sectionEnd(lines, antiXrayStart, 2);
        ensureList(lines, antiXrayStart, antiXrayEnd, "hidden-blocks", HIDDEN_BLOCKS);
        antiXrayEnd = sectionEnd(lines, antiXrayStart, 2);
        ensureList(lines, antiXrayStart, antiXrayEnd, "replacement-blocks", REPLACEMENT_BLOCKS);

        String result = String.join("\n", lines);
        return "\r\n".equals(lineEnding) ? result.replace("\n", "\r\n") : result;
    }

    private static List<String> defaultAntiXray(int maxBlockHeight) {
        List<String> lines = new ArrayList<>(List.of(
                "  anti-xray:",
                "    enabled: true",
                "    engine-mode: 2",
                "    max-block-height: " + maxBlockHeight,
                "    update-radius: 2",
                "    lava-obscures: false",
                "    use-permission: false",
                "    hidden-blocks:"));
        HIDDEN_BLOCKS.forEach(block -> lines.add("      - " + block));
        lines.add("    replacement-blocks:");
        REPLACEMENT_BLOCKS.forEach(block -> lines.add("      - " + block));
        return lines;
    }

    private static void setScalar(List<String> lines, int sectionStart, String key, String value) {
        int sectionEnd = sectionEnd(lines, sectionStart, 2);
        Pattern pattern = Pattern.compile("^( {4})" + Pattern.quote(key) + ":\\s*(.*?)\\s*$");
        for (int i = sectionStart + 1; i < sectionEnd; i++) {
            Matcher matcher = pattern.matcher(lines.get(i));
            if (matcher.matches()) {
                String existing = matcher.group(2);
                String suffix = "";
                int commentStart = existing.indexOf(" #");
                if (commentStart >= 0) {
                    suffix = existing.substring(commentStart);
                    existing = existing.substring(0, commentStart).trim();
                }
                if (existing.startsWith(value) && existing.substring(value.length()).isBlank()) {
                    return;
                }
                lines.set(i, "    " + key + ": " + value + suffix);
                return;
            }
        }
        lines.add(sectionEnd, "    " + key + ": " + value);
    }

    private static void ensureList(
            List<String> lines, int sectionStart, int sectionEnd, String key, List<String> values)
            throws IOException {
        int listStart = findKey(lines, sectionStart + 1, sectionEnd, key, 4);
        if (listStart < 0) {
            List<String> additions = new ArrayList<>();
            additions.add("    " + key + ":");
            values.forEach(value -> additions.add("      - " + value));
            insertLines(lines, sectionEnd, additions);
            return;
        }

        String header = lines.get(listStart);
        String inlineValue = header.substring(header.indexOf(':') + 1).trim();
        if (!inlineValue.isEmpty() && !inlineValue.startsWith("#")) {
            int commentStart = inlineValue.indexOf(" #");
            String suffix = commentStart < 0 ? "" : inlineValue.substring(commentStart);
            String yamlValue = commentStart < 0 ? inlineValue : inlineValue.substring(0, commentStart).trim();
            if (yamlValue.equals("[]") || yamlValue.equals("~") || yamlValue.equalsIgnoreCase("null")) {
                lines.set(listStart, "    " + key + ":" + suffix);
                inlineValue = "";
            } else if (yamlValue.startsWith("[") && yamlValue.endsWith("]")) {
                List<String> existing = parseInlineList(yamlValue.substring(1, yamlValue.length() - 1));
                for (String value : values) {
                    if (!containsNormalized(existing, value)) {
                        existing.add(value);
                    }
                }
                lines.set(listStart, "    " + key + ": [" + String.join(", ", existing) + "]" + suffix);
                return;
            } else {
                throw new IOException("Paper " + key + " uses an unsupported inline YAML value.");
            }
        }

        int listEnd = sectionEnd(lines, listStart, 4);
        List<String> additions = new ArrayList<>();
        for (String value : values) {
            if (!containsListValue(lines, listStart + 1, listEnd, value)) {
                additions.add("      - " + value);
            }
        }
        insertLines(lines, listEnd, additions);
    }

    private static List<String> parseInlineList(String value) throws IOException {
        List<String> items = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if ((character == '"' || character == '\'') && (quote == 0 || quote == character)) {
                quote = quote == 0 ? character : 0;
                current.append(character);
            } else if (character == ',' && quote == 0) {
                addInlineItem(items, current);
            } else {
                current.append(character);
            }
        }
        if (quote != 0) {
            throw new IOException("Paper anti-xray inline list contains an unterminated quote.");
        }
        addInlineItem(items, current);
        return items;
    }

    private static void addInlineItem(List<String> items, StringBuilder item) {
        String value = item.toString().trim();
        if (!value.isEmpty()) {
            items.add(value);
        }
        item.setLength(0);
    }

    private static boolean containsNormalized(List<String> items, String expected) {
        for (String item : items) {
            String normalized = item.replace("\"", "").replace("'", "").toLowerCase();
            if (normalized.startsWith("minecraft:")) {
                normalized = normalized.substring("minecraft:".length());
            }
            if (normalized.equals(expected)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsListValue(List<String> lines, int start, int end, String value) {
        String normalizedValue = value.toLowerCase();
        for (int i = start; i < end; i++) {
            String item = lines.get(i).trim();
            if (!item.startsWith("-")) {
                continue;
            }
            String blockName = item.substring(1).trim().replace("\"", "").replace("'", "")
                    .toLowerCase();
            if (blockName.startsWith("minecraft:")) {
                blockName = blockName.substring("minecraft:".length());
            }
            if (blockName.equals(normalizedValue)) {
                return true;
            }
        }
        return false;
    }

    private static int findKey(List<String> lines, int start, int end, String key, int indent) {
        Pattern pattern = Pattern.compile("^" + " ".repeat(indent) + Pattern.quote(key) + ":\\s*.*$");
        for (int i = start; i < Math.min(end, lines.size()); i++) {
            if (pattern.matcher(lines.get(i)).matches()) {
                return i;
            }
        }
        return -1;
    }

    private static int sectionEnd(List<String> lines, int sectionStart, int indent) {
        for (int i = sectionStart + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || line.stripLeading().startsWith("#")) {
                continue;
            }
            int currentIndent = line.length() - line.stripLeading().length();
            if (currentIndent <= indent) {
                return i;
            }
        }
        return lines.size();
    }

    private static void appendRootSection(List<String> lines, String key) {
        while (!lines.isEmpty() && lines.getLast().isEmpty()) {
            lines.removeLast();
        }
        if (!lines.isEmpty()) {
            lines.add("");
        }
        lines.add(key + ":");
    }

    private static void insertLines(List<String> lines, int index, List<String> additions) {
        lines.addAll(index, additions);
    }

    record InstallResult(boolean available, boolean changed, Path backup, String message) {
    }
}
