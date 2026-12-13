package tv.yahir.puentegamepad;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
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

        TextView title = text("Puente Gamepad Kiwo v1.10", 34, Color.WHITE, true);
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
        Button accessibilityButton = button("Activar stick táctil");
        accessibilityButton.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        buttons.addView(accessibilityButton);
        root.addView(buttons);

        Button configurePpssppButton = button("Configurar PPSSPP (v1.10)");
        configurePpssppButton.setOnClickListener(v -> sendToService(
                BridgeService.ACTION_CONFIGURE_PPSSPP));
        root.addView(configurePpssppButton);
        root.addView(text(
                "\nStick táctil invisible para PPSSPP:\n"
                        + "Pulsa Configurar PPSSPP: la app cierra PPSSPP, respalda ppsspp.ini y "
                        + "activa los controles táctiles con opacidad cero y el stick analógico. "
                        + "Después abre PPSSPP. Activa el servicio de accesibilidad con el botón "
                        + "anterior. Ajusta el centro y el radio "
                        + "de abajo para que coincidan con el stick virtual. Puedes subir la opacidad "
                        + "temporalmente desde PPSSPP para calibrarlo y volverla a 0 al terminar. "
                        + "Si PPSSPP nunca se ha abierto, ábrelo una vez y luego pulsa Configurar.\n",
                18, Color.parseColor("#E7E2FF"), false));
        addStickSetting(root, "Centro horizontal del stick", "center_x", 13, 1, 49);
        addStickSetting(root, "Centro vertical del stick", "center_y", 80, 1, 99);
        addStickSetting(root, "Radio del stick", "radius", 8, 2, 20);

        TextView steps = text(
                "\nComo conectarlo, paso a paso:\n"
                + "1. En la TV: Ajustes > Acerca de > Compilacion, dale OK 7 veces hasta que diga que ya eres desarrollador. "
                + "(Si restableciste la TV, hay que hacerlo otra vez.)\n"
                + "2. En Ajustes > Preferencias del dispositivo > Opciones de desarrollador, prende Depuracion por USB.\n"
                + "3. Deja esta app abierta con el puente iniciado. Si en la TV sale el aviso "
                + "\"Permitir depuracion por USB\", marca permitir siempre y dale Permitir.\n"
                + "4. En tu iPhone, conectado a la misma Wi-Fi que la TV, abre la direccion que sale arriba "
                + "(http://IP-de-la-TV:8765/?v=1.10). Ahi esta el gamepad, como control acostado: "
                + "gira el iPhone a horizontal. Con el engrane de arriba puedes ajustar el tamano "
                + "y la posicion del control; se guarda solo en tu iPhone.\n"
                + "5. Ya conectado, cambia a PPSSPP o a tu juego sin cerrar esta app: el puente sigue corriendo en segundo plano.\n\n"
                + "Version 1.10: configura por ADB ShowTouchControls=True, TouchButtonOpacity=0 y "
                + "ShowAnalogStick=True en PSP/SYSTEM/ppsspp.ini. El stick del telefono arrastra "
                + "el stick tactil virtual de PPSSPP con un toque continuo; ya no simula W/A/S/D "
                + "con pulsaciones. Los botones y "
                + "la cruceta siguen usando ADB.\n\n"
                + "Para que el joystick mueva al personaje en PPSSPP:\n"
                + "1. Abre PPSSPP una vez para que cree su archivo de configuración. Luego ciérralo.\n"
                + "2. Pulsa Configurar PPSSPP; se guardará una copia ppsspp.ini.puente.bak.\n"
                + "3. Abre PPSSPP. Los controles táctiles quedan activos pero invisibles.\n"
                + "4. Ajusta centro horizontal/vertical y radio aquí arriba. Si hace falta, muestra "
                + "temporalmente los controles para alinear el stick y luego vuelve a ocultarlos.\n"
                + "5. Activa el servicio de accesibilidad de Puente Gamepad Kiwo y regresa al juego.\n\n"
                + "Si no conecta:\n"
                + "- Revisa arriba el estado de ADB y el ultimo error; ahi dice el problema real.\n"
                + "- iPhone y TV deben estar en la misma red Wi-Fi (la 2.4G).\n"
                + "- Si la IP de la TV cambio, usa la IP nueva que muestra esta pantalla.\n\n"
                + "Limites honestos: el stick táctil tiene recorrido parcial; su precisión depende "
                + "de la calibración y del manejo de gestos de accesibilidad de la TV. Mantener un "
                + "botón se repite como pulsaciones, y la respuesta es "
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
        // ?v=1.10 obliga a Safari a cargar la pagina nueva tras actualizar,
        // en vez de la guardada en cache de la version anterior.
        sb.append("Abre en tu iPhone:  http://").append(ip).append(":")
                .append(BridgeService.PORT).append("/?v=1.10\n");
        sb.append("ADB: ").append(BridgeState.adbStatus).append("\n");
        sb.append("Stick táctil: ").append(BridgeState.accessibilityStatus).append("\n");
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

    private void addStickSetting(LinearLayout root, String label, String key,
                                 int defaultValue, int min, int max) {
        int value = getSharedPreferences("touch_stick", MODE_PRIVATE)
                .getInt(key, defaultValue);
        TextView valueView = text(label + ": " + value + "%", 17,
                Color.parseColor("#CFC8F5"), true);
        SeekBar seekBar = new SeekBar(this);
        seekBar.setMax(max - min);
        seekBar.setProgress(value - min);
        root.addView(valueView);
        root.addView(seekBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int updated = progress + min;
                valueView.setText(label + ": " + updated + "%");
                int x = getSharedPreferences("touch_stick", MODE_PRIVATE)
                        .getInt("center_x", 13);
                int y = getSharedPreferences("touch_stick", MODE_PRIVATE)
                        .getInt("center_y", 80);
                int radius = getSharedPreferences("touch_stick", MODE_PRIVATE)
                        .getInt("radius", 8);
                if ("center_x".equals(key)) x = updated;
                else if ("center_y".equals(key)) y = updated;
                else radius = updated;
                TouchStickAccessibilityService.setStickConfig(MainActivity.this, x, y, radius);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
