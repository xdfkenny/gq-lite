package net.globalquake.lite;

import java.lang.instrument.Instrumentation;

/**
 * Entry point of the {@code gq-lite} Java agent: GlobalQuake as a plain display of what the
 * server already computed, cheap enough for an old machine.
 *
 * <p>GlobalQuake 1.1.2 does not detect anything itself: clusters and hypocenters arrive from
 * the server, and what loads the machine is painting the map. The agent lowers that load,
 * all of it configurable in {@code gqlite.properties} and all of it optional:
 *
 * <ul>
 *   <li>it writes low-cost values into GlobalQuake's interface settings (frame rate cap, no
 *       cinema mode, no antialiasing, no archived earthquakes on the map);</li>
 *   <li>it drops the stations that are too far from home from the list the server sends, so
 *       they are never built, projected or painted;</li>
 *   <li>it skips the projection of the selection ring of stations that are not in an event,
 *       which GlobalQuake redraws for every station each time the camera moves;</li>
 *   <li>it stops GlobalQuake from turning every received packet into text for a trace log
 *       that is switched off.</li>
 * </ul>
 *
 * <p>Nothing in the GlobalQuake folder is modified and nothing about earthquakes, alerts or
 * sounds is touched: alerts are driven by the list of clusters the server sends, which the
 * agent never filters. If GlobalQuake's bytecode changes the transformer says
 * {@code not patched} and GlobalQuake starts unmodified.
 */
public final class LiteAgent {

    private LiteAgent() {
    }

    public static void premain(String args, Instrumentation inst) {
        try {
            LiteConfig config = LiteConfig.load(args);
            Lite.start(config);
            if (config.enabled) {
                inst.addTransformer(new LiteTransformer(config), false);
                Lite.note("installed: " + config.summary());
            } else {
                Lite.note("disabled in gqlite.properties; GlobalQuake runs unmodified");
            }
        } catch (Throwable t) {
            System.err.println("[gq-lite] failed to install: " + t);
        }
    }

    /** Same hook, for loading the agent into a GlobalQuake that is already running. */
    public static void agentmain(String args, Instrumentation inst) {
        premain(args, inst);
    }
}
