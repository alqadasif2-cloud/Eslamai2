package com.myassistant.remote;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class PcClient {
    private static final int CHUNK_SIZE = 65536;
    private static final int UDP_INPUT_PORT = 5052;
    private static final ExecutorService INPUT_EXEC = Executors.newSingleThreadExecutor();
    private static volatile DatagramSocket inputUdpSocket;
    private static volatile String cachedUdpHost = "";
    private static volatile InetAddress cachedUdpAddr;

    private PcClient() {}

    public interface OutputSink {
        OutputStream open(String name, String mime) throws IOException;
        void onComplete(String name, String mime);
    }

    private static final class Conn implements Closeable {
        final Closeable socket;
        final InputStream in;
        final OutputStream out;

        Conn(Closeable socket, InputStream in, OutputStream out) {
            this.socket = socket;
            this.in = in;
            this.out = out;
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    public static String discover() {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            s.setSoTimeout(3000);
            byte[] ask = "AI-ASSISTANT?".getBytes(StandardCharsets.UTF_8);
            s.send(new DatagramPacket(
                    ask,
                    ask.length,
                    InetAddress.getByName("255.255.255.255"),
                    5051
            ));
            DatagramPacket answer = new DatagramPacket(new byte[64], 64);
            s.receive(answer);
            return answer.getAddress().getHostAddress();
        } catch (IOException e) {
            return null;
        }
    }

    private static void sendInputAsync(SharedPreferences prefs, JSONObject payload) {
        final String host = prefs.getString("ip", "").trim();
        final String pin = prefs.getString("pin", "").trim();
        final boolean bt = prefs.getBoolean("bt", false);
        if (pin.isEmpty()) return;

        INPUT_EXEC.execute(() -> {
            try {
                payload.put("pin", pin);
                if (bt) {
                    payload.put("type", "input_event");
                    try (Conn conn = openConn(prefs, host, true, 4000)) {
                        writeJsonLine(conn.out, payload);
                    }
                    return;
                }
                if (host.isEmpty()) return;
                if (!host.equals(cachedUdpHost) || cachedUdpAddr == null) {
                    cachedUdpAddr = InetAddress.getByName(host);
                    cachedUdpHost = host;
                }
                if (inputUdpSocket == null || inputUdpSocket.isClosed()) {
                    inputUdpSocket = new DatagramSocket();
                }
                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                inputUdpSocket.send(new DatagramPacket(bytes, bytes.length, cachedUdpAddr, UDP_INPUT_PORT));
            } catch (Exception ignored) {
            }
        });
    }

    public static void sendMouseMove(SharedPreferences prefs, int dx, int dy) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("ev", "move");
            obj.put("dx", dx);
            obj.put("dy", dy);
            sendInputAsync(prefs, obj);
        } catch (Exception ignored) {
        }
    }

    public static void sendMouseClick(SharedPreferences prefs, String btn) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("ev", "click");
            obj.put("btn", btn);
            sendInputAsync(prefs, obj);
        } catch (Exception ignored) {
        }
    }

    public static void sendMouseScroll(SharedPreferences prefs, int dy) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("ev", "scroll");
            obj.put("dy", dy);
            sendInputAsync(prefs, obj);
        } catch (Exception ignored) {
        }
    }

    public static void sendRemoteText(SharedPreferences prefs, String text) {
        if (text == null || text.isEmpty()) return;
        try {
            JSONObject obj = new JSONObject();
            obj.put("ev", "text");
            obj.put("text", text);
            sendInputAsync(prefs, obj);
        } catch (Exception ignored) {
        }
    }

    public static void sendRemoteKey(SharedPreferences prefs, String key) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("ev", "key");
            obj.put("key", key);
            sendInputAsync(prefs, obj);
        } catch (Exception ignored) {
        }
    }

    private static Conn openConn(SharedPreferences prefs, String host, boolean bt, int timeoutMs) throws Exception {
        if (bt) {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null) throw new IOException("البلوتوث غير متاح");
            String mac = prefs.getString("mac", "");
            if (mac.isEmpty()) throw new IOException("لم يتم اختيار جهاز بلوتوث");
            BluetoothDevice pc = adapter.getRemoteDevice(mac);
            BluetoothSocket s = (BluetoothSocket) BluetoothDevice.class
                    .getMethod("createRfcommSocket", int.class).invoke(pc, 4);
            s.connect();
            return new Conn(s, s.getInputStream(), s.getOutputStream());
        }
        String target = host == null ? "" : host.trim();
        if (target.isEmpty()) {
            String found = discover();
            if (found == null) throw new IOException("أدخل IP الكمبيوتر أو تأكد من الاتصال بنفس الشبكة");
            target = found;
            prefs.edit().putString("ip", found).apply();
        }
        Socket s = new Socket();
        s.connect(new InetSocketAddress(target, 5050), 4000);
        s.setSoTimeout(timeoutMs);
        return new Conn(s, s.getInputStream(), s.getOutputStream());
    }

    private static void writeJsonLine(OutputStream out, JSONObject obj) throws IOException {
        out.write((obj.toString() + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static String readLine(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            line.write(b);
            if (line.size() >= maxBytes) break;
        }
        return line.toString("UTF-8");
    }

    public static String exchange(SharedPreferences prefs, String host, String code, String text, boolean bt) {
        try (Conn c = openConn(prefs, host, bt, 70000)) {
            JSONObject json = new JSONObject().put("pin", code).put("text", text);
            writeJsonLine(c.out, json);
            return readAll(c.in);
        } catch (SecurityException e) {
            return "✖ لا يوجد إذن بلوتوث";
        } catch (Exception e) {
            return "✖ تعذر الاتصال: " + e.getMessage();
        }
    }

    public static JSONObject sendClipboard(SharedPreferences prefs, String host, String code, String text, boolean bt) {
        try (Conn c = openConn(prefs, host, bt, 15000)) {
            JSONObject req = new JSONObject()
                    .put("pin", code)
                    .put("type", "clip_set")
                    .put("text", text);
            writeJsonLine(c.out, req);
            return new JSONObject(readLine(c.in, 65536));
        } catch (Exception e) {
            return makeError(e.getMessage());
        }
    }

    public static JSONObject fetchShared(SharedPreferences prefs, String host, String code, int sinceId, boolean bt) {
        try (Conn c = openConn(prefs, host, bt, 10000)) {
            JSONObject req = new JSONObject()
                    .put("pin", code)
                    .put("type", "clip_get")
                    .put("since", sinceId);
            writeJsonLine(c.out, req);
            String resp = readLine(c.in, 2 * 1024 * 1024);
            if (resp.isEmpty()) return makeError("استجابة فارغة");
            return new JSONObject(resp);
        } catch (Exception e) {
            return makeError(e.getMessage());
        }
    }

    public static JSONObject uploadFile(
            SharedPreferences prefs,
            String host,
            String code,
            String name,
            String mime,
            long size,
            InputStream fileIn,
            boolean bt
    ) {
        try (Conn c = openConn(prefs, host, bt, 300000)) {
            JSONObject header = new JSONObject()
                    .put("pin", code)
                    .put("type", "file_upload")
                    .put("name", name)
                    .put("mime", mime)
                    .put("size", size);
            writeJsonLine(c.out, header);

            byte[] buffer = new byte[CHUNK_SIZE];
            long remaining = size;
            while (remaining > 0) {
                int toRead = (int) Math.min(buffer.length, remaining);
                int n = fileIn.read(buffer, 0, toRead);
                if (n < 0) throw new IOException("انتهى الملف قبل اكتمال الحجم المتوقع");
                c.out.write(buffer, 0, n);
                remaining -= n;
            }
            c.out.flush();
            return new JSONObject(readLine(c.in, 65536));
        } catch (Exception e) {
            return makeError(e.getMessage());
        }
    }

    public static JSONObject downloadFile(
            SharedPreferences prefs,
            String host,
            String code,
            int itemId,
            OutputSink sink,
            boolean bt
    ) {
        try (Conn c = openConn(prefs, host, bt, 300000)) {
            JSONObject req = new JSONObject()
                    .put("pin", code)
                    .put("type", "file_download")
                    .put("id", itemId);
            writeJsonLine(c.out, req);

            String headerLine = readLine(c.in, 65536);
            JSONObject meta = new JSONObject(headerLine);
            if (!meta.optBoolean("ok", false)) {
                return meta;
            }
            String name = meta.optString("name", "file.bin");
            String mime = meta.optString("mime", "application/octet-stream");
            long size = meta.optLong("size", 0);

            try (OutputStream fileOut = sink.open(name, mime)) {
                byte[] buffer = new byte[CHUNK_SIZE];
                long remaining = size;
                while (remaining > 0) {
                    int toRead = (int) Math.min(buffer.length, remaining);
                    int n = c.in.read(buffer, 0, toRead);
                    if (n < 0) throw new IOException("انقطع الاتصال قبل اكتمال التنزيل");
                    fileOut.write(buffer, 0, n);
                    remaining -= n;
                }
                fileOut.flush();
            }
            sink.onComplete(name, mime);
            return meta;
        } catch (Exception e) {
            return makeError(e.getMessage());
        }
    }

    private static JSONObject makeError(String msg) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", false).put("error", msg == null ? "خطأ غير معروف" : msg);
        } catch (Exception ignored) {
        }
        return o;
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        try {
            int n;
            while ((n = in.read(buffer)) > 0) {
                all.write(buffer, 0, n);
            }
        } catch (IOException e) {
            if (all.size() == 0) throw e;
        }
        return all.toString("UTF-8");
    }
}
