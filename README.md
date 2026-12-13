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
3. Abre PPSSPP una vez para que cree su configuración y luego ciérralo.
4. En Puente Gamepad pulsa "Configurar PPSSPP". Se respalda el INI antes de cambiarlo.
5. Activa "Puente Gamepad Kiwo: stick táctil" en Ajustes de accesibilidad.
6. Abre PPSSPP. Los controles táctiles están habilitados, pero con opacidad cero.
7. En el iPhone, en la misma Wi-Fi, abre `http://IP-de-la-TV:8765/?v=1.10`.

Si la configuración muestra `NO_CONFIG`, el diagnóstico lista las rutas locales
buscadas, incluidas las carpetas de PPSSPP y PPSSPP Gold en `Android/data`.
Si PPSSPP está usando una ubicación privada o un documento SAF (`content://`),
ADB puede no tener permiso para leerla; no se crea ni modifica un INI falso.
