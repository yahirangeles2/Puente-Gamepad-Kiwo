package tv.yahir.puentegamepad;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * Cliente ADB minimo contra 127.0.0.1:5555 (la propia TV).
 * Hace el handshake CNXN/AUTH (firma RSA + llave publica si la TV no la conoce,
 * lo que dispara el aviso "Permitir depuracion por USB"), abre una sesion shell
 * persistente y manda comandos "input keyevent <codigo>" por esa sesion.
 * Sin dependencias externas; solo java.* para poder probarlo fuera de Android.
 */
public final class AdbClient {
    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;
    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_RSAPUBLICKEY = 3;
    private static final int VERSION = 0x01000000;
    private static final int MAXDATA = 4096;
    private static final int SHELL_LOCAL_ID = 1;

    public interface Listener {
        void onStatus(String status, String error);
    }

    private final File keyDir;
    private final Listener listener;
    private Socket socket;
    private DataInputStream in;
    private OutputStream out;
    private Thread reader;
    private volatile boolean connected = false;
    private volatile boolean shellReady = false;
    private volatile boolean closedByUs = false;
    private volatile String status = "ADB sin conectar";
    private volatile String lastError = "";
    private volatile String shellOutputTail = "";
    private KeyPair keyPair;
    private boolean sentPublicKey = false;

    public AdbClient(File keyDir, Listener listener) {
        this.keyDir = keyDir;
        this.listener = listener;
    }

    public boolean isConnected() { return connected; }
    public boolean isShellReady() { return shellReady; }
    public String getStatus() { return status; }
    public String getLastError() { return lastError; }
    public String getShellOutputTail() { return shellOutputTail; }

    private void setStatus(String s, String err) {
        status = s;
        if (err != null) lastError = err;
        if (listener != null) listener.onStatus(s, lastError);
    }

    public synchronized void connect() {
        if (connected || (reader != null && reader.isAlive())) return;
        closedByUs = false;
        sentPublicKey = false;
        authTokenCount = 0;
        shellReady = false;
        reader = new Thread(this::runLoop, "adb-client");
        reader.setDaemon(true);
        reader.start();
    }

    public synchronized void disconnect() {
        closedByUs = true;
        connected = false;
        shellReady = false;
        try { if (socket != null) socket.close(); } catch (IOException ignored) {}
        socket = null;
        setStatus("ADB desconectado", lastError);
    }

    /** Manda un comando por la sesion shell persistente. Devuelve false si no hay sesion. */
    public boolean sendShell(String command) {
        if (!shellReady || out == null) return false;
        try {
            writeMessage(A_WRTE, SHELL_LOCAL_ID, remoteShellId,
                    (command + "\n").getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            setStatus("ADB error al enviar", String.valueOf(e.getMessage()));
            disconnect();
            return false;
        }
    }

    private volatile int remoteShellId = 0;

    private void runLoop() {
        try {
            loadOrCreateKeys();
            setStatus("ADB conectando a 127.0.0.1:5555…", "");
            socket = new Socket();
            socket.connect(new InetSocketAddress("127.0.0.1", 5555), 4000);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(15000);
            in = new DataInputStream(socket.getInputStream());
            out = socket.getOutputStream();
            writeMessage(A_CNXN, VERSION, MAXDATA,
                    "host::features=shell_v2,cmd\0".getBytes(StandardCharsets.UTF_8));

            byte[] header = new byte[24];
            while (!closedByUs) {
                readFully(header);
                int cmd = le32(header, 0);
                int arg0 = le32(header, 4);
                int arg1 = le32(header, 8);
                int len = le32(header, 12);
                if (len < 0 || len > 1024 * 1024) throw new IOException("ADB: longitud invalida " + len);
                byte[] payload = new byte[len];
                if (len > 0) readFully(payload);

                if (cmd == A_AUTH && arg0 == AUTH_TOKEN) {
                    if (authTokenCount == 0) {
                        // Primer intento: firmar el token. Si la TV ya conoce la llave,
                        // responde CNXN; si no, manda otro token.
                        authTokenCount++;
                        writeMessage(A_AUTH, AUTH_SIGNATURE, 0, sign(payload));
                        setStatus("ADB autenticando (firma)…", "");
                    } else if (!sentPublicKey) {
                        // La firma no se reconocio: mandar la llave publica.
                        // Esto dispara el aviso "Permitir depuracion por USB" en la TV.
                        sentPublicKey = true;
                        String pub = androidPublicKeyBase64((RSAPublicKey) keyPair.getPublic())
                                + " puente@kiwo\0";
                        writeMessage(A_AUTH, AUTH_RSAPUBLICKEY, 0,
                                pub.getBytes(StandardCharsets.UTF_8));
                        setStatus("ADB: acepta 'Permitir depuracion por USB' en la TV", "");
                    } else {
                        setStatus("ADB esperando que aceptes el aviso en la TV…", lastError);
                        Thread.sleep(500);
                    }
                } else if (cmd == A_CNXN) {
                    connected = true;
                    socket.setSoTimeout(0);
                    setStatus("ADB conectado, abriendo shell…", "");
                    writeMessage(A_OPEN, SHELL_LOCAL_ID, 0,
                            "shell:\0".getBytes(StandardCharsets.UTF_8));
                } else if (cmd == A_OKAY && arg1 == SHELL_LOCAL_ID) {
                    remoteShellId = arg0;
                    if (!shellReady) {
                        shellReady = true;
                        setStatus("ADB conectado (shell lista)", "");
                    }
                } else if (cmd == A_WRTE) {
                    // Confirmar recepcion y guardar la cola de salida para diagnostico.
                    writeMessage(A_OKAY, arg1, arg0, new byte[0]);
                    String text = new String(payload, StandardCharsets.UTF_8);
                    shellOutputTail = tail(shellOutputTail + text, 4096);
                } else if (cmd == A_CLSE) {
                    if (arg1 == SHELL_LOCAL_ID || shellReady) {
                        shellReady = false;
                        throw new IOException("La sesion shell ADB se cerro");
                    }
                }
            }
        } catch (Exception e) {
            connected = false;
            shellReady = false;
            if (!closedByUs) {
                String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
                if (msg.contains("Connection refused") || msg.contains("ECONNREFUSED")) {
                    msg = "Conexion rechazada en 127.0.0.1:5555. Activa Opciones de desarrollador y Depuracion por USB; en algunas TV tambien hace falta depuracion por red.";
                } else if (msg.contains("timed out") || msg.contains("Timeout")) {
                    msg = "ADB no respondio. Si salio el aviso 'Permitir depuracion por USB' en la TV, aceptalo y vuelve a intentar.";
                }
                setStatus("ADB sin conectar", msg);
            }
        } finally {
            connected = false;
            shellReady = false;
            try { if (socket != null) socket.close(); } catch (IOException ignored) {}
            socket = null;
        }
    }

    private int authTokenCount = 0;

    private static String tail(String s, int max) {
        return s.length() <= max ? s : s.substring(s.length() - max);
    }

    private void readFully(byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new IOException("ADB cerro la conexion");
            off += n;
        }
    }

