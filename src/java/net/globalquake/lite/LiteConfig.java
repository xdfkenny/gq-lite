package net.globalquake.lite;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * What the agent changes, read from {@code gqlite.properties} next to GlobalQuake's own
 * settings ({@code %APPDATA%\GlobalQuake}).
 *
 * <p>Every key is optional. A {@code keep} value leaves that GlobalQuake setting alone, so a
 * machine can take only the parts it needs; the defaults are the ones that made the old
 * Core 2 laptop stop pegging both cores.
 */
final class LiteConfig {

    /** {@code true} unless the file says otherwise: {@code false} leaves GlobalQuake untouched. */
    final boolean enabled;
    /** Cap for GlobalQuake's frame rate, {@code 0} leaves it. */
    final int fps;
    /** Antialiasing of stations, clusters, earthquakes and archived earthquakes. */
    final Boolean antialiasing;
    /** Cinema mode (start-up and the automatic re-enable after ten idle seconds). */
    final Boolean cinemaMode;
    /** Archived earthquakes drawn on the map. */
    final Boolean archivedQuakes;
    /** Fault lines layer. */
    final Boolean faults;
    /** Stations that are not delivering data. */
    final Boolean hideDeadStations;
    /** Intensity printed next to each city while an earthquake is on screen. */
    final Boolean cityIntensities;
    /** Shakemaps. */
    final Boolean shakemaps;
    /** Stations farther than this from home are never created, {@code 0} keeps them all. */
    final int stationMaxKm;
    /** Skip the projection of the selection ring of stations that are not in an event. */
    final boolean skipRings;
    /** Skip turning every received packet into text for a trace log that is switched off. */
    final boolean skipPacketTrace;
    /** Leave the backup server for the primary one as soon as that answers again. */
    final boolean returnHome;
    /** Seconds between those looks at the primary server. */
    final int homeCheckSeconds;
    /** Seconds between the CPU lines in the log, {@code 0} logs nothing. */
    final int reportSeconds;

    private final Path file;
    private final List<String> unknown;

    private LiteConfig(Path file, Properties p, List<String> unknown) {
        this.file = file;
        this.unknown = unknown;
        enabled = boolPrimitive(p, "enabled", true);
        fps = integer(p, "fps", 10);
        antialiasing = bool(p, "antialiasing", Boolean.FALSE);
        cinemaMode = bool(p, "cinemaMode", Boolean.FALSE);
        archivedQuakes = bool(p, "archivedQuakes", Boolean.FALSE);
        faults = bool(p, "faults", null);
        hideDeadStations = bool(p, "hideDeadStations", Boolean.TRUE);
        cityIntensities = bool(p, "cityIntensities", null);
        shakemaps = bool(p, "shakemaps", null);
        stationMaxKm = integer(p, "stationMaxKm", 4000);
        skipRings = boolPrimitive(p, "skipRings", true);
        skipPacketTrace = boolPrimitive(p, "skipPacketTrace", true);
        returnHome = boolPrimitive(p, "returnHome", true);
        homeCheckSeconds = integer(p, "homeCheckSeconds", 60);
        reportSeconds = integer(p, "reportSeconds", 60);
    }

    static LiteConfig load(String args) {
        Path file = null;
        String override = System.getProperty("gqlite.config");
        if (override != null && !override.isBlank()) {
            file = Paths.get(override);
        } else if (args != null && !args.isBlank()) {
            file = Paths.get(args);
        } else {
            String appdata = System.getenv("APPDATA");
            if (appdata != null) {
                file = Paths.get(appdata, "GlobalQuake", "gqlite.properties");
            }
        }
        Properties p = new Properties();
        List<String> unknown = new ArrayList<>();
        boolean exists = file != null && Files.isRegularFile(file);
        if (exists) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(reader);
            } catch (IOException e) {
                throw new IllegalStateException("cannot read " + file + ": " + e);
            }
        }
        for (String key : p.stringPropertyNames()) {
            if (!KNOWN.contains(key)) {
                unknown.add(key);
            }
        }
        return new LiteConfig(file, p, unknown);
    }

    /** The settings that will be written into GlobalQuake's {@code UISettings}, as text. */
    String summary() {
        List<String> parts = new ArrayList<>();
        parts.add("fps=" + (fps > 0 ? fps : "keep"));
        parts.add("antialiasing=" + text(antialiasing));
        parts.add("cinemaMode=" + text(cinemaMode));
        parts.add("archivedQuakes=" + text(archivedQuakes));
        parts.add("faults=" + text(faults));
        parts.add("hideDeadStations=" + text(hideDeadStations));
        parts.add("cityIntensities=" + text(cityIntensities));
        parts.add("shakemaps=" + text(shakemaps));
        parts.add("stationMaxKm=" + stationMaxKm);
        parts.add("skipRings=" + skipRings);
        parts.add("skipPacketTrace=" + skipPacketTrace);
        parts.add("returnHome=" + returnHome);
        return String.join(", ", parts) + (file == null ? " (defaults)" : " [" + file + "]");
    }

    List<String> unknownKeys() {
        return unknown;
    }

    private static String text(Boolean value) {
        return value == null ? "keep" : value.toString();
    }

    private static final List<String> KNOWN = List.of("enabled", "fps", "antialiasing", "cinemaMode", "archivedQuakes",
            "faults", "hideDeadStations", "cityIntensities", "shakemaps", "stationMaxKm", "skipRings",
            "skipPacketTrace", "returnHome", "homeCheckSeconds", "reportSeconds");

    private static boolean boolPrimitive(Properties p, String key, boolean fallback) {
        Boolean val = bool(p, key, fallback);
        return val == null ? fallback : val;
    }

    /** {@code keep} (or an empty value) gives {@code null}: GlobalQuake's own value stays. */
    private static Boolean bool(Properties p, String key, Boolean fallback) {
        String raw = p.getProperty(key);
        if (raw == null) {
            return fallback;
        }
        raw = raw.trim();
        if (raw.equalsIgnoreCase("keep") || raw.isEmpty()) {
            return null;
        }
        if (raw.equalsIgnoreCase("true") || raw.equalsIgnoreCase("false")) {
            return Boolean.parseBoolean(raw);
        }
        throw new IllegalStateException(key + ": expected true, false or keep, got '" + raw + "'");
    }

    private static int integer(Properties p, String key, int fallback) {
        String raw = p.getProperty(key);
        if (raw == null) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            if (value < 0) {
                throw new NumberFormatException("negative");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalStateException(key + ": expected a number of 0 or more, got '" + raw + "'");
        }
    }
}
