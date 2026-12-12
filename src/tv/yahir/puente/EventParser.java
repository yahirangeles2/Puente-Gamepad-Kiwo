package tv.yahir.puentegamepad;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser tolerante de eventos JSON, sin dependencias.
 * Formato propio (el que usa la pagina servida en /):
 *   {"type":"keydown","key":"a"}
 *   {"type":"keyup","key":"a"}
 *   {"type":"axis","stick":"left","x":0.8,"y":-0.2}
 *   {"type":"axis","axis":"left_x","value":0.8}
 * Variantes aceptadas: action/event en vez de type; button/code/name en vez de key;
 * un arreglo de eventos; o texto plano con el nombre del boton.
 */
public final class EventParser {
    public static final class Event {
        public String type = "";   // keydown | keyup | axis
        public String key = "";
        public String stick = "left";
        public double x = 0, y = 0;
        public boolean hasX = false, hasY = false;
        public String raw = "";
        @Override public String toString() {
            if ("axis".equals(type)) return "axis " + stick + " x=" + fmt(x) + " y=" + fmt(y);
            return type + " " + key;
        }
        private static String fmt(double v) {
            return String.format(Locale.US, "%.2f", v);
        }
    }

    private static final Pattern STR = Pattern.compile(
            "\"(type|action|event|key|button|code|name|stick|axis)\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern NUM = Pattern.compile(
            "\"(x|y|value|code)\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");

    public static List<Event> parse(String body) {
        List<Event> out = new ArrayList<>();
        if (body == null) return out;
        String b = body.trim();
        if (b.isEmpty()) return out;
        if (!b.startsWith("{") && !b.startsWith("[")) {
            // Texto plano: nombre del boton, p. ej. "a" o "dpad_up"
            Event e = new Event();
            e.type = "keydown"; e.key = b; e.raw = b;
            out.add(e);
            return out;
        }
        // Separar objetos de primer nivel (soporta arreglo y {"events":[...]})
        for (String obj : splitObjects(b)) {
            Event e = parseObject(obj);
            if (e != null) out.add(e);
        }
        return out;
    }

    private static List<String> splitObjects(String b) {
        List<String> objs = new ArrayList<>();
        int depth = 0, start = -1;
        boolean inStr = false, esc = false;
        for (int i = 0; i < b.length(); i++) {
            char c = b.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') inStr = true;
            else if (c == '{') { if (depth == 0) start = i; depth++; }
            else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) { objs.add(b.substring(start, i + 1)); start = -1; }
            }
        }
        // Un objeto contenedor {"events":[{...},{...}]} se parte en el contenedor entero;
        // si contiene objetos internos con "type", preferir los internos.
        if (objs.size() == 1 && objs.get(0).contains("\"events\"")) {
            String inner = objs.get(0);
            int lb = inner.indexOf('['), rb = inner.lastIndexOf(']');
            if (lb >= 0 && rb > lb) return splitObjects(inner.substring(lb, rb + 1));
        }
        return objs;
    }

    private static Event parseObject(String obj) {
        Event e = new Event();
        e.raw = obj;
        String axisName = null;
        Double axisValue = null;
        Matcher m = STR.matcher(obj);
        while (m.find()) {
            String k = m.group(1), v = m.group(2);
            switch (k) {
                case "type": case "action": case "event":
                    if (e.type.isEmpty()) e.type = v.trim().toLowerCase(Locale.US);
                    break;
                case "key": case "button": case "name":
                    if (e.key.isEmpty()) e.key = v;
                    break;
                case "code":
                    if (e.key.isEmpty()) e.key = v;
                    break;
                case "stick": e.stick = v.trim().toLowerCase(Locale.US); break;
                case "axis": axisName = v.trim().toLowerCase(Locale.US); break;
            }
        }
        Matcher n = NUM.matcher(obj);
        while (n.find()) {
            double v;
            try { v = Double.parseDouble(n.group(2)); } catch (Exception ex) { continue; }
            switch (n.group(1)) {
                case "x": e.x = v; e.hasX = true; break;
                case "y": e.y = v; e.hasY = true; break;
                case "value": axisValue = v; break;
                case "code": if (e.key.isEmpty()) e.key = String.valueOf((int) v); break;
            }
        }
        if (axisName != null && axisValue != null) {
            e.type = "axis";
            if (axisName.contains("right") || axisName.startsWith("r")) e.stick = "right";
            if (axisName.endsWith("_x") || axisName.endsWith("x")) { e.x = axisValue; e.hasX = true; }
            else if (axisName.endsWith("_y") || axisName.endsWith("y")) { e.y = axisValue; e.hasY = true; }
        }
        // Normalizar tipos
        String t = e.type.replace('-', '_').replace(' ', '_');
        if (t.equals("down") || t.equals("press") || t.equals("pressed") || t.equals("key_down")) t = "keydown";
        else if (t.equals("up") || t.equals("release") || t.equals("released") || t.equals("key_up")) t = "keyup";
        else if (t.equals("stick") || t.equals("joystick") || t.equals("move")) t = "axis";
        e.type = t;
        if (e.type.isEmpty() && !e.key.isEmpty()) e.type = "keydown";
        if (e.type.isEmpty() && (e.hasX || e.hasY)) e.type = "axis";
        if (e.type.isEmpty()) return null;
        if (("keydown".equals(e.type) || "keyup".equals(e.type)) && e.key.isEmpty()) return null;
        return e;
    }
}
