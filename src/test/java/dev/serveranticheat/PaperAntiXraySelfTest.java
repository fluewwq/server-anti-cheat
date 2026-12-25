package dev.serveranticheat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class PaperAntiXraySelfTest {
    private PaperAntiXraySelfTest() {
    }

    public static void main(String[] args) throws Exception {
        addsPaperDefaultsWithoutDiscardingUnrelatedSettings();
        enablesExistingConfigurationAndPreservesComments();
        rejectsUnsafeHeightAndMergesInlineLists();
        installerCreatesOneBackupAndIsIdempotent();
    }

    private static void addsPaperDefaultsWithoutDiscardingUnrelatedSettings() throws Exception {
        String input = "chunks:\n  autosave: true\n";
        String result = PaperAntiXrayInstaller.merge(input, 320);
        check(result.contains("autosave: true"), "unrelated Paper settings must be preserved");
        check(result.contains("anticheat:\n  anti-xray:\n    enabled: true"),
                "Paper anti-xray path should be added");
        check(result.contains("engine-mode: 2"), "mode 2 obfuscation should be enabled");
        check(result.contains("ancient_debris"), "nether ores should be hidden too");
        check(PaperAntiXrayInstaller.merge(result, 320).equals(result),
                "merge should be idempotent");
    }

    private static void enablesExistingConfigurationAndPreservesComments() throws Exception {
        String input = """
                anticheat:
                  anti-xray:
                    enabled: false # preserve this note
                    engine-mode: 1
                    max-block-height: 64
                    update-radius: 2
                    use-permission: true
                    hidden-blocks:
                      - diamond_ore
                    replacement-blocks:
                      - stone
                chunks:
                  autosave: true
                """;
        String result = PaperAntiXrayInstaller.merge(input, 320);
        check(result.contains("enabled: true # preserve this note"),
                "existing comments should survive managed value updates");
        check(result.contains("engine-mode: 2"), "existing mode should be changed to obfuscation");
        check(result.contains("max-block-height: 320"), "configured height should be applied");
        check(result.contains("use-permission: false"), "bypass should remain disabled");
        check(result.contains("      - diamond_ore"), "configured hidden blocks should be kept");
        check(result.contains("      - ancient_debris"), "missing hidden ores should be merged");
        check(result.contains("      - stone"), "configured replacement blocks should be kept");
        check(result.contains("autosave: true"), "unrelated world settings should be kept");
    }

    private static void rejectsUnsafeHeightAndMergesInlineLists() throws Exception {
        expectIOException(() -> PaperAntiXrayInstaller.merge("anticheat:\n", 63));
        String inlineList = """
                anticheat:
                  anti-xray:
                    hidden-blocks: [diamond_ore]
                """;
        String merged = PaperAntiXrayInstaller.merge(inlineList, 320);
        check(merged.contains("hidden-blocks: [diamond_ore, deepslate_diamond_ore"),
                "existing inline lists should be preserved and merged");
        expectIOException(() -> PaperAntiXrayInstaller.merge("""
                anticheat:
                  anti-xray:
                    hidden-blocks: diamond_ore
                """, 320));
    }

    private static void installerCreatesOneBackupAndIsIdempotent() throws Exception {
        Path directory = Files.createTempDirectory("aegis-xray-test");
        Path configDirectory = Files.createDirectory(directory.resolve("config"));
        Path file = configDirectory.resolve("paper-world-defaults.yml");
        Files.writeString(file, "chunks:\n  autosave: true\n");
        PaperAntiXrayInstaller.InstallResult first = PaperAntiXrayInstaller.install(file, 320);
        check(first.available() && first.changed(), "first install should change the Paper config");
        check(Files.isRegularFile(first.backup()), "install should create an original backup");
        String backup = Files.readString(first.backup());
        PaperAntiXrayInstaller.InstallResult second = PaperAntiXrayInstaller.install(file, 320);
        check(second.available() && !second.changed(), "second install should be idempotent");
        check(Files.readString(first.backup()).equals(backup), "the first backup must not be overwritten");
    }

    private static void expectIOException(ThrowingRunnable operation) throws Exception {
        try {
            operation.run();
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("Expected IOException");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
