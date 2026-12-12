package tv.yahir.puentegamepad;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Servicio en primer plano: servidor HTTP en el puerto 8765 + inyeccion por ADB local.
 * GET /        -> pagina del gamepad (assets/gamepad.html)
 * GET /ping    -> {"ok":true,...}
 * POST /events -> eventos JSON keydown/keyup/axis
 */
public class BridgeService extends Service {
    public static final String ACTION_START = "tv.yahir.puentegamepad.START";
    public static final String ACTION_STOP = "tv.yahir.puentegamepad.STOP";
    public static final String ACTION_RETRY_ADB = "tv.yahir.puentegamepad.RETRY_ADB";
    public static final int PORT = 8765;
    private static final String CHANNEL_ID = "puente_gamepad";
    private static final int NOTIF_ID = 8765;

    private ServerSocket serverSocket;
    private Thread serverThread;
    private ExecutorService clientPool;
    private Thread injectorThread;
    private Thread repeaterThread;
    // Cola corta a proposito: si ADB se atrasa, se tira lo viejo en vez de
    // acumular un retraso que siga moviendo al personaje tras soltar.
    private final BlockingQueue<Inject> injectQueue = new ArrayBlockingQueue<>(16);
    private final HeldRepeat heldRepeat = new HeldRepeat();
    // v1.6: el joystick se manda SOSTENIDO, no a toques. Por cada direccion
    // activa corre en el shell de la TV un ciclo en segundo plano que mantiene
    // la tecla apretada (input keyevent --longpress en ciclo)
    // mientras exista su archivo bandera; al soltar se borra la bandera y el
    // ciclo termina. Asi PPSSPP ve la tecla presionada sin huecos y el
    // personaje avanza parejo, no a pulsaciones pequenas.
    private final Map<Integer, String> stickLoopFiles = new HashMap<>();
    private volatile long lastAxisRefreshMs = 0;
    private long stickLoopSeq = 0;

    /** Comando a inyectar. Las repeticiones llevan codigo+generacion para
     *  poder descartarlas si el boton/stick ya se solto antes de inyectar. */
    private static final class Inject {
        final String cmd;                 // toque unico ya armado, o null si es repeticion
        final List<HeldRepeat.Held> repeats; // repeticiones mantenidas, o null si es toque
        final long enqueuedMs;
        Inject(String cmd) { this.cmd = cmd; this.repeats = null; this.enqueuedMs = System.currentTimeMillis(); }
        Inject(List<HeldRepeat.Held> repeats) { this.cmd = null; this.repeats = repeats; this.enqueuedMs = System.currentTimeMillis(); }
    }
    private AdbClient adb;
    private PowerManager.WakeLock wakeLock;
    private byte[] gamepadHtml;
    private volatile boolean running = false;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        adb = new AdbClient(getFilesDir(), (status, error) -> {
            BridgeState.adbStatus = status;
            BridgeState.adbError = error == null ? "" : error;
            BridgeState.changed();
        });
        try (InputStream is = getAssets().open("gamepad.html")) {
            gamepadHtml = readAll(is);
        } catch (IOException e) {
            gamepadHtml = ("<!doctype html><meta charset=utf-8><title>Puente Gamepad Kiwo</title>"
                    + "<p>No se pudo cargar la pagina del gamepad: " + e.getMessage() + "</p>")
                    .getBytes(StandardCharsets.UTF_8);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopBridge();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        startForegroundWithNotification();
        if (!running) startBridge();
        if (ACTION_RETRY_ADB.equals(action)) {
            adb.disconnect();
            adb.connect();
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        stopBridge();
        super.onDestroy();
    }

    private void startForegroundWithNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null
                && nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, "Puente Gamepad Kiwo", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String ip = detectLocalIp();
        BridgeState.localIp = ip;
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle("Puente Gamepad Kiwo activo")
                .setContentText("Abre http://" + ip + ":" + PORT + "/ en tu iPhone")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private synchronized void startBridge() {
        running = true;
        BridgeState.localIp = detectLocalIp();
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "puente:gamepad");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Exception ignored) {}

        clientPool = Executors.newCachedThreadPool();
        injectorThread = new Thread(this::injectorLoop, "injector");
        injectorThread.setDaemon(true);
        injectorThread.start();
        repeaterThread = new Thread(this::repeaterLoop, "repeater");
        repeaterThread.setDaemon(true);
        repeaterThread.start();

