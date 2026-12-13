# Puente Gamepad Kiwo

Convierte un iPhone en gamepad para una Kiwo KWTV50 (Android TV), sin Termux.

La app corre en la TV, sirve la pagina del mando en el puerto 8765 y mete los
botones por ADB local (127.0.0.1:5555). El stick del iPhone controla el stick
tactil virtual de PPSSPP con un gesto continuo de accesibilidad; los controles
tactiles de PPSSPP pueden dejarse activos con opacidad cero. La cruceta y los
botones A/B/X/Y, LB/RB, LT/RT, Select/Start y Home/Atras siguen usando ADB.

## Compilar

Necesitas Android 8.0 o posterior en la TV, el SDK de Android (build-tools 34,
plataforma android-34) y JDK 17.

```bash
./build.sh
```

El APK queda en `~/workspace/your_files/puente-gamepad-kiwo/` segun build.sh;
ajusta OUT_DIR si compilas en otra maquina.

## Uso

1. En la TV activa Opciones de desarrollador y Depuracion por USB.
2. Instala el APK y abre la app; deja el puente iniciado.
3. En la TV, abre Ajustes de accesibilidad y activa "Puente Gamepad Kiwo: stick táctil".
4. En PPSSPP activa los controles táctiles y el stick analógico; ajusta la opacidad a 0
   para ocultarlos. Los controles deben seguir habilitados para recibir el gesto.
5. Si hace falta, muestra temporalmente los controles y calibra centro/radio desde la app.
6. En el iPhone, en la misma Wi-Fi, abre `http://IP-de-la-TV:8765/?v=1.7`.
