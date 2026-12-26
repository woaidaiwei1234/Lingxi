package cn.lingxi.companion;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Plug-and-play USB Host coprocessor bridge for Alientek K230D BOX (CanMV MicroPython).
 * Supports both:
 * - Side Type-C (USB OTG CDC-ACM, e.g., VID 0x1209 PID 0xABD1, single-cable power + data or via PD Hub)
 * - Back Type-C (WCH CH342/CH340 dual-UART, VID 0x1A86) & external CP210x/FTDI USB-TTL adapters.
 *
 * Line protocol (NDJSON prefixed with "@LX:"):
 *   K230D -> App:
 *     @LX:{"t":"hello","dev":"k230d-box","fw":"1.0","model":"yolov8n","w":640,"h":480,"caps":["yolo","snap","touch","key"]}
 *     @LX:{"t":"det","fps":18.2,"ms":24,"person":true,"face":[0.5,0.42,0.22],"items":[{"id":0,"label":"person","score":0.91,"box":[0.2,0.1,0.8,0.9]}]}
 *     @LX:{"t":"snap","id":"...","w":320,"h":240,"b64":"..."}
 *     @LX:{"t":"snap_s","id":"...","n":6,"w":320,"h":240} / snap_c / snap_e (chunked snapshot)
 *     @LX:{"t":"evt","src":"touch"|"key","action":"voice"|"pomodoro"|"pat"|"look"|"desk"|"mute"|"wake","label":"..."}
 *   App -> K230D:
 *     @LX:{"cmd":"ping"}
 *     @LX:{"cmd":"snap","id":"...","w":320,"h":240,"q":58}
 *     @LX:{"cmd":"state","role":"灵犀","mood":"happy","focus":"24:10","speaking":false}
 */
final class K230UsbController {
    interface Listener {
        void onStatusChanged(JSONObject status);
        void onDetection(JSONObject visionData);
        void onDeviceEvent(JSONObject eventData);
    }

    interface SnapshotCallback {
        void onSnapshot(JSONObject result);
    }

    private final String usbPermissionAction;
    private static final String MAGIC = "@LX:";
    private static final int MAX_LINE_BYTES = 384 * 1024;
    private static final int MAX_SNAPSHOT_B64_LEN = 1024 * 1024;
    private static final int VID_CANMV = 0x1209;
    private static final int PID_CANMV_K230 = 0xABD1;
    private static final int VID_WCH = 0x1A86;
    private static final int VID_SILABS = 0x10C4;
    private static final int VID_FTDI = 0x0403;

    private static final Map<String, String> EN_TO_ZH = new HashMap<>();
    static {
        for (int i = 0; i < YoloDetector.COCO_EN.length && i < YoloDetector.COCO_ZH.length; i++) {
            EN_TO_ZH.put(YoloDetector.COCO_EN[i].toLowerCase(Locale.ROOT), YoloDetector.COCO_ZH[i]);
        }
        EN_TO_ZH.put("face", "人脸");
        EN_TO_ZH.put("hand", "手");
        EN_TO_ZH.put("gesture", "手势");
        EN_TO_ZH.put("head", "人头");
    }

    private final Context context;
    private final UsbManager usbManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService writeExec = Executors.newSingleThreadExecutor();
    private final Object ioLock = new Object();
    private final ConcurrentHashMap<String, PendingSnap> pendingSnaps = new ConcurrentHashMap<>();
    private final Map<String, ChunkBuffer> chunkBuffers = new HashMap<>();

    private volatile Listener listener;
    private volatile boolean started;
    private volatile boolean closed;
    private volatile boolean receiverRegistered;

    private UsbDevice activeDevice;
    private UsbDeviceConnection activeConn;
    private UsbInterface claimedControlIf;
    private UsbInterface claimedDataIf;
    private UsbEndpoint epIn;
    private UsbEndpoint epOut;
    private Thread readerThread;
    private volatile boolean reading;

    // Permission deduplication
    private String lastPermRequestedName = "";
    private long lastPermRequestedAt = 0L;

    // Live device telemetry & cached results
    private volatile boolean connected;
    private volatile boolean handshakeOk;
    private volatile String deviceLabel = "";
    private volatile String transportMode = "";
    private volatile String firmwareVersion = "";
    private volatile String modelName = "K230D-KPU";
    private volatile int vid;
    private volatile int pid;
    private volatile float lastFps = 0f;
    private volatile long lastInferMs = 0L;
    private volatile long lastRxAt = 0L;
    private volatile long lastDetAt = 0L;
    private volatile long lastStateSentAt = 0L;
    private volatile JSONObject lastDetection;
    private volatile String lastSnapshotB64 = "";
    private volatile String lastError = "";
    private volatile int rxFrames = 0;