        serverThread = new Thread(() -> {
            try {
                serverSocket = new ServerSocket(PORT);
                BridgeState.serverRunning = true;
                BridgeState.serverError = "";
                BridgeState.localIp = detectLocalIp();
                BridgeState.changed();
                adb.connect();
                while (running) {
                    Socket client = serverSocket.accept();
                    clientPool.execute(() -> handleClient(client));
                }
            } catch (IOException e) {
                if (running) {
                    BridgeState.serverRunning = false;
                    BridgeState.serverError = "No se pudo abrir el puerto " + PORT + ": " + e.getMessage();
                    BridgeState.changed();
                }
            }
        }, "http-server");
        serverThread.setDaemon(true);
        serverThread.start();
    }

    private synchronized void stopBridge() {
        running = false;
        heldRepeat.clear();
        injectQueue.clear();
        stopAllStickLoopsDirect();
        BridgeState.serverRunning = false;
        BridgeState.changed();
        try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) {}
        serverSocket = null;
        if (clientPool != null) clientPool.shutdownNow();
        if (adb != null) adb.disconnect();
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
    }

    // ---------- Inyeccion ----------
    private void injectorLoop() {
        while (running) {
            Inject inject;
            try {
                inject = injectQueue.poll(500, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                continue;
            }
            if (inject == null) continue;
            String cmd = inject.cmd;
            if (cmd == null) {
                // Repeticion mantenida: solo inyectar lo que sigue mantenido
                // con la misma generacion y no llego tarde. Lo soltado o
                // viejo se descarta, nunca se inyecta tras soltar.
                long now = System.currentTimeMillis();
                if (now - inject.enqueuedMs > 150) continue;
                StringBuilder sb = new StringBuilder();
                for (HeldRepeat.Held h : inject.repeats) {
                    if (!heldRepeat.isStillHeld(h.code, h.generation, now)) continue;
                    if (sb.length() > 0) sb.append(';');
                    sb.append("input keyevent ").append(h.code);
                }
                if (sb.length() == 0) continue;
                // Varios codigos en un solo envio shell, separados por ';':
                // es sintaxis del shell de Android de siempre, no depende de
                // la version (a diferencia de --longpress, que no se usa).
                cmd = sb.toString();
            }
            if (!adb.isShellReady()) {
                adb.connect();
                // Esperar un poco a que la sesion ADB este lista (p. ej. tras aceptar el aviso)
                for (int i = 0; i < 20 && running && !adb.isShellReady(); i++) {
                    try { Thread.sleep(250); } catch (InterruptedException ignored) {}
                }
            }
            boolean ok = adb.sendShell(cmd);
            if (ok) {
                BridgeState.eventsInjected += cmd.split(";").length;
                BridgeState.lastInjection = "OK por ADB: " + cmd;
            } else {
                // Respaldo honesto: intentar como app normal. Normalmente Android lo
                // rechaza porque inyectar eventos requiere permiso de shell; el error
                // queda visible en pantalla, no se finge exito.
                String err = tryLocalInput(cmd);
                BridgeState.lastInjection = "No se pudo inyectar (" + cmd + "). ADB: "
                        + BridgeState.adbStatus + ". Respaldo local: " + err;
            }
            BridgeState.changed();
        }
    }

    private String tryLocalInput(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(cmd.split(" "));
            boolean done = p.waitFor(2, TimeUnit.SECONDS);
            if (!done) { p.destroy(); return "sin respuesta"; }
            String err = new String(readAll(p.getErrorStream()), StandardCharsets.UTF_8).trim();
            return "codigo " + p.exitValue() + (err.isEmpty() ? "" : " - " + err);
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        }
    }

    private void enqueueTap(int code, String label) {
        offerInject(new Inject("input keyevent " + code));
        BridgeState.lastEvent = label + " -> input keyevent " + code;
    }

    private void offerInject(Inject inject) {
        if (injectQueue.offer(inject)) return;
        // Cola llena: tirar primero una repeticion vieja; si no hay, lo mas viejo.
        for (Inject queued : injectQueue) {
            if (queued.repeats != null && injectQueue.remove(queued)) break;
        }
        if (!injectQueue.offer(inject)) {
            injectQueue.poll();
            injectQueue.offer(inject);
        }
    }

    /**
     * Temporizador de repeticion dentro del puente: cada 10 ms revisa que
     * botones/direcciones mantenidas vencieron (sticks cada 60 ms, botones de
     * juego cada 60 ms tras 150 ms, cruceta cada 90 ms tras 250 ms) y los
     * encola en un solo lote. Si ya hay una repeticion esperando en la cola,
     * este tick se salta: nunca se acumula retraso.
     */
    private void repeaterLoop() {
        while (running) {
            try { Thread.sleep(10); } catch (InterruptedException ignored) {}
            if (!running) continue;
            // Si la pagina dejo de refrescar el eje (solto, cerro Safari o
            // perdio Wi-Fi), apagar los ciclos sostenidos del joystick.
            synchronized (stickLoopFiles) {
                if (!stickLoopFiles.isEmpty()
                        && System.currentTimeMillis() - lastAxisRefreshMs > 600) {
                    for (String f : stickLoopFiles.values()) {
                        offerInject(new Inject("rm -f " + f));
                    }
                    stickLoopFiles.clear();
                }
            }
            if (heldRepeat.isEmpty()) continue;
            List<HeldRepeat.Held> due = heldRepeat.collectDue(System.currentTimeMillis());
            if (due.isEmpty()) continue;
            boolean repeatPending = false;
            for (Inject queued : injectQueue) {
                if (queued.repeats != null) { repeatPending = true; break; }
            }
            if (repeatPending) continue; // ADB atrasado: tirar este tick, no encolar
            offerInject(new Inject(new ArrayList<>(due)));
        }
    }


    /** Arranca/apaga los ciclos sostenidos del joystick segun direcciones activas. */
    private void updateStickLoops(List<Integer> active, long nowMs) {
        lastAxisRefreshMs = nowMs;
        Set<Integer> want = new HashSet<>(active);
        synchronized (stickLoopFiles) {
            List<Integer> toStop = new ArrayList<>();
            for (Integer code : stickLoopFiles.keySet()) {
                if (!want.contains(code)) toStop.add(code);
            }
            for (Integer code : toStop) {
                offerInject(new Inject("rm -f " + stickLoopFiles.remove(code)));
            }
            for (Integer code : want) {
                if (stickLoopFiles.containsKey(code)) continue;
                String file = "/data/local/tmp/puente_stick_" + code + "_"
                        + (++stickLoopSeq) + "_" + nowMs;
                stickLoopFiles.put(code, file);
                // Ciclo en segundo plano en el shell de la TV: mantiene la
                // tecla apretada con --longpress vuelta tras vuelta sin
                // huecos. NO usar --duration: en esta Kiwo no existe y el
                // comando lo tomaba como tecla desconocida (PPSSPP lo
                // registro como kbd.00?). Tope de vueltas para que ningun
                // ciclo quede huerfano para siempre.
                String cmd = "touch " + file + "; (i=0; while [ -f " + file
                        + " ] && [ $i -lt 10000 ]; do input keyevent " + code
                        + "; i=$((i+1)); sleep 0.05; done; rm -f " + file + ") &";
                offerInject(new Inject(cmd));
                BridgeState.lastEvent = "joystick sostenido -> keyevent " + code;
            }
        }
    }

    private void stopAllStickLoopsDirect() {
        synchronized (stickLoopFiles) {
            if (stickLoopFiles.isEmpty()) return;
            StringBuilder sb = new StringBuilder("rm -f");
            for (String f : stickLoopFiles.values()) sb.append(' ').append(f);
            stickLoopFiles.clear();
            if (adb != null) adb.sendShell(sb.toString());
        }
    }

    private void handleEvent(EventParser.Event e) {
        BridgeState.eventsReceived++;
        long now = System.currentTimeMillis();
        if ("keydown".equals(e.type)) {
            int code = GamepadKeys.codeFor(e.key);
            if (code < 0) {
                BridgeState.lastEvent = "keydown " + e.key + " (boton no reconocido)";
            } else if (heldRepeat.pressButton(code, GamepadKeys.normalize(e.key), now)) {
                // Primera presion: inyectar ya. Los refrescos de la pagina
                // mientras se mantiene solo extienden el estado mantenido.
                enqueueTap(code, "keydown " + GamepadKeys.normalize(e.key));
            }
        } else if ("keyup".equals(e.type)) {
            int code = GamepadKeys.codeFor(e.key);
            if (code >= 0) heldRepeat.releaseButton(code);
            BridgeState.lastEvent = "keyup " + GamepadKeys.normalize(e.key);
        } else if ("axis".equals(e.type)) {
            BridgeState.lastEvent = e.toString();
            // v1.6: un solo joystick (el izquierdo, como el PSP). El derecho
            // ya no existe en la pagina; si llegara un eje derecho viejo, se ignora.
            if (!"right".equals(e.stick)) {
                List<Integer> active = HeldRepeat.axisCodes(false, e.x, e.y, e.hasX, e.hasY);
                updateStickLoops(active, now);
            }
        } else {
            BridgeState.lastEvent = e.toString();
        }
        BridgeState.changed();
    }

    // ---------- HTTP ----------
    private void handleClient(Socket client) {
        try {
            client.setSoTimeout(10000);
            InputStream is = client.getInputStream();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(is, StandardCharsets.UTF_8));
            String requestLine = reader.readLine();
            if (requestLine == null) { client.close(); return; }
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0].toUpperCase(Locale.US) : "";
            String path = parts.length > 1 ? parts[1] : "/";
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);

            int contentLength = 0;
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0 && line.substring(0, colon).trim()
                        .equalsIgnoreCase("Content-Length")) {
                    try { contentLength = Integer.parseInt(line.substring(colon + 1).trim()); }
                    catch (NumberFormatException ignored) {}
                }
            }
            String body = "";
            if (contentLength > 0) {
                char[] buf = new char[Math.min(contentLength, 65536)];
                int read = 0;
                while (read < buf.length) {
                    int n = reader.read(buf, read, buf.length - read);
                    if (n < 0) break;
                    read += n;
                }
                body = new String(buf, 0, read);
            }

            OutputStream os = client.getOutputStream();
            if ("OPTIONS".equals(method)) {
                respond(os, 204, "text/plain", new byte[0]);
            } else if ("GET".equals(method) && ("/".equals(path) || "/index.html".equals(path))) {
                respond(os, 200, "text/html; charset=utf-8", gamepadHtml);
            } else if ("GET".equals(method) && "/ping".equals(path)) {
                String json = "{\"ok\":true,\"app\":\"Puente Gamepad Kiwo\",\"version\":\"1.6\",\"port\":" + PORT
                        + ",\"ip\":\"" + BridgeState.localIp + "\""
                        + ",\"adbConnected\":" + adb.isConnected()
                        + ",\"adbShellReady\":" + adb.isShellReady()
                        + ",\"adbStatus\":\"" + jsonEscape(BridgeState.adbStatus) + "\""
                        + ",\"eventsReceived\":" + BridgeState.eventsReceived
                        + ",\"eventsInjected\":" + BridgeState.eventsInjected + "}";
                respond(os, 200, "application/json", json.getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method)
                    && ("/events".equals(path) || "/event".equals(path) || "/key".equals(path))) {
                List<EventParser.Event> events = EventParser.parse(body);
                for (EventParser.Event e : events) handleEvent(e);
                String json = "{\"ok\":true,\"accepted\":" + events.size()
                        + ",\"adbShellReady\":" + adb.isShellReady() + "}";
                respond(os, 200, "application/json", json.getBytes(StandardCharsets.UTF_8));
            } else {
                respond(os, 404, "application/json",
                        "{\"ok\":false,\"error\":\"ruta no encontrada\"}"
                                .getBytes(StandardCharsets.UTF_8));
            }
            os.flush();
            client.close();
        } catch (Exception ignored) {
            try { client.close(); } catch (IOException ignored2) {}
        }
    }

    private void respond(OutputStream os, int code, String contentType, byte[] body)
            throws IOException {
        String status = code == 200 ? "200 OK" : code == 204 ? "204 No Content" : "404 Not Found";
        String headers = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
                + "Access-Control-Allow-Headers: Content-Type\r\n"
                + "Access-Control-Allow-Private-Network: true\r\n"
                // Sin cache: al actualizar la app, Safari debe cargar la
                // pagina nueva del gamepad, no la guardada de la version anterior.
                + "Cache-Control: no-cache, no-store, must-revalidate\r\n"
                + "Pragma: no-cache\r\n"
                + "Expires: 0\r\n"
                + "Connection: close\r\n\r\n";
        os.write(headers.getBytes(StandardCharsets.UTF_8));
        if (body.length > 0) os.write(body);
    }

    private static String jsonEscape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    public static String detectLocalIp() {
        String fallback = "";
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        String ip = a.getHostAddress();
                        if (ip.startsWith("192.168.")) return ip;
                        if (fallback.isEmpty()) fallback = ip;
                    }
                }
            }
        } catch (Exception ignored) {}
        return fallback.isEmpty() ? "192.168.1.6" : fallback;
    }
}
