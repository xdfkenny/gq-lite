package net.globalquake.lite;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.globalquake.api.Packet;
import net.globalquake.api.data.station.StationInfoData;
import net.globalquake.api.packets.station.StationsInfoPacket;
import net.globalquake.ui.UISettings;

/**
 * The code the patched classes call. Reached only from GlobalQuake, never run on its own.
 */
public final class Lite {

    /** GlobalQuake ends a station transfer with a packet shorter than this; shorter lists are padded to it. */
    private static final int TRANSFER_TAIL = 64;
    private static final double EARTH_RADIUS_KM = 6371.0;

    private static volatile LiteConfig config;
    private static volatile Path logFile;
    private static final AtomicInteger STATIONS_SEEN = new AtomicInteger();
    private static final AtomicInteger STATIONS_KEPT = new AtomicInteger();
    private static volatile UUID lastIndexing;

    private Lite() {
    }

    static void start(LiteConfig loaded) {
        config = loaded;
        String appdata = System.getenv("APPDATA");
        if (appdata != null) {
            logFile = Paths.get(appdata, "GlobalQuake", "gq-lite.log");
        }
        if (!loaded.unknownKeys().isEmpty()) {
            note("unknown keys in gqlite.properties (ignored): " + String.join(", ", loaded.unknownKeys()));
        }
        if (loaded.reportSeconds > 0) {
            Thread thread = new Thread(Lite::report, "gq-lite cpu report");
            thread.setDaemon(true);
            thread.start();
        }
        if (loaded.returnHome) {
            new ReturnHome(Math.max(1, loaded.homeCheckSeconds) * 1000L).start();
        }
    }

    static LiteConfig config() {
        return config;
    }

    /**
     * Writes the lite values into GlobalQuake's {@code UISettings}.
     *
     * <p>Called from the end of the class initialiser and from the end of {@code load()}, which
     * GlobalQuake also runs when it notices that {@code ui.properties} changed on disk. During
     * the first load {@code instance} is still {@code null}: the values are left alone then,
     * because the constructor saves the file right after loading it and the lite values should
     * not be written there behind the user's back.
     */
    public static void uiSettingsLoaded() {
        LiteConfig cfg = config;
        if (cfg == null || UISettings.instance == null) {
            return;
        }
        try {
            if (cfg.fps > 0) {
                UISettings.fpsIdle = cfg.fps;
            }
            if (cfg.antialiasing != null) {
                UISettings.antialiasing = cfg.antialiasing;
                UISettings.antialiasingClusters = cfg.antialiasing;
                UISettings.antialiasingQuakes = cfg.antialiasing;
                UISettings.antialiasingOldQuakes = cfg.antialiasing;
            }
            if (cfg.cinemaMode != null) {
                UISettings.cinemaModeOnStartup = cfg.cinemaMode;
                UISettings.cinemaModeReenable = cfg.cinemaMode;
            }
            if (cfg.archivedQuakes != null) {
                UISettings.displayArchivedQuakes = cfg.archivedQuakes;
            }
            if (cfg.faults != null) {
                UISettings.displayFaults = cfg.faults;
            }
            if (cfg.hideDeadStations != null) {
                UISettings.hideDeadStations = cfg.hideDeadStations;
            }
            if (cfg.cityIntensities != null) {
                UISettings.displayCityIntensities = cfg.cityIntensities;
            }
            if (cfg.shakemaps != null) {
                UISettings.displayShakemaps = cfg.shakemaps;
            }
            note("settings applied: " + cfg.summary());
        } catch (Throwable t) {
            // A GlobalQuake with different field names: it runs with its own settings.
            note("settings not applied: " + t);
        }
    }

    /**
     * Drops the stations that are too far from home from a station list, so GlobalQuake never
     * builds them, never projects them and never paints them. Everything the server says about
     * earthquakes is untouched: a station list only says where the dots are.
     */
    public static Packet filterStations(Packet packet) {
        LiteConfig cfg = config;
        if (cfg == null || !(packet instanceof StationsInfoPacket info) || cfg.stationMaxKm <= 0) {
            return packet;
        }
        try {
            List<StationInfoData> all = info.stationInfoDataList();
            UUID indexing = info.stationsIndexing();
            if (indexing != null && !indexing.equals(lastIndexing)) {
                lastIndexing = indexing;
                STATIONS_SEEN.set(0);
                STATIONS_KEPT.set(0);
            }
            List<StationInfoData> kept = new ArrayList<>(all.size());
            double homeLat = UISettings.homeLat;
            double homeLon = UISettings.homeLon;
            for (StationInfoData station : all) {
                if (distanceKm(homeLat, homeLon, station.lat(), station.lon()) <= cfg.stationMaxKm) {
                    kept.add(station);
                }
            }
            STATIONS_SEEN.addAndGet(all.size());
            STATIONS_KEPT.addAndGet(kept.size());
            if (kept.size() == all.size()) {
                return packet;
            }
            // The client takes a short list as the end of the whole transfer. A list cut by the
            // distance is padded with stations it already has, which it skips, so the transfer
            // still ends exactly where the server ended it.
            if (all.size() >= TRANSFER_TAIL && !kept.isEmpty()) {
                int base = kept.size();
                for (int i = 0; kept.size() < TRANSFER_TAIL; i++) {
                    kept.add(kept.get(i % base));
                }
            }
            return new StationsInfoPacket(indexing, kept);
        } catch (Throwable t) {
            note("station list not filtered: " + t);
            return packet;
        }
    }

    /** True when the selection ring of this station can end up on screen: only in an event. */
    public static boolean ringVisible(net.globalquake.core.f.b station) {
        return station.a();
    }

    /** Empties the ring so that nothing is drawn from a path projected for an older camera. */
    public static void clearRing(java.awt.geom.Path2D.Float ring) {
        ring.reset();
    }

    /**
     * What GlobalQuake's packet trace gets instead of {@code packet.toString()}. The original
     * builds the whole packet as text for a log level that is off: with eight and a half
     * thousand stations the once-a-second intensity packet is a text of about 600 KB, built on
     * the network thread before the packet may be handled.
     */
    public static String packetName(Object packet) {
        return packet == null ? "null" : packet.getClass().getSimpleName();
    }

    static String stationCounts() {
        return STATIONS_KEPT.get() + "/" + STATIONS_SEEN.get();
    }

    /** Great-circle distance in kilometres. */
    static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dPhi = phi2 - phi1;
        double dLambda = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dPhi / 2) * Math.sin(dPhi / 2)
                + Math.cos(phi1) * Math.cos(phi2) * Math.sin(dLambda / 2) * Math.sin(dLambda / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1.0, Math.sqrt(h)));
    }

    private static void report() {
        com.sun.management.OperatingSystemMXBean os =
                (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        long started = System.nanoTime();
        while (true) {
            try {
                Thread.sleep(config.reportSeconds * 1000L);
            } catch (InterruptedException e) {
                return;
            }
            double load = os.getProcessCpuLoad();
            if (load >= 0) {
                int cores = Runtime.getRuntime().availableProcessors();
                note(String.format("%d s: cpu %.2f cores (%.0f%% of %d), stations %s",
                        (System.nanoTime() - started) / 1_000_000_000L, load * cores, 100 * load, cores,
                        stationCounts()));
            }
        }
    }

    /** One line in GlobalQuake's console (if it has one) and in {@code gqlite.log} in its profile. */
    static void note(String message) {
        String line = "[gq-lite] " + message;
        System.err.println(line);
        Path file = logFile;
        if (file == null) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                    + " " + line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            // The console line has been printed already; the log file is a convenience.
        }
    }
}
