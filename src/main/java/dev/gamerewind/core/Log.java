package dev.gamerewind.core;

/**
 * Tiny logging facade so the core has no hard dependency on Minecraft's log4j (keeps it unit-testable).
 * The mod installs a log4j-backed sink at startup.
 */
public final class Log {
    private Log() {}

    public interface Sink {
        void info(String msg);

        void warn(String msg, Throwable t);

        void error(String msg, Throwable t);
    }

    private static volatile Sink sink = new Sink() {
        @Override
        public void info(String msg) {
            System.out.println("[GameRewind] " + msg);
        }

        @Override
        public void warn(String msg, Throwable t) {
            System.err.println("[GameRewind] WARN " + msg);
            if (t != null) t.printStackTrace();
        }

        @Override
        public void error(String msg, Throwable t) {
            System.err.println("[GameRewind] ERROR " + msg);
            if (t != null) t.printStackTrace();
        }
    };

    public static void install(Sink s) {
        sink = s;
    }

    public static void info(String msg) {
        sink.info(msg);
    }

    public static void warn(String msg) {
        sink.warn(msg, null);
    }

    public static void warn(String msg, Throwable t) {
        sink.warn(msg, t);
    }

    public static void error(String msg, Throwable t) {
        sink.error(msg, t);
    }
}
