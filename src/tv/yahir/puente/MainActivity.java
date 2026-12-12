package tv.yahir.puentegamepad;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity implements BridgeState.Listener {
    private TextView statusView;
    private Button startStopButton;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#15102E"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(28);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = text("Puente Gamepad Kiwo v1.6", 34, Color.WHITE, true);
        root.addView(title);
        TextView subtitle = text(
                "Convierte tu iPhone en gamepad para esta TV, sin Termux. "
                        + "El puente corre aqui y mete los botones por ADB local.",
                18, Color.parseColor("#CFC8F5"), false);
        root.addView(subtitle);

        statusView = text("", 20, Color.WHITE, false);
        statusView.setPadding(0, dp(20), 0, dp(20));
        root.addView(statusView);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        startStopButton = button("Iniciar puente");
        startStopButton.setOnClickListener(v -> {
            if (BridgeState.serverRunning) {
                sendToService(BridgeService.ACTION_STOP);
            } else {
                sendToService(BridgeService.ACTION_START);
            }
        });
        Button retryAdb = button("Reintentar ADB");
        retryAdb.setOnClickListener(v -> sendToService(BridgeService.ACTION_RETRY_ADB));
        buttons.addView(startStopButton);
        buttons.addView(retryAdb);
        root.addView(buttons);

        TextView steps = text(
                "\nComo conectarlo, paso a paso:\n"
                + "1. En la TV: Ajustes > Acerca de > Compilacion, dale OK 7 veces hasta que diga que ya eres desarrollador. "
                + "(Si restableciste la TV, hay que hacerlo otra vez.)\n"
                + "2. En Ajustes > Preferencias del dispositivo > Opciones de desarrollador, prende Depuracion por USB.\n"
                + "3. Deja esta app abierta con el puente iniciado. Si en la TV sale el aviso "
                + "\"Permitir depuracion por USB\", marca permitir siempre y dale Permitir.\n"
                + "4. En tu iPhone, conectado a la misma Wi-Fi que la TV, abre la direccion que sale arriba "
                + "(http://IP-de-la-TV:8765/?v=1.6). Ahi esta el gamepad, como control acostado: "
                + "gira el iPhone a horizontal. Con el engrane de arriba puedes ajustar el tamano "
                + "y la posicion del control; se guarda solo en tu iPhone.\n"
                + "5. Ya conectado, cambia a PPSSPP o a tu juego sin cerrar esta app: el puente sigue corriendo en segundo plano.\n\n"
                + "Version 1.6: un solo joystick, como el PSP, y la direccion se manda "
                + "sostenida mientras lo dejas empujado, para que el personaje avance parejo "
                + "y no a pulsaciones pequenas. NO hay que volver a mapear nada en PPSSPP: "
                + "las teclas son las mismas (kbd.W/A/S/D en el analogico).\n\n"
                + "Para que el joystick mueva al personaje en PPSSPP:\n"
                + "El stick izquierdo manda teclas propias (W/A/S/D), distintas de la cruceta. "
                + "Solo hay que mapear el analogico una vez, los botones y la cruceta se quedan como estan:\n"
                + "1. En PPSSPP entra a Ajustes > Controles > Asignacion de controles.\n"
                + "2. En \"Analogico arriba\" dale al + y empuja el stick izquierdo hacia arriba. "
                + "Debe aparecer una linea nueva: kbd.W.\n"
                + "3. Igual con las otras tres: Analogico abajo = stick hacia abajo (kbd.S), "
                + "Analogico izquierda = stick a la izquierda (kbd.A) y "
                + "Analogico derecha = stick a la derecha (kbd.D).\n"
                + "4. Si en el analogico quedaron lineas viejas de la cruceta, borralas con el icono "
                + "de bote de basura de cada linea, para que no se peleen con las nuevas.\n"
                + "5. Regresa al juego y empuja el stick: el personaje se debe mover y seguir "
                + "caminando mientras mantengas el stick empujado.\n\n"
                + "Si no conecta:\n"
                + "- Revisa arriba el estado de ADB y el ultimo error; ahi dice el problema real.\n"
                + "- iPhone y TV deben estar en la misma red Wi-Fi (la 2.4G).\n"
                + "- Si la IP de la TV cambio, usa la IP nueva que muestra esta pantalla.\n\n"
                + "Limites honestos: el stick no es analogico de verdad, manda la tecla W/A/S/D "
                + "sostenida a todo o nada (en PPSSPP se mueve como si empujaras el analogico hasta el fondo, "
                + "sin recorrido parcial), mantener un boton se repite como pulsaciones, y la respuesta es "
                + "mas lenta que un control "
                + "Bluetooth fisico. Para jugar en serio, un control Bluetooth emparejado directo a la TV sigue siendo lo mejor.",
                18, Color.parseColor("#E7E2FF"), false);
        root.addView(steps);

        setContentView(scroll);
        startStopButton.requestFocus();
        // Arrancar el puente al abrir la app, para que sea un solo paso.
        sendToService(BridgeService.ACTION_START);
    }

    private void sendToService(String action) {
        Intent i = new Intent(this, BridgeService.class);
        i.setAction(action);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    @Override protected void onResume() {
        super.onResume();
        BridgeState.addListener(this);
        refresh();
    }

    @Override protected void onPause() {
        BridgeState.removeListener(this);
        super.onPause();
    }

    @Override public void onChanged() {
        runOnUiThread(this::refresh);
    }

    private void refresh() {
        if (statusView == null) return;
        String ip = BridgeState.localIp == null || BridgeState.localIp.isEmpty()
                ? BridgeService.detectLocalIp() : BridgeState.localIp;
        StringBuilder sb = new StringBuilder();
        sb.append("Puente: ").append(BridgeState.serverRunning ? "ACTIVO" : "detenido").append("\n");
        if (!BridgeState.serverError.isEmpty()) {
            sb.append("Error del puente: ").append(BridgeState.serverError).append("\n");
        }
        sb.append("IP de esta TV: ").append(ip).append("\n");
        // ?v=1.6 obliga a Safari a cargar la pagina nueva tras actualizar,
        // en vez de la guardada en cache de la version anterior.
        sb.append("Abre en tu iPhone:  http://").append(ip).append(":")
                .append(BridgeService.PORT).append("/?v=1.6\n");
        sb.append("ADB: ").append(BridgeState.adbStatus).append("\n");
        if (!BridgeState.adbError.isEmpty()) {
            sb.append("Error ADB: ").append(BridgeState.adbError).append("\n");
        }
        sb.append("Ultimo evento: ").append(BridgeState.lastEvent).append("\n");
        if (!BridgeState.lastInjection.isEmpty()) {
            sb.append("Ultima inyeccion: ").append(BridgeState.lastInjection).append("\n");
        }
        sb.append("Eventos recibidos: ").append(BridgeState.eventsReceived)
                .append("   Inyectados: ").append(BridgeState.eventsInjected);
        statusView.setText(sb.toString());
        startStopButton.setText(BridgeState.serverRunning ? "Detener puente" : "Iniciar puente");
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(20);
        b.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(16), 0);
        b.setLayoutParams(lp);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
