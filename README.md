# Puente Gamepad Kiwo

Convierte un iPhone en gamepad para una Kiwo KWTV50 (Android TV), sin Termux.

La app corre en la TV, sirve la pagina del mando en el puerto 8765 y mete los
botones por ADB local (127.0.0.1:5555). Un solo joystick, como el PSP:
W/A/S/D para el analogico en PPSSPP, cruceta y botones A/B/X/Y, LB/RB, LT/RT,
Select/Start, Home/Atras. Tamano y posicion ajustables desde el iPhone.

## Compilar

Necesitas el SDK de Android (build-tools 34, plataforma android-34) y JDK 17.

```bash
./build.sh
```

El APK queda en `~/workspace/your_files/puente-gamepad-kiwo/` segun build.sh;
ajusta OUT_DIR si compilas en otra maquina.

## Uso

1. En la TV activa Opciones de desarrollador y Depuracion por USB.
2. Instala el APK y abre la app; deja el puente iniciado.
3. En el iPhone, en la misma Wi-Fi, abre `http://IP-de-la-TV:8765/?v=1.6`.
4. En PPSSPP mapea el analogico a kbd.W/S/A/D y L/R con LB/RB.
