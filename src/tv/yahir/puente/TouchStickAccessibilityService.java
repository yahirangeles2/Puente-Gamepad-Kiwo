package tv.yahir.puentegamepad;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

public final class TouchStickAccessibilityService extends AccessibilityService {
    private static final String PREFS = "touch_stick";
    private static final String PREF_X = "center_x";
    private static final String PREF_Y = "center_y";
    private static final String PREF_RADIUS = "radius";
    private static final int DEFAULT_X = 13;
    private static final int DEFAULT_Y = 80;
    private static final int DEFAULT_RADIUS = 8;
    private static final long SEGMENT_MS = 90;

    private static volatile TouchStickAccessibilityService instance;
    private static volatile int centerXPercent = DEFAULT_X;
    private static volatile int centerYPercent = DEFAULT_Y;
    private static volatile int radiusPercent = DEFAULT_RADIUS;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private GestureDescription.StrokeDescription continuingStroke;
    private GestureDescription.StrokeDescription pendingStroke;
    private float lastX;
    private float lastY;
    private float requestedX;
    private float requestedY;
    private float pendingEndX;
    private float pendingEndY;
    private boolean requestedDown;
    private boolean dispatchPending;

    public static boolean isConnected() {
        return instance != null;
    }

    public static void setStickConfig(android.content.Context context,
                                      int xPercent, int yPercent, int radius) {
        centerXPercent = clamp(xPercent, 1, 49);
        centerYPercent = clamp(yPercent, 1, 99);
        radiusPercent = clamp(radius, 2, 20);
        SharedPreferences.Editor editor = context.getSharedPreferences(
                PREFS, android.content.Context.MODE_PRIVATE).edit();
        editor.putInt(PREF_X, centerXPercent);
        editor.putInt(PREF_Y, centerYPercent);
        editor.putInt(PREF_RADIUS, radiusPercent);
        editor.apply();
    }

    public static void updateStick(boolean down, double x, double y) {
        TouchStickAccessibilityService service = instance;
        if (service != null) {
            service.mainHandler.post(() -> service.setRequestedAxis(down, x, y));
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        centerXPercent = prefs.getInt(PREF_X, DEFAULT_X);
        centerYPercent = prefs.getInt(PREF_Y, DEFAULT_Y);
        radiusPercent = prefs.getInt(PREF_RADIUS, DEFAULT_RADIUS);
        BridgeState.accessibilityStatus = "Servicio táctil conectado";
        BridgeState.changed();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
        releaseStick();
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        releaseStick();
        if (instance == this) instance = null;
        BridgeState.accessibilityStatus = "Servicio táctil desconectado";
        BridgeState.changed();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        releaseStick();
        if (instance == this) instance = null;
        BridgeState.accessibilityStatus = "Servicio táctil desconectado";
        BridgeState.changed();
        super.onDestroy();
    }

    private void setRequestedAxis(boolean down, double x, double y) {
        if (Build.VERSION.SDK_INT < 26) {
            BridgeState.accessibilityStatus = "El stick continuo requiere Android 8 o posterior";
            BridgeState.changed();
            return;
        }
        requestedDown = down;
        if (down) {
            float[] center = getStickCenter();
            float radius = getStickRadius();
            requestedX = center[0] + (float) Math.max(-1, Math.min(1, x)) * radius;
            requestedY = center[1] + (float) Math.max(-1, Math.min(1, y)) * radius;
        }
        dispatchNextSegment();
    }

    private float[] getStickCenter() {
        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        Display display = wm.getDefaultDisplay();
        display.getRealMetrics(metrics);
        return new float[] {
                metrics.widthPixels * centerXPercent / 100f,
                metrics.heightPixels * centerYPercent / 100f
        };
    }

    private float getStickRadius() {
        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        wm.getDefaultDisplay().getRealMetrics(metrics);
        return metrics.widthPixels * radiusPercent / 100f;
    }

    private void dispatchNextSegment() {
        if (dispatchPending) return;
        if (continuingStroke == null && !requestedDown) return;

        Path path = new Path();
        boolean willContinue = requestedDown;
        long duration = requestedDown ? SEGMENT_MS : 1;
        GestureDescription.StrokeDescription stroke;
        pendingEndX = continuingStroke == null ? requestedX
                : requestedDown ? requestedX : lastX + 0.1f;
        pendingEndY = continuingStroke == null ? requestedY
                : requestedDown ? requestedY : lastY + 0.1f;
        if (continuingStroke == null) {
            float[] center = getStickCenter();
            lastX = center[0];
            lastY = center[1];
            path.moveTo(lastX, lastY);
            path.lineTo(requestedX, requestedY);
            stroke = new GestureDescription.StrokeDescription(path, 0, duration, willContinue);
        } else {
            path.moveTo(lastX, lastY);
            path.lineTo(pendingEndX, pendingEndY);
            stroke = continuingStroke.continueStroke(path, 0, duration, willContinue);
        }

        pendingStroke = stroke;
        dispatchPending = true;
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        boolean accepted = dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription completedGesture) {
                dispatchPending = false;
                continuingStroke = willContinue ? pendingStroke : null;
                pendingStroke = null;
                if (willContinue) {
                    lastX = pendingEndX;
                    lastY = pendingEndY;
                }
                dispatchNextSegment();
            }

            @Override
            public void onCancelled(GestureDescription cancelledGesture) {
                dispatchPending = false;
                continuingStroke = null;
                pendingStroke = null;
                if (requestedDown) {
                    dispatchNextSegment();
                }
            }
        }, mainHandler);
        if (!accepted) {
            dispatchPending = false;
            pendingStroke = null;
            continuingStroke = null;
            BridgeState.accessibilityStatus = "Android rechazó el gesto táctil";
            BridgeState.changed();
        }
    }

    private void releaseStick() {
        Runnable release = () -> {
            requestedDown = false;
            dispatchNextSegment();
        };
        if (Looper.myLooper() == mainHandler.getLooper()) release.run();
        else mainHandler.post(release);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
