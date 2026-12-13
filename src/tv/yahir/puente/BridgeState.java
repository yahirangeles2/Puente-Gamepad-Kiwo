package tv.yahir.puentegamepad;

import java.util.concurrent.CopyOnWriteArrayList;

/** Estado compartido entre el servicio y la pantalla principal. */
public final class BridgeState {
    public interface Listener { void onChanged(); }
    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    public static volatile boolean serverRunning = false;
    public static volatile String serverError = "";
    public static volatile String localIp = "";
    public static volatile String adbStatus = "ADB sin conectar";
    public static volatile String adbError = "";
    public static volatile String accessibilityStatus = "Servicio táctil no activado";
    public static volatile String lastEvent = "(ninguno todavia)";
    public static volatile String lastInjection = "";
    public static volatile long eventsReceived = 0;
    public static volatile long eventsInjected = 0;

    private BridgeState() {}
    public static void addListener(Listener l) { LISTENERS.addIfAbsent(l); }
    public static void removeListener(Listener l) { LISTENERS.remove(l); }
    public static void changed() {
        for (Listener l : LISTENERS) {
            try { l.onChanged(); } catch (Exception ignored) {}
        }
    }
}