    private synchronized void writeMessage(int cmd, int arg0, int arg1, byte[] payload) throws IOException {
        if (out == null) throw new IOException("ADB sin salida");
        byte[] header = new byte[24];
        putLe32(header, 0, cmd);
        putLe32(header, 4, arg0);
        putLe32(header, 8, arg1);
        putLe32(header, 12, payload.length);
        int sum = 0;
        for (byte b : payload) sum += (b & 0xff);
        putLe32(header, 16, sum);
        putLe32(header, 20, cmd ^ 0xffffffff);
        out.write(header);
        if (payload.length > 0) out.write(payload);
        out.flush();
    }

    private static int le32(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8)
                | ((b[off + 2] & 0xff) << 16) | ((b[off + 3] & 0xff) << 24);
    }
    private static void putLe32(byte[] b, int off, int v) {
        b[off] = (byte) v; b[off + 1] = (byte) (v >> 8);
        b[off + 2] = (byte) (v >> 16); b[off + 3] = (byte) (v >> 24);
    }

    // ---- Llaves RSA ----
    private void loadOrCreateKeys() throws Exception {
        File priv = new File(keyDir, "adbkey.pkcs8");
        File pub = new File(keyDir, "adbkey.pub.x509");
        if (priv.exists() && pub.exists()) {
            PrivateKey pk = KeyFactory.getInstance("RSA").generatePrivate(
                    new PKCS8EncodedKeySpec(readAll(priv)));
            PublicKey uk = KeyFactory.getInstance("RSA").generatePublic(
                    new X509EncodedKeySpec(readAll(pub)));
            keyPair = new KeyPair(uk, pk);
            return;
        }
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keyPair = gen.generateKeyPair();
        if (!keyDir.exists()) keyDir.mkdirs();
        writeAll(priv, keyPair.getPrivate().getEncoded());
        writeAll(pub, keyPair.getPublic().getEncoded());
    }
    private static byte[] readAll(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int off = 0;
            while (off < buf.length) {
                int n = fis.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
            return buf;
        }
    }
    private static void writeAll(File f, byte[] data) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(f)) { fos.write(data); }
    }
    private byte[] sign(byte[] token) throws Exception {
        Signature sig = Signature.getInstance("SHA1withRSA");
        sig.initSign(keyPair.getPrivate());
        sig.update(token);
        return sig.sign();
    }

    /** Formato de llave publica que espera adbd (struct RSAPublicKey de Android), en base64. */
    public static String androidPublicKeyBase64(RSAPublicKey pub) {
        BigInteger n = pub.getModulus();
        BigInteger e = pub.getPublicExponent();
        int words = 64; // 2048 bits / 32
        byte[] struct = new byte[4 + 4 + 256 + 256 + 4];
        putLe32(struct, 0, words);
        // n0inv = -1/n mod 2^32
        BigInteger two32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = n.mod(two32).modInverse(two32).negate().mod(two32);
        putLe32(struct, 4, n0inv.intValue());
        writeLittleEndian(struct, 8, n, 256);
        // rr = (2^2048)^2 mod n  = 2^4096 mod n
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n);
        writeLittleEndian(struct, 8 + 256, rr, 256);
        putLe32(struct, 8 + 512, e.intValue());
        return base64(struct);
    }
    private static void writeLittleEndian(byte[] dst, int off, BigInteger v, int len) {
        byte[] be = v.toByteArray(); // big-endian, puede traer byte de signo
        for (int i = 0; i < len; i++) {
            int idx = be.length - 1 - i;
            dst[off + i] = idx >= 0 ? be[idx] : 0;
        }
    }
    private static final char[] B64 =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    static String base64(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length + 2) / 3 * 4);
        for (int i = 0; i < data.length; i += 3) {
            int b0 = data[i] & 0xff;
            int b1 = i + 1 < data.length ? data[i + 1] & 0xff : 0;
            int b2 = i + 2 < data.length ? data[i + 2] & 0xff : 0;
            sb.append(B64[b0 >> 2]);
            sb.append(B64[((b0 & 3) << 4) | (b1 >> 4)]);
            sb.append(i + 1 < data.length ? B64[((b1 & 15) << 2) | (b2 >> 6)] : '=');
            sb.append(i + 2 < data.length ? B64[b2 & 63] : '=');
        }
        return sb.toString();
    }
}
