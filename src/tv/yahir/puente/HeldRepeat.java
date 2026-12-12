package tv.yahir.puentegamepad;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Estado "mantenido" de botones y sticks, sin dependencias Android (probable en JVM).
 *
 * Antes (v1.2) la pagina repetia el evento cada 150 ms y el puente lo limitaba a
 * 100 ms: PPSSPP veia pulsaciones cortas con huecos y el personaje se movia
 * trabado. Ahora el puente guarda que direcciones/botones estan mantenidos y los
 * repite el mismo en un temporizador firme (cada 60 ms los sticks), asi el
 * jitter de Wi-Fi no se nota. La pagina solo refresca el estado; si deja de
 * refrescar (soltar, cerrar Safari, perder Wi-Fi), el estado expira solo y la
 * repeticion se detiene: nada sigue moviendose despues de soltar.
 *
 * Cada entrada lleva una "generacion": al soltar o cambiar de direccion, las
 * repeticiones ya encoladas con la generacion vieja se descartan al inyectar.
 */
public final class HeldRepeat {
    // Intervalos de repeticion dentro del puente.
    public static final long STICK_INTERVAL_MS = 60;
    public static final long BUTTON_INTERVAL_MS = 60;
    public static final long DPAD_INTERVAL_MS = 90;
    // Retraso inicial antes de repetir un boton mantenido (evita doble toque
    // en menus al tocar normal). Los sticks repiten desde el primer instante.
    public static final long BUTTON_INITIAL_DELAY_MS = 150;
    public static final long DPAD_INITIAL_DELAY_MS = 250;
    // Sin refresco de la pagina, el estado mantenido muere solo.
    public static final long AXIS_TIMEOUT_MS = 350;
    public static final long BUTTON_TIMEOUT_MS = 700;
    public static final double AXIS_THRESHOLD = 0.55;

    public static final class Held {
        public final int code;
        public final String label;
        public final long generation;
        public final long intervalMs;
        public long nextDueMs;
        public long expiresMs;
        Held(int code, String label, long generation, long intervalMs,
             long nextDueMs, long expiresMs) {
            this.code = code;
            this.label = label;
            this.generation = generation;
            this.intervalMs = intervalMs;
            this.nextDueMs = nextDueMs;
            this.expiresMs = expiresMs;
        }
    }

    private final Map<Integer, Held> held = new HashMap<>();
    private long nextGeneration = 1;

    /** Codigos que NO se repiten al mantener: Home/Back/Select/Start/OK/modo/volumen. */
    public static boolean isRepeatableButton(int code) {
        switch (code) {
            case 96: case 97: case 99: case 100:      // A B X Y
            case 102: case 103: case 104: case 105:   // LB RB LT RT
            case 106: case 107:                       // L3 R3
            case 19: case 20: case 21: case 22:       // cruceta
                return true;
            default:
                return false;
        }
    }

    public static boolean isDpad(int code) {
        return code >= 19 && code <= 22;
    }

    /**
     * Boton presionado o refresco de boton mantenido.
     * Devuelve true solo en la primera presion (la que se inyecta de inmediato);
     * los refrescos de la pagina solo extienden la expiracion.
     */
    public synchronized boolean pressButton(int code, String label, long nowMs) {
        Held h = held.get(code);
        if (h != null) {
            h.expiresMs = nowMs + BUTTON_TIMEOUT_MS;
            return false;
        }
        if (!isRepeatableButton(code)) return true; // toque unico, sin estado
        long delay = isDpad(code) ? DPAD_INITIAL_DELAY_MS : BUTTON_INITIAL_DELAY_MS;
        long interval = isDpad(code) ? DPAD_INTERVAL_MS : BUTTON_INTERVAL_MS;
        held.put(code, new Held(code, label, nextGeneration++, interval,
                nowMs + delay, nowMs + BUTTON_TIMEOUT_MS));
        return true;
    }

    /** Boton soltado: deja de repetirse al instante. */
    public synchronized void releaseButton(int code) {
        held.remove(code);
    }

    /**
     * Direcciones activas de un stick segun sus ejes. Izquierdo W/A/S/D,
     * derecho I/J/K/L, distintas de la cruceta. En diagonal devuelve dos.
     */
    public static List<Integer> axisCodes(boolean right, double x, double y,
                                          boolean hasX, boolean hasY) {
        List<Integer> codes = new ArrayList<>(2);
        if (hasX && Math.abs(x) >= AXIS_THRESHOLD) {
            codes.add(GamepadKeys.codeFor(right
                    ? (x > 0 ? "stick_right_right" : "stick_right_left")
                    : (x > 0 ? "stick_left_right" : "stick_left_left")));
        }
        if (hasY && Math.abs(y) >= AXIS_THRESHOLD) {
            // En la pagina, y positivo = hacia abajo.
            codes.add(GamepadKeys.codeFor(right
                    ? (y > 0 ? "stick_right_down" : "stick_right_up")
                    : (y > 0 ? "stick_left_down" : "stick_left_up")));
        }
        return codes;
    }

    private static boolean isStickCode(int code, boolean right) {
        // W/A/S/D = 51/29/47/32 ; I/J/K/L = 37/38/39/40
        if (right) return code == 37 || code == 38 || code == 39 || code == 40;
        return code == 51 || code == 29 || code == 47 || code == 32;
    }

    /**
     * Nuevo estado de un stick. Las direcciones que ya no estan activas se
     * sueltan; las nuevas entran vencidas (se inyectan en el siguiente tick,
     * maximo ~10 ms despues); las que siguen se refrescan. Devuelve los
     * codigos recien activados.
     */
    public synchronized List<Integer> setAxis(boolean right, List<Integer> active,
                                              long nowMs) {
        Set<Integer> want = new HashSet<>(active);
        List<Integer> toRemove = new ArrayList<>();
        for (Integer code : held.keySet()) {
            if (isStickCode(code, right) && !want.contains(code)) toRemove.add(code);
        }
        for (Integer code : toRemove) held.remove(code);
        List<Integer> fresh = new ArrayList<>();
        for (Integer code : want) {
            Held h = held.get(code);
            if (h == null) {
                held.put(code, new Held(code, "stick " + (right ? "right" : "left"),
                        nextGeneration++, STICK_INTERVAL_MS, nowMs,
                        nowMs + AXIS_TIMEOUT_MS));
                fresh.add(code);
            } else {
                h.expiresMs = nowMs + AXIS_TIMEOUT_MS;
            }
        }
        return fresh;
    }

    /**
     * Codigos vencidos para repetir ahora. Avanza su siguiente vencimiento sin
     * rafagas: si el temporizador se atraso, el siguiente queda a un intervalo
     * desde ahora, no se acumulan repeticiones viejas. Lo expirado se borra y
     * no se manda.
     */
    public synchronized List<Held> collectDue(long nowMs) {
        List<Held> due = new ArrayList<>();
        List<Integer> expired = new ArrayList<>();
        for (Held h : held.values()) {
            if (nowMs > h.expiresMs) {
                expired.add(h.code);
            } else if (nowMs >= h.nextDueMs) {
                due.add(h);
                h.nextDueMs = nowMs + h.intervalMs;
            }
        }
        for (Integer code : expired) held.remove(code);
        return due;
    }

    /** ¿Sigue mantenido este codigo con esta generacion? (descarta cola vieja) */
    public synchronized boolean isStillHeld(int code, long generation, long nowMs) {
        Held h = held.get(code);
        return h != null && h.generation == generation && nowMs <= h.expiresMs;
    }

    public synchronized boolean isEmpty() {
        return held.isEmpty();
    }

    public synchronized void clear() {
        held.clear();
    }
}
