package net.globalquake.lite;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Brings GlobalQuake back to the primary server once it answers again.
 *
 * <p>The client tries the primary server once, when it connects. If it is down it takes the
 * backup server and stays there until the backup fails as well ({@code client.a.a()} and its
 * reconnect service {@code f()}, which only acts on a closed socket). A proxy that restarts,
 * for a deploy or after a crash, thus empties itself of every client for good: on 2026-12-09
 * the laptop showed the public server's 4,583 stations for two hours while the proxy had been
 * back after one minute.
 *
 * <p>Every {@link #CHECK_MS}, while the client is on the backup server, the primary is asked
 * whether it speaks the protocol (the first byte of a Java object stream, which the proxy
 * writes the moment it accepts a socket). When it does, the client's socket is closed for it:
 * its own reconnect service then connects to the primary first, as it always does.
 *
 * <p>GlobalQuake's classes are looked up by name, once they exist: at premain none of them is
 * loaded, and nothing here may load one before GlobalQuake does.
 */
final class ReturnHome {

    static final long CHECK_MS = 60_000;
    private static final int TIMEOUT_MS = 3000;

    private final long checkMs;

    ReturnHome(long checkMs) {
        this.checkMs = checkMs;
    }

    void start() {
        Thread thread = new Thread(this::watch, "gq-lite return home");
        thread.setDaemon(true);
        thread.start();
    }

    private void watch() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        Link link = null;
        while (true) {
            try {
                Thread.sleep(checkMs);
                if (link == null) {
                    link = Link.find(loader);           // GlobalQuake is not up yet: tried again next time
                }
                link.bringBack();
            } catch (Throwable t) {
                // a GlobalQuake with other names inside: the client simply stays where it is
                if (!(t instanceof ClassNotFoundException)) {
                    Lite.note("return to the primary server not checked: " + t);
                }
                link = null;
            }
        }
    }

    /** Where everything needed lives in GlobalQuake; found once, by name. */
    private static final class Link {
        private final Field client;
        private final Method connection;
        private final Field state;
        private final Object backup;
        private final Method close;
        private final Field ip;
        private final Field port;

        private Link(ClassLoader loader) throws ReflectiveOperationException {
            client = Class.forName("net.globalquake.client.h", false, loader).getField("a");
            connection = Class.forName("net.globalquake.client.f", false, loader).getMethod("b");
            Class<?> socket = Class.forName("net.globalquake.client.a", false, loader);
            state = socket.getDeclaredField("g");
            state.setAccessible(true);
            close = socket.getDeclaredMethod("h");
            close.setAccessible(true);
            backup = Class.forName("net.globalquake.client.b", false, loader).getField("d").get(null);
            Class<?> settings = Class.forName("net.globalquake.core.ClientSettings", false, loader);
            ip = settings.getField("primaryServerIP");
            port = settings.getField("primaryServerPORT");
        }

        static Link find(ClassLoader loader) throws ReflectiveOperationException {
            return new Link(loader);
        }

        void bringBack() throws Exception {
            Object running = client.get(null);
            if (running == null) {
                return;
            }
            Object link = connection.invoke(running);
            if (link == null || state.get(link) != backup) {
                return;                                 // not connected, connecting, or already home
            }
            String host = (String) ip.get(null);
            Object number = port.get(null);
            if (host == null || number == null || !speaksTheProtocol(host, ((Number) number).intValue())) {
                return;
            }
            close.invoke(link);
            Lite.note("the primary server answers again: left the backup server for " + host + ":" + number);
            Thread.sleep(20_000);                       // its reconnect service takes a moment; don't get in its way
        }
    }

    /** True when something on that port starts a Java object stream, as the proxy does on accept. */
    static boolean speaksTheProtocol(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
            socket.setSoTimeout(TIMEOUT_MS);
            return socket.getInputStream().read() == 0xAC;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
