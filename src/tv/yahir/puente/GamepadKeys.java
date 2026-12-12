package tv.yahir.puentegamepad;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Nombre de boton (varias variantes) -> Android KeyEvent code. Sin dependencias Android. */
public final class GamepadKeys {
    private static final Map<String, Integer> MAP = new HashMap<>();
    static {
        put(96, "a", "button_a", "btn_a", "cross");
        put(97, "b", "button_b", "btn_b", "circle");
        put(99, "x", "button_x", "btn_x", "square");
        put(100, "y", "button_y", "btn_y", "triangle");
        put(102, "lb", "l1", "button_l1", "left_bumper", "bumper_left");
        put(103, "rb", "r1", "button_r1", "right_bumper", "bumper_right");
        put(104, "lt", "l2", "button_l2", "left_trigger", "trigger_left");
        put(105, "rt", "r2", "button_r2", "right_trigger", "trigger_right");
        put(106, "l3", "button_thumbl", "left_stick_button", "stick_left");
        put(107, "r3", "button_thumbr", "right_stick_button", "stick_right");
        put(108, "start", "button_start", "menu");
        put(109, "select", "button_select", "back_select", "view", "share");
        put(110, "mode", "button_mode", "guide", "xbox");
        put(19, "dpad_up", "up", "arrow_up", "cruceta_arriba");
        put(20, "dpad_down", "down", "arrow_down", "cruceta_abajo");
        put(21, "dpad_left", "left", "arrow_left", "cruceta_izquierda");
        put(22, "dpad_right", "right", "arrow_right", "cruceta_derecha");
        put(23, "dpad_center", "center", "ok", "enter", "confirmar");
        put(3, "home", "inicio");
        put(4, "back", "atras", "return", "escape");
        put(24, "volume_up", "vol_up", "volumen_arriba");
        put(25, "volume_down", "vol_down", "volumen_abajo");
        put(164, "volume_mute", "mute");
        put(85, "play_pause", "media_play_pause");
        put(82, "menu_key");
        // Sticks con teclas propias, distintas de la cruceta, para que PPSSPP
        // pueda mapear el analogico aparte del D-pad: izquierdo W/A/S/D,
        // derecho I/J/K/L. PPSSPP los registra como kbd.W, kbd.A, etc.
        put(51, "stick_left_up", "key_w", "w");
        put(29, "stick_left_left", "key_a", "a_key");
        put(47, "stick_left_down", "key_s", "s");
        put(32, "stick_left_right", "key_d", "d");
        put(37, "stick_right_up", "key_i", "i");
        put(38, "stick_right_left", "key_j", "j");
        put(39, "stick_right_down", "key_k", "k");
        put(40, "stick_right_right", "key_l", "l");
    }
    private static void put(int code, String... names) {
        for (String n : names) MAP.put(n, code);
    }
    public static String normalize(String s) {
        if (s == null) return "";
        String n = s.trim().toLowerCase(Locale.US)
                .replace('-', '_').replace(' ', '_');
        if (n.startsWith("keycode_")) n = n.substring(8);
        if (n.startsWith("button_") && MAP.containsKey(n)) return n;
        return n;
    }
    /** Devuelve -1 si no se conoce. Acepta tambien un codigo numerico como texto. */
    public static int codeFor(String name) {
        if (name == null) return -1;
        String n = normalize(name);
        Integer c = MAP.get(n);
        if (c != null) return c;
        try {
            int v = Integer.parseInt(n);
            return (v > 0 && v < 1000) ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