    private static final class PendingSnap {
        final SnapshotCallback cb;
        final Runnable timeout;
        final AtomicBoolean done = new AtomicBoolean(false);
        PendingSnap(SnapshotCallback cb, Runnable timeout) {
            this.cb = cb;
            this.timeout = timeout;
        }
    }

    private static final class ChunkBuffer {
        final int total;
        final int width;
        final int height;
        final String[] parts;
        int received;
        final long createdAt;
        ChunkBuffer(int total, int width, int height) {
            this.total = Math.max(1, Math.min(256, total));
            this.width = width;
            this.height = height;
            this.parts = new String[this.total];
            this.createdAt = SystemClock.elapsedRealtime();
        }
    }

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent intent) {
            if (closed || intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            UsbDevice dev = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                if (dev != null && isSupportedDevice(dev)) {
                    lastError = "";
                    connectOrRequestPermission(dev, false);
                } else {
                    scanAndConnect(false);
                }
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                if (dev != null && activeDevice != null && dev.getDeviceName().equals(activeDevice.getDeviceName())) {
                    disconnect("K230D BOX 已拔出");
                }
            } else if (usbPermissionAction.equals(action)) {
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                if (dev != null && granted) {
                    lastError = "";
                    openDevice(dev);
                } else if (dev != null) {
                    lastError = "未授予 USB 访问权限，请重新插拔或在弹窗中勾选默认允许。";
                    emitStatus();
                }
            }
        }
    };

    K230UsbController(Context context) {
        this.context = context.getApplicationContext();
        this.usbPermissionAction = InstallVariant.usbAction(this.context.getPackageName());
        this.usbManager = (UsbManager) this.context.getSystemService(Context.USB_SERVICE);
    }

    void start(Listener listener) {
        this.listener = listener;
        if (closed || usbManager == null) return;
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
            filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
            filter.addAction(usbPermissionAction);
            context.registerReceiver(usbReceiver, filter);
            receiverRegistered = true;
        }
        started = true;
        scanAndConnect(false);
    }

    void onNewIntent(Intent intent) {
        if (closed || intent == null) return;
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())) {
            UsbDevice dev = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (dev != null && isSupportedDevice(dev)) {
                connectOrRequestPermission(dev, false);
                return;
            }
            scanAndConnect(false);
        }
    }

    boolean isConnected() {
        return connected && activeConn != null && reading;
    }

    boolean isReady() {
        return isConnected() && (handshakeOk || (lastRxAt > 0 && SystemClock.elapsedRealtime() - lastRxAt < 12000L));
    }

    JSONObject status() {
        JSONObject o = new JSONObject();
        try {
            o.put("connected", isConnected());
            o.put("ready", isReady());
            o.put("handshake", handshakeOk);
            o.put("device", deviceLabel);
            o.put("transport", transportMode);
            o.put("firmware", firmwareVersion);
            o.put("model", modelName);
            o.put("vid", vid > 0 ? String.format(Locale.ROOT, "0x%04X", vid) : "");
            o.put("pid", pid > 0 ? String.format(Locale.ROOT, "0x%04X", pid) : "");
            o.put("fps", Math.round(lastFps * 10f) / 10f);
            o.put("inferenceMs", lastInferMs);
            o.put("rxFrames", rxFrames);
            o.put("hasSnapshot", !lastSnapshotB64.isEmpty());
            o.put("lastError", lastError);
            if (lastDetection != null) {
                o.put("summary", lastDetection.optString("summary", ""));
                o.put("person", lastDetection.optBoolean("person", false));
                o.put("capturedAt", lastDetection.optLong("capturedAt", 0L));
            }
        } catch (Exception ignored) {}
        return o;
    }

    JSONObject lastVisionResult() {
        JSONObject det = lastDetection;
        if (det == null) return new JSONObject();
        try {
            JSONObject copy = new JSONObject(det.toString());
            if (!lastSnapshotB64.isEmpty() && !copy.has("snapshot")) {
                copy.put("snapshot", lastSnapshotB64);
            }
            return copy;
        } catch (Exception e) {
            return det;
        }
    }

    JSONObject scanAndConnect(boolean forcePermissionPrompt) {
        if (closed || usbManager == null) return status();
        if (isConnected()) {
            sendPing();
            return status();
        }
        Map<String, UsbDevice> devices = usbManager.getDeviceList();
        if (devices == null || devices.isEmpty()) {
            lastError = "";
            emitStatus();
            return status();
        }
        UsbDevice best = null;
        int bestScore = -1;
        for (UsbDevice d : devices.values()) {
            int score = scoreDevice(d);
            if (score > bestScore) {
                bestScore = score;
                best = d;
            }
        }
        if (best != null && bestScore > 0) {
            connectOrRequestPermission(best, forcePermissionPrompt);
        } else {
            emitStatus();
        }
        return status();
    }

    private static int scoreDevice(UsbDevice d) {
        if (d == null) return 0;
        int v = d.getVendorId();
        int p = d.getProductId();
        if (v == VID_CANMV && p == PID_CANMV_K230) return 100;
        if (v == VID_CANMV) return 90;
        if (hasCdcInterface(d)) return 80;
        if (v == VID_WCH) return 75;
        if (v == VID_SILABS || v == VID_FTDI) return 60;
        return 0;
    }

    private static boolean isSupportedDevice(UsbDevice d) {
        return scoreDevice(d) > 0;
    }

    private static boolean hasCdcInterface(UsbDevice d) {
        if (d.getDeviceClass() == UsbConstants.USB_CLASS_COMM) return true;
        boolean hasComm = false, hasData = false;
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            int cls = d.getInterface(i).getInterfaceClass();
            if (cls == UsbConstants.USB_CLASS_COMM) hasComm = true;
            if (cls == UsbConstants.USB_CLASS_CDC_DATA) hasData = true;
        }
        return hasComm || hasData;
    }

    private void connectOrRequestPermission(UsbDevice dev, boolean forcePrompt) {
        if (dev == null || usbManager == null) return;
        if (usbManager.hasPermission(dev)) {
            openDevice(dev);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (!forcePrompt && dev.getDeviceName().equals(lastPermRequestedName) && now - lastPermRequestedAt < 4000L) {
            return;
        }
        lastPermRequestedName = dev.getDeviceName();
        lastPermRequestedAt = now;
        lastError = "等待授权 USB 设备（请勾选默认允许以实现即插即用）…";
        emitStatus();
        try {
            Intent permIntent = new Intent(usbPermissionAction);
            permIntent.setPackage(context.getPackageName());
            PendingIntent pi = PendingIntent.getBroadcast(context, 0, permIntent, PendingIntent.FLAG_UPDATE_CURRENT);
            usbManager.requestPermission(dev, pi);
        } catch (Exception e) {
            lastError = "请求 USB 权限失败：" + e.getMessage();
            emitStatus();
        }
    }

    private synchronized void openDevice(UsbDevice dev) {
        if (closed || usbManager == null || dev == null) return;
        if (isConnected() && activeDevice != null && activeDevice.getDeviceName().equals(dev.getDeviceName())) {
            return;
        }
        disconnectQuiet();

        UsbInterface ctrlIf = null;
        UsbInterface dataIf = null;
        UsbEndpoint inEp = null;
        UsbEndpoint outEp = null;

        // Pass 1: Look for standard CDC-ACM Comm + Data interfaces
        for (int i = 0; i < dev.getInterfaceCount(); i++) {
            UsbInterface iface = dev.getInterface(i);
            int cls = iface.getInterfaceClass();
            if (cls == UsbConstants.USB_CLASS_COMM && ctrlIf == null) {
                ctrlIf = iface;
            }
            if (cls == UsbConstants.USB_CLASS_CDC_DATA || cls == UsbConstants.USB_CLASS_VENDOR_SPEC) {
                UsbEndpoint candIn = null, candOut = null;
                for (int e = 0; e < iface.getEndpointCount(); e++) {
                    UsbEndpoint ep = iface.getEndpoint(e);
                    if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.getDirection() == UsbConstants.USB_DIR_IN && candIn == null) candIn = ep;
                        else if (ep.getDirection() == UsbConstants.USB_DIR_OUT && candOut == null) candOut = ep;
                    }
                }
                if (candIn != null && candOut != null) {
                    dataIf = iface;
                    inEp = candIn;
                    outEp = candOut;
                    if (cls == UsbConstants.USB_CLASS_CDC_DATA) break;
                }
            }
        }

        // Pass 2: Generic bulk IN/OUT pair on any interface
        if (dataIf == null) {
            for (int i = 0; i < dev.getInterfaceCount(); i++) {
                UsbInterface iface = dev.getInterface(i);
                UsbEndpoint candIn = null, candOut = null;
                for (int e = 0; e < iface.getEndpointCount(); e++) {
                    UsbEndpoint ep = iface.getEndpoint(e);
                    if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.getDirection() == UsbConstants.USB_DIR_IN && candIn == null) candIn = ep;
                        else if (ep.getDirection() == UsbConstants.USB_DIR_OUT && candOut == null) candOut = ep;
                    }
                }
                if (candIn != null && candOut != null) {
                    dataIf = iface;
                    inEp = candIn;
                    outEp = candOut;
                    break;
                }
            }
        }

        if (dataIf == null || inEp == null || outEp == null) {
            lastError = "USB 设备未暴露可用的串口数据通道。";
            emitStatus();
            return;
        }

        UsbDeviceConnection conn = usbManager.openDevice(dev);
        if (conn == null) {
            lastError = "无法打开 USB 设备连接。";
            emitStatus();
            return;
        }

        if (ctrlIf != null && ctrlIf != dataIf) {
            conn.claimInterface(ctrlIf, true);
        }
        if (!conn.claimInterface(dataIf, true)) {
            if (ctrlIf != null && ctrlIf != dataIf) conn.releaseInterface(ctrlIf);
            conn.close();
            lastError = "无法占用 USB 串口接口。";
            emitStatus();
            return;
        }

        String mode = configureSerialLink(dev, conn, ctrlIf, dataIf);

        this.activeDevice = dev;
        this.activeConn = conn;
        this.claimedControlIf = ctrlIf;
        this.claimedDataIf = dataIf;
        this.epIn = inEp;
        this.epOut = outEp;
        this.vid = dev.getVendorId();
        this.pid = dev.getProductId();
        this.transportMode = mode;
        String prod = dev.getProductName();
        this.deviceLabel = (prod != null && !prod.trim().isEmpty()) ? prod.trim()
                : (vid == VID_CANMV ? "K230D BOX (CanMV)" : ("USB 串口 " + String.format(Locale.ROOT, "%04X:%04X", vid, pid)));
        this.connected = true;
        this.handshakeOk = false;
        this.lastError = "";
        this.rxFrames = 0;
        this.lastRxAt = SystemClock.elapsedRealtime();
        this.reading = true;

        final UsbDeviceConnection fConn = conn;
        final UsbEndpoint fIn = inEp;
        readerThread = new Thread(() -> readLoop(fConn, fIn), "LingxiK230UsbRx");
        readerThread.start();

        emitStatus();
        // Send initial ping shortly after line setup so K230D replies hello immediately
        mainHandler.postDelayed(() -> { if (isConnected()) sendPing(); }, 220L);
        mainHandler.postDelayed(() -> { if (isConnected() && !handshakeOk) sendPing(); }, 1400L);
    }

    private static String configureSerialLink(UsbDevice dev, UsbDeviceConnection conn, UsbInterface ctrlIf, UsbInterface dataIf) {
        int v = dev.getVendorId();
        boolean isCdc = (ctrlIf != null) || (dataIf.getInterfaceClass() == UsbConstants.USB_CLASS_CDC_DATA) || (v == VID_CANMV);
        if (isCdc) {
            int ctrlIdx = ctrlIf != null ? ctrlIf.getId() : dataIf.getId();
            // 115200 baud, 1 stop bit, no parity, 8 data bits (little-endian)
            byte[] lineCoding = new byte[]{
                    (byte) 0x00, (byte) 0xC2, (byte) 0x01, (byte) 0x00,
                    0x00, 0x00, 0x08
            };
            conn.controlTransfer(0x21, 0x20, 0, ctrlIdx, lineCoding, lineCoding.length, 300);
            // Assert DTR (bit 0) + RTS (bit 1) — essential for CanMV / MicroPython USB CDC TX flush!
            conn.controlTransfer(0x21, 0x22, 0x0003, ctrlIdx, null, 0, 300);
            return "USB CDC-ACM";
        }
        if (v == VID_WCH) {
            // Legacy CH340/CH341 vendor init (115200 8N1 + DTR/RTS)
            byte[] buf = new byte[2];
            conn.controlTransfer(0x40, 0xA1, 0, 0, null, 0, 300);
            conn.controlTransfer(0xC0, 0x95, 0x2518, 0, buf, 2, 300);
            conn.controlTransfer(0x40, 0x9A, 0x2518, 0x00C3, null, 0, 300);
            conn.controlTransfer(0x40, 0x9A, 0x1312, 0xCC03, null, 0, 300);
            conn.controlTransfer(0x40, 0x9A, 0x0F2C, 0x0008, null, 0, 300);
            conn.controlTransfer(0x40, 0xA4, 0x009F, 0, null, 0, 300);
            return "CH34x UART";
        }
        if (v == VID_SILABS) {
            // CP210x enable + 115200
            conn.controlTransfer(0x41, 0x00, 0x0001, 0, null, 0, 300);
            byte[] baud = new byte[]{0x00, (byte) 0xC2, 0x01, 0x00};
            conn.controlTransfer(0x41, 0x1E, 0, 0, baud, 4, 300);
            conn.controlTransfer(0x41, 0x07, 0x0303, 0, null, 0, 300);
            return "CP210x UART";
        }
        if (v == VID_FTDI) {
            // FTDI reset + 115200 + DTR/RTS
            conn.controlTransfer(0x40, 0x00, 0x0000, 0, null, 0, 300);
            conn.controlTransfer(0x40, 0x03, 0x001A, 0, null, 0, 300);
            conn.controlTransfer(0x40, 0x04, 0x0008, 0, null, 0, 300);
            conn.controlTransfer(0x40, 0x01, 0x0303, 0, null, 0, 300);
            return "FTDI UART";
        }
        return "USB Bulk";
    }

    private void readLoop(UsbDeviceConnection conn, UsbEndpoint inEp) {
        int packetSize = Math.max(512, Math.min(16384, inEp.getMaxPacketSize() * 16));
        byte[] buf = new byte[packetSize];
        ByteArrayOutputStream lineBuf = new ByteArrayOutputStream(4096);
        int consecutiveErrors = 0;
        boolean overflowed = false;

        while (reading && !closed) {
            int n = conn.bulkTransfer(inEp, buf, buf.length, 300);
            if (n > 0) {
                consecutiveErrors = 0;
                lastRxAt = SystemClock.elapsedRealtime();
                for (int i = 0; i < n; i++) {
                    byte b = buf[i];
                    if (b == '\n') {
                        if (!overflowed && lineBuf.size() > 0) {
                            String line = new String(lineBuf.toByteArray(), StandardCharsets.UTF_8).trim();
                            if (!line.isEmpty()) processLine(line);
                        }
                        lineBuf.reset();
                        overflowed = false;
                    } else if (b != '\r') {
                        if (!overflowed) {
                            if (lineBuf.size() < MAX_LINE_BYTES) {
                                lineBuf.write(b);
                            } else {
                                overflowed = true;
                                lineBuf.reset();
                            }
                        }
                    }
                }
            } else if (n < 0) {
                // On Android UsbDeviceConnection, timeout returns -1.
                // Check if device is still present in UsbManager periodically.
                consecutiveErrors++;
                if (consecutiveErrors >= 12) {
                    if (!isActiveDeviceStillAttached()) {
                        disconnect("K230D BOX 连接已断开");
                        break;
                    }
                    consecutiveErrors = 0;
                }
            }
        }
    }

    private boolean isActiveDeviceStillAttached() {
        UsbDevice cur = activeDevice;
        if (cur == null || usbManager == null) return false;
        Map<String, UsbDevice> list = usbManager.getDeviceList();
        return list != null && list.containsKey(cur.getDeviceName());
    }

    private void processLine(String line) {
        int idx = line.indexOf(MAGIC);
        if (idx < 0) return;
        String payload = line.substring(idx + MAGIC.length()).trim();
        if (!payload.startsWith("{")) return;
        try {
            JSONObject obj = new JSONObject(payload);
            String type = obj.optString("t", "");
            rxFrames++;
            if ("hello".equals(type) || "pong".equals(type)) {
                handleHello(obj);
            } else if ("det".equals(type)) {
                handleDetection(obj);
            } else if ("snap".equals(type)) {
                handleSingleSnapshot(obj);
            } else if ("snap_s".equals(type)) {
                handleSnapStart(obj);
            } else if ("snap_c".equals(type)) {
                handleSnapChunk(obj);
            } else if ("snap_e".equals(type)) {
                handleSnapEnd(obj);
            } else if ("evt".equals(type)) {
                handleDeviceEvent(obj);
            }
        } catch (Exception ignored) {
            // Ignore malformed/partial lines during boot or hot-plug
        }
    }

    private void handleHello(JSONObject obj) {
        boolean first = !handshakeOk;
        handshakeOk = true;
        String dev = obj.optString("dev", "").trim();
        if (!dev.isEmpty()) deviceLabel = dev;
        String fw = obj.optString("fw", "").trim();
        if (!fw.isEmpty()) firmwareVersion = fw;
        String mod = obj.optString("model", "").trim();
        if (!mod.isEmpty()) modelName = mod;
        if (first || rxFrames <= 3) {
            emitStatus();
        }
    }

    private void handleDetection(JSONObject obj) {
        boolean first = !handshakeOk;
        handshakeOk = true;
        lastFps = (float) obj.optDouble("fps", lastFps);
        lastInferMs = obj.optLong("ms", lastInferMs);
        lastDetAt = SystemClock.elapsedRealtime();

        JSONArray rawItems = obj.optJSONArray("items");
        JSONArray normItems = new JSONArray();
        Map<String, Integer> counts = new LinkedHashMap<>();
        boolean personSeen = obj.optBoolean("person", false);
        JSONArray faceArr = obj.optJSONArray("face");

        if (rawItems != null) {
            int limit = Math.min(20, rawItems.length());
            for (int i = 0; i < limit; i++) {
                JSONObject it = rawItems.optJSONObject(i);
                if (it == null) continue;
                int id = it.optInt("id", i);
                String label = it.optString("label", "").trim();
                if (label.isEmpty() && id >= 0 && id < YoloDetector.COCO_EN.length) {
                    label = YoloDetector.COCO_EN[id];
                }
                String zh = it.optString("zh", "").trim();
                if (zh.isEmpty()) {
                    zh = translateLabel(label, id);
                }
                double score = it.optDouble("score", 0.0);
                JSONArray box = it.optJSONArray("box");
                if (box == null || box.length() < 4) {
                    box = new JSONArray();
                    box.put(0); box.put(0); box.put(1); box.put(1);
                }
                JSONObject out = new JSONObject();
                try {
                    out.put("id", id);
                    out.put("label", label);
                    out.put("zh", zh);
                    out.put("score", Math.round(score * 1000.0) / 1000.0);
                    out.put("box", box);
                } catch (Exception ignored) {}
                normItems.put(out);
                counts.put(zh, counts.getOrDefault(zh, 0) + 1);

                if ("person".equalsIgnoreCase(label) || "人".equals(zh) || "face".equalsIgnoreCase(label) || "人脸".equals(zh)) {
                    personSeen = true;
                    if (faceArr == null && box.length() >= 4) {
                        double x1 = box.optDouble(0, 0), y1 = box.optDouble(1, 0);
                        double x2 = box.optDouble(2, 0), y2 = box.optDouble(3, 0);
                        double cx = (x1 + x2) * 0.5;
                        double cy = y1 + (y2 - y1) * 0.28;
                        double sz = Math.max(0.08, Math.min(1.0, (x2 - x1) * 0.65));
                        faceArr = new JSONArray();
                        try {
                            faceArr.put(Math.round(cx * 1000.0) / 1000.0);
                            faceArr.put(Math.round(cy * 1000.0) / 1000.0);
                            faceArr.put(Math.round(sz * 1000.0) / 1000.0);
                        } catch (Exception ignored) {}
                    }
                }
            }
        }

        String summary;
        if (counts.isEmpty()) {
            summary = "K230D 实时扫描中 · 暂未检测到明确物品";
        } else {
            StringBuilder sb = new StringBuilder("K230D 识别到：");
            boolean f = true;
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                if (!f) sb.append("、");
                f = false;
                sb.append(e.getKey());
                if (e.getValue() > 1) sb.append("×").append(e.getValue());
            }
            summary = sb.toString();
        }

        JSONObject res = new JSONObject();
        try {
            res.put("ok", true);
            res.put("live", true);
            res.put("nativePreview", false);
            res.put("source", "k230");
            res.put("packId", "k230d-kpu");
            res.put("model", modelName);
            res.put("provider", "K230D-6TOPS");
            res.put("previewFps", Math.round(lastFps * 10f) / 10f);
            res.put("inferenceMs", lastInferMs);
            res.put("items", normItems);
            res.put("summary", summary);
            res.put("person", personSeen);
            if (faceArr != null) res.put("face", faceArr);
            res.put("capturedAt", System.currentTimeMillis());
            res.put("vlmReady", true);
        } catch (Exception ignored) {}

        lastDetection = res;
        if (first) emitStatus();
        Listener l = listener;
        if (l != null) l.onDetection(res);
    }

    private void handleSingleSnapshot(JSONObject obj) {
        String id = obj.optString("id", "");
        String b64 = obj.optString("b64", "").trim();
        int w = obj.optInt("w", 320);
        int h = obj.optInt("h", 240);
        if (b64.isEmpty() || b64.length() > MAX_SNAPSHOT_B64_LEN) return;
        completeSnapshot(id, b64, w, h);
    }

    private void handleSnapStart(JSONObject obj) {
        String id = obj.optString("id", "");
        int n = obj.optInt("n", 0);
        if (id.isEmpty() || n <= 0 || n > 256) return;
        synchronized (chunkBuffers) {
            // Evict stale chunk buffers
            long now = SystemClock.elapsedRealtime();
            chunkBuffers.entrySet().removeIf(e -> now - e.getValue().createdAt > 10000L);
            chunkBuffers.put(id, new ChunkBuffer(n, obj.optInt("w", 320), obj.optInt("h", 240)));
        }
    }

    private void handleSnapChunk(JSONObject obj) {
        String id = obj.optString("id", "");
        int idx = obj.optInt("i", -1);
        String data = obj.optString("d", "");
        if (id.isEmpty() || idx < 0 || data.isEmpty()) return;
        synchronized (chunkBuffers) {
            ChunkBuffer cb = chunkBuffers.get(id);
            if (cb == null || idx >= cb.total) return;
            if (cb.parts[idx] == null) cb.received++;
            cb.parts[idx] = data;
        }
    }

    private void handleSnapEnd(JSONObject obj) {
        String id = obj.optString("id", "");
        if (id.isEmpty()) return;
        ChunkBuffer cb;
        synchronized (chunkBuffers) {
            cb = chunkBuffers.remove(id);
        }
        if (cb == null || cb.received < cb.total) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cb.total; i++) {
            if (cb.parts[i] == null) return;
            sb.append(cb.parts[i]);
            if (sb.length() > MAX_SNAPSHOT_B64_LEN) return;
        }
        completeSnapshot(id, sb.toString(), cb.width, cb.height);
    }

    private void completeSnapshot(String id, String rawB64, int width, int height) {
        String dataUrl = rawB64.startsWith("data:") ? rawB64 : ("data:image/jpeg;base64," + rawB64);
        lastSnapshotB64 = dataUrl;
        JSONObject base = lastDetection != null ? lastDetection : new JSONObject();
        JSONObject res;
        try {
            res = new JSONObject(base.toString());
            res.put("ok", true);
            res.put("source", "k230");
            res.put("nativePreview", false);
            res.put("width", width);
            res.put("height", height);
            res.put("snapshot", dataUrl);
            res.put("capturedAt", System.currentTimeMillis());
            if (!res.has("summary")) res.put("summary", "K230D 抓拍完成");
            if (!res.has("items")) res.put("items", new JSONArray());
            if (!res.has("provider")) res.put("provider", "K230D-6TOPS");
        } catch (Exception e) {
            return;
        }

        if (!id.isEmpty()) {
            PendingSnap ps = pendingSnaps.remove(id);
            if (ps != null && ps.done.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(ps.timeout);
                ps.cb.onSnapshot(res);
                return;
            }
        }
        // Also fulfill any single waiting snapshot if K230D pushed an unsolicited snap
        for (Map.Entry<String, PendingSnap> entry : pendingSnaps.entrySet()) {
            PendingSnap ps = pendingSnaps.remove(entry.getKey());
            if (ps != null && ps.done.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(ps.timeout);
                ps.cb.onSnapshot(res);
                break;
            }
        }
        Listener l = listener;
        if (l != null) l.onDetection(res);
    }

    private void handleDeviceEvent(JSONObject obj) {
        handshakeOk = true;
        Listener l = listener;
        if (l != null) l.onDeviceEvent(obj);
    }

    private static String translateLabel(String label, int id) {
        if (label != null && !label.isEmpty()) {
            String mapped = EN_TO_ZH.get(label.toLowerCase(Locale.ROOT));
            if (mapped != null) return mapped;
            return label;
        }
        if (id >= 0 && id < YoloDetector.COCO_ZH.length) return YoloDetector.COCO_ZH[id];
        return "物品";
    }

    void requestSnapshot(int width, int height, int quality, long timeoutMs, SnapshotCallback cb) {
        if (!isConnected()) {
            JSONObject err = new JSONObject();
            try { err.put("ok", false); err.put("source", "k230"); err.put("message", "K230D BOX 未连接。"); } catch (Exception ignored) {}
            cb.onSnapshot(err);
            return;
        }
        final String reqId = UUID.randomUUID().toString().substring(0, 8);
        Runnable timeout = () -> {
            PendingSnap ps = pendingSnaps.remove(reqId);
            if (ps != null && ps.done.compareAndSet(false, true)) {
                // Gracefully return fresh detection result even if JPEG transfer timed out
                JSONObject fallback = lastVisionResult();
                if (fallback.optBoolean("ok", false)) {
                    try { fallback.put("snapshotTimeout", true); } catch (Exception ignored) {}
                    ps.cb.onSnapshot(fallback);
                } else {
                    JSONObject err = new JSONObject();
                    try { err.put("ok", false); err.put("source", "k230"); err.put("timeout", true); err.put("message", "K230D 抓拍超时，请检查主程序是否运行。"); } catch (Exception ignored) {}
                    ps.cb.onSnapshot(err);
                }
            }
        };
        PendingSnap ps = new PendingSnap(cb, timeout);
        pendingSnaps.put(reqId, ps);
        mainHandler.postDelayed(timeout, Math.max(800L, Math.min(5000L, timeoutMs)));

        JSONObject cmd = new JSONObject();
        try {
            cmd.put("cmd", "snap");
            cmd.put("id", reqId);
            cmd.put("w", Math.max(160, Math.min(640, width)));
            cmd.put("h", Math.max(120, Math.min(480, height)));
            cmd.put("q", Math.max(30, Math.min(85, quality)));
        } catch (Exception ignored) {}
        sendCommand(cmd);
    }

    void sendPing() {
        JSONObject cmd = new JSONObject();
        try { cmd.put("cmd", "ping"); } catch (Exception ignored) {}
        sendCommand(cmd);
    }

    void sendCompanionState(String role, String mood, String focusText, boolean speaking) {
        if (!isConnected()) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastStateSentAt < 600L) return;
        lastStateSentAt = now;
        JSONObject cmd = new JSONObject();
        try {
            cmd.put("cmd", "state");
            cmd.put("role", role == null ? "" : role);
            cmd.put("mood", mood == null ? "" : mood);
            cmd.put("focus", focusText == null ? "" : focusText);
            cmd.put("speaking", speaking);
        } catch (Exception ignored) {}
        sendCommand(cmd);
    }

    boolean sendCommand(JSONObject cmd) {
        if (cmd == null || !isConnected() || closed) return false;
        final byte[] bytes = (MAGIC + cmd.toString() + "\n").getBytes(StandardCharsets.UTF_8);
        try {
            writeExec.execute(() -> {
                synchronized (ioLock) {
                    UsbDeviceConnection conn = activeConn;
                    UsbEndpoint out = epOut;
                    if (conn == null || out == null || !reading) return;
                    int offset = 0;
                    while (offset < bytes.length) {
                        int len = Math.min(512, bytes.length - offset);
                        byte[] slice = new byte[len];
                        System.arraycopy(bytes, offset, slice, 0, len);
                        int sent = conn.bulkTransfer(out, slice, len, 400);
                        if (sent <= 0) break;
                        offset += sent;
                    }
                }
            });
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void emitStatus() {
        Listener l = listener;
        if (l != null) l.onStatusChanged(status());
    }

    private synchronized void disconnectQuiet() {
        reading = false;
        connected = false;
        handshakeOk = false;
        Thread t = readerThread;
        readerThread = null;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
        }
        synchronized (ioLock) {
            if (activeConn != null) {
                try { if (claimedDataIf != null) activeConn.releaseInterface(claimedDataIf); } catch (Exception ignored) {}
                try { if (claimedControlIf != null && claimedControlIf != claimedDataIf) activeConn.releaseInterface(claimedControlIf); } catch (Exception ignored) {}
                try { activeConn.close(); } catch (Exception ignored) {}
            }
            activeConn = null;
            activeDevice = null;
            claimedDataIf = null;
            claimedControlIf = null;
            epIn = null;
            epOut = null;
        }
        for (Map.Entry<String, PendingSnap> e : pendingSnaps.entrySet()) {
            PendingSnap ps = pendingSnaps.remove(e.getKey());
            if (ps != null && ps.done.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(ps.timeout);
                JSONObject err = new JSONObject();
                try { err.put("ok", false); err.put("source", "k230"); err.put("message", "K230D BOX 已断开。"); } catch (Exception ignored) {}
                ps.cb.onSnapshot(err);
            }
        }
        synchronized (chunkBuffers) { chunkBuffers.clear(); }
    }

    private void disconnect(String reason) {
        disconnectQuiet();
        lastError = reason == null ? "" : reason;
        emitStatus();
    }

    void close() {
        closed = true;
        started = false;
        disconnectQuiet();
        if (receiverRegistered) {
            try { context.unregisterReceiver(usbReceiver); } catch (Exception ignored) {}
            receiverRegistered = false;
        }
        writeExec.shutdownNow();
    }
}
