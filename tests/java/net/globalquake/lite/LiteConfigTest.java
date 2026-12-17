package net.globalquake.lite;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class LiteConfigTest {
    public static void main(String[] args) throws Exception {
        testDefaults();
        testOverridesAndKeep();
        testUnknownKeys();
        testInvalidInteger();
        System.out.println("LiteConfigTest: ALL PASSED");
    }

    private static void testDefaults() throws Exception {
        Path missing = Files.createTempDirectory("gqlite-test").resolve("does-not-exist.properties");
        LiteConfig cfg = LiteConfig.load(missing.toString());
        assert cfg.enabled : "enabled default should be true";
        assert cfg.fps == 10 : "fps default should be 10";
        assert Boolean.FALSE.equals(cfg.antialiasing);
        assert Boolean.FALSE.equals(cfg.cinemaMode);
        assert cfg.stationMaxKm == 4000;
        assert cfg.skipRings;
        assert cfg.skipPacketTrace;
        assert cfg.returnHome;
        assert cfg.unknownKeys().isEmpty();
    }

    private static void testOverridesAndKeep() throws Exception {
        Path file = Files.createTempFile("gqlite-override", ".properties");
        Files.writeString(file, """
                enabled=keep
                fps=20
                antialiasing=keep
                faults=true
                stationMaxKm=0
                skipRings=false
                """, StandardCharsets.UTF_8);
        LiteConfig cfg = LiteConfig.load(file.toString());
        assert cfg.enabled : "keep on primitive boolean should fall back to default true";
        assert cfg.fps == 20;
        assert cfg.antialiasing == null : "keep on tri-state should be null";
        assert Boolean.TRUE.equals(cfg.faults);
        assert cfg.stationMaxKm == 0;
        assert !cfg.skipRings;
        Files.deleteIfExists(file);
    }

    private static void testUnknownKeys() throws Exception {
        Path file = Files.createTempFile("gqlite-unknown", ".properties");
        Files.writeString(file, "notARealKey=123\n", StandardCharsets.UTF_8);
        LiteConfig cfg = LiteConfig.load(file.toString());
        assert cfg.unknownKeys().contains("notARealKey");
        Files.deleteIfExists(file);
    }

    private static void testInvalidInteger() throws Exception {
        Path file = Files.createTempFile("gqlite-badint", ".properties");
        Files.writeString(file, "fps=-5\n", StandardCharsets.UTF_8);
        boolean threw = false;
        try {
            LiteConfig.load(file.toString());
        } catch (IllegalStateException expected) {
            threw = true;
        }
        Files.deleteIfExists(file);
        assert threw : "negative fps should throw IllegalStateException";
    }
}
