package cn.lingxi.companion;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Range;
import android.view.Surface;
import android.view.TextureView;
import android.view.WindowManager;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dual-rate Vision Hub (Plan A + Plan C ready):
 * - Surface 1: Hardware TextureView preview running smoothly at 20-30 FPS.
 * - Surface 2: Background ImageReader feeding YOLOX-S (640x640, NNAPI-FP16 / CPU-4T)
 *   whose lavender boxes render directly on VisionOverlayView with zero WebView frame lag.
 */
final class VisionCameraController {
    interface Listener {
        void onResult(JSONObject data);
    }

    private static final String PREFS = "lingxi-vision-v1";
    private final Context context;
    private final SharedPreferences prefs;
    private final YoloDetector detector;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final int MAX_SNAPSHOT_BYTES = 4 * 1024 * 1024;
    private static final long MAX_SNAPSHOT_PIXELS = 8_000_000;
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();
    private Call externalCall;
    private final ExecutorService inferExec = Executors.newSingleThreadExecutor();
    private final AtomicBoolean inferBusy = new AtomicBoolean(false);

    private TextureView previewView;
    private VisionOverlayView overlayView;
    private Surface previewSurface;

    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice liveDevice;
    private CameraCaptureSession liveSession;
    private ImageReader liveReader;
    private volatile boolean liveActive;
    private volatile int liveEpoch;
    private volatile boolean closed;
    private volatile JSONObject lastResult;
    private volatile String lastSnapshotB64 = "";

    // Real-time TextureView preview FPS meter
    private int previewFrameCount = 0;
    private long previewFpsWindowStart = 0L;
    private volatile float measuredPreviewFps = 0f;
    private volatile long lastInferMs = 0L;

    VisionCameraController(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.detector = new YoloDetector(this.context);
        this.detector.selectPack(this.prefs.getString("pack_id", YoloDetector.BUILTIN_PACK_ID));
    }

    void attachViews(TextureView textureView, VisionOverlayView overlay) {
        this.previewView = textureView;
        this.overlayView = overlay;
        if (textureView != null) {
            textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
                    st.setDefaultBufferSize(640, 480);
                }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {}
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                    if (previewSurface != null) {
                        try { previewSurface.release(); } catch (Exception ignored) {}
                        previewSurface = null;
                    }
                    return true;
                }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
                    long now = SystemClock.elapsedRealtime();
                    if (previewFpsWindowStart == 0L) previewFpsWindowStart = now;
                    previewFrameCount++;
                    long dt = now - previewFpsWindowStart;
                    if (dt >= 1000L) {
                        measuredPreviewFps = previewFrameCount * 1000f / dt;
                        previewFrameCount = 0;
                        previewFpsWindowStart = now;
                        if (overlayView != null && liveActive) {
                            overlayView.updateBadgeOnly(formatBadge());
                        }
                    }
                }
            });
        }
    }

    private String formatBadge() {
        String fpsStr = measuredPreviewFps >= 1f ? Math.round(measuredPreviewFps) + " FPS" : "预览中";
        String infStr = lastInferMs > 0 ? (lastInferMs + "ms") : "预热";
        return fpsStr + " · " + detector.provider() + " " + infStr;
    }

    private synchronized Handler handler() {
        if (camThread == null) {
            camThread = new HandlerThread("LingxiVisionCam");
            camThread.start();
            camHandler = new Handler(camThread.getLooper());
        }
        return camHandler;
    }

    boolean isLive() {
        return liveActive;
    }

    JSONObject config() {
        JSONObject o = new JSONObject();
        try {
            YoloDetector.ModelPack pack = detector.activePack();
            o.put("source", prefs.getString("source", "back"));
            o.put("externalUrl", prefs.getString("external_url", ""));
            o.put("packId", pack.id);
            o.put("model", pack.name);
            o.put("format", pack.format);
            o.put("provider", detector.provider());
            o.put("classes", pack.numClasses());
            o.put("live", liveActive);
            o.put("previewFps", Math.round(measuredPreviewFps * 10f) / 10f);
            o.put("vlmReady", true);
            o.put("packsDir", detector.packsDir().getAbsolutePath());
            o.put("hasCameraPermission", context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED);
        } catch (Exception ignored) {}
        return o;
    }

    JSONObject listPacksJson() {
        JSONObject o = new JSONObject();
        try {
            YoloDetector.ModelPack active = detector.activePack();
            JSONArray arr = new JSONArray();
            for (YoloDetector.ModelPack p : detector.listPacks()) {
                arr.put(p.toJson(p.id.equals(active.id)));
            }
            o.put("ok", true);
            o.put("dir", detector.packsDir().getAbsolutePath());
            o.put("activeId", active.id);
            o.put("packs", arr);
        } catch (Exception e) {
            try { o.put("ok", false); o.put("message", e.getMessage()); } catch (Exception ignored) {}
        }
        return o;
    }

    JSONObject selectPack(String packId) {
        YoloDetector.ModelPack selected = detector.selectPack(packId);
        prefs.edit().putString("pack_id", selected.id).commit();
        clearLastResult();
        JSONObject o = listPacksJson();
        try {
            o.put("selected", selected.toJson(true));
        } catch (Exception ignored) {}
        return o;
    }

    void setConfig(String source, String externalUrl) {
        SharedPreferences.Editor ed = prefs.edit();
        if ("back".equals(source) || "front".equals(source) || "external".equals(source) || "k230".equals(source)) {
            ed.putString("source", source);
        }
        if (externalUrl != null) {
            ed.putString("external_url", externalUrl.trim());
        }
        ed.commit();
    }

    synchronized JSONObject lastResult() {
        JSONObject o = lastResult == null ? new JSONObject() : lastResult;
        try {
            if (!lastSnapshotB64.isEmpty() && !o.has("snapshot")) {
                JSONObject copy = new JSONObject(o.toString());
                copy.put("snapshot", lastSnapshotB64);
                return copy;
            }
        } catch (Exception ignored) {}
        return o;
    }

    synchronized void clearLastResult() {
        lastResult = null;
        lastSnapshotB64 = "";
    }

    synchronized void stopLive() {
        liveActive = false;
        liveEpoch++;
        if (externalCall != null) {
            externalCall.cancel();
            externalCall = null;
        }
        measuredPreviewFps = 0f;
        previewFrameCount = 0;
        previewFpsWindowStart = 0L;
        lastInferMs = 0L;
        if (liveSession != null) {
            try { liveSession.stopRepeating(); } catch (Exception ignored) {}
            try { liveSession.close(); } catch (Exception ignored) {}
            liveSession = null;
        }
        if (liveDevice != null) {
            try { liveDevice.close(); } catch (Exception ignored) {}
            liveDevice = null;
        }
        if (liveReader != null) {
            try { liveReader.close(); } catch (Exception ignored) {}
            liveReader = null;
        }
        if (previewSurface != null) {
            try { previewSurface.release(); } catch (Exception ignored) {}
            previewSurface = null;
        }
        if (overlayView != null) overlayView.clear();
    }

    /**
     * Plan C single-shot silent capture for conversational vision ("look at what's on my desk"):
     * grabs one stabilized frame, runs offline YOLOX-S, releases the camera immediately,
     * and caches the structured summary + JPEG snapshot for context injection.
     */
    synchronized void captureOnce(String requestedSource, String externalUrlOverride, Listener listener) {
        if (closed) {
            listener.onResult(errorJson("视觉模块已关闭。", false));
            return;
        }
        stopLive();
        final String source = ("back".equals(requestedSource) || "front".equals(requestedSource) || "external".equals(requestedSource))
                ? requestedSource
                : prefs.getString("source", "back");
        final String extUrl = (externalUrlOverride != null && !externalUrlOverride.trim().isEmpty())
                ? externalUrlOverride.trim()
                : prefs.getString("external_url", "");

        final int epoch = ++liveEpoch;
        liveActive = true;
        final AtomicBoolean finished = new AtomicBoolean(false);
        final Listener onceListener = data -> {
            if (finished.compareAndSet(false, true)) {
                try { data.put("once", true); } catch (Exception ignored) {}
                stopLive();
                listener.onResult(data);
            }
        };

        mainHandler.postDelayed(() -> {
            if (liveEpoch == epoch && finished.compareAndSet(false, true)) {
                stopLive();
                JSONObject err = errorJson("快速看一眼超时，已跳过视觉补充。", false);
                try { err.put("once", true); err.put("timeout", true); } catch (Exception ignored) {}
                listener.onResult(err);
            }
        }, 3800L);

        if ("external".equals(source)) {
            inferExec.execute(() -> {
                Bitmap frame = null;
                try {
                    frame = captureExternalSnapshot(epoch, extUrl);
                    YoloDetector.Output out = detector.detect(frame);
                    lastInferMs = out.inferenceMs;
                    JSONObject res = buildResultJson("external", frame, out, false, true);
                    lastResult = res;
                    onceListener.onResult(res);
                } catch (Exception e) {
                    onceListener.onResult(errorJson(e.getMessage() != null ? e.getMessage() : "外接摄像头抓取失败", false));
                } finally {
                    if (frame != null && !frame.isRecycled()) frame.recycle();
                }
            });
            return;
        }

        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            JSONObject err = errorJson("未开启摄像头权限。", false);
            try { err.put("needPermission", true); } catch (Exception ignored) {}
            onceListener.onResult(err);
            return;
        }

        final boolean useFront = "front".equals(source);
        CameraManager mgr = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (mgr == null) {
            onceListener.onResult(errorJson("当前设备无可用相机服务。", false));
            return;
        }
        String cameraId = null;
        int sensorOrientation = 90;
        int targetFacing = useFront ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
        try {
            for (String id : mgr.getCameraIdList()) {
                CameraCharacteristics cc = mgr.getCameraCharacteristics(id);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == targetFacing) {
                    cameraId = id;
                    Integer orient = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    sensorOrientation = orient == null ? 90 : orient;
                    break;
                }
            }
        } catch (Exception e) {
            onceListener.onResult(errorJson("读取摄像头失败。", false));
            return;
        }
        if (cameraId == null) {
            onceListener.onResult(errorJson(useFront ? "未找到前置摄像头。" : "未找到后置摄像头。", false));
            return;
        }

        final int sensorOrientFinal = sensorOrientation;
        final String sourceTag = useFront ? "front" : "back";
        Handler h = handler();
        ImageReader reader = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 3);
        liveReader = reader;
        final int[] frameSeq = new int[]{0};

        reader.setOnImageAvailableListener(r -> {
            Image img = null;
            try {
                img = r.acquireLatestImage();
                if (img == null) return;
                if (!liveActive || liveEpoch != epoch || closed || finished.get()) return;
                if (++frameSeq[0] < 5) return;
                if (!inferBusy.compareAndSet(false, true)) return;

                int rotation = computeRotationDegrees(sensorOrientFinal, useFront);
                final Bitmap frame = yuvToBitmap(img, rotation, useFront);
                stopLive();
                inferExec.execute(() -> {
                    try {
                        YoloDetector.Output out = detector.detect(frame);
                        lastInferMs = out.inferenceMs;
                        lastSnapshotB64 = encodePreviewJpeg(frame);
                        JSONObject res = buildResultJson(sourceTag, frame, out, false, false);
                        lastResult = res;
                        onceListener.onResult(res);
                    } catch (Exception ex) {
                        onceListener.onResult(errorJson("快速识物失败：" + ex.getMessage(), false));
                    } finally {
                        if (!frame.isRecycled()) frame.recycle();
                        inferBusy.set(false);
                    }
                });
            } catch (Exception ignored) {
                inferBusy.set(false);
            } finally {
                if (img != null) img.close();
            }
        }, h);

        try {
            mgr.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    synchronized (VisionCameraController.this) {
                        if (!liveActive || liveEpoch != epoch || closed || finished.get()) {
                            camera.close();
                            return;
                        }
                        liveDevice = camera;
                    }
                    try {
                        camera.createCaptureSession(java.util.Collections.singletonList(reader.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(CameraCaptureSession session) {
                                        synchronized (VisionCameraController.this) {
                                            if (!liveActive || liveEpoch != epoch || closed || finished.get()) {
                                                session.close();
                                                return;
                                            }
                                            liveSession = session;
                                        }
                                        try {
                                            CaptureRequest.Builder req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                            req.addTarget(reader.getSurface());
                                            req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
                                            req.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                            req.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO);
                                            session.setRepeatingRequest(req.build(), null, h);
                                        } catch (Exception ex) {
                                            onceListener.onResult(errorJson("快速抓拍启动失败。", false));
                                        }
                                    }
                                    @Override public void onConfigureFailed(CameraCaptureSession session) {
                                        onceListener.onResult(errorJson("快速抓拍会话配置失败。", false));
                                    }
                                }, h);
                    } catch (Exception ex) {
                        onceListener.onResult(errorJson("快速抓拍会话创建失败。", false));
                    }
                }
                @Override public void onDisconnected(CameraDevice camera) {
                    onceListener.onResult(errorJson("摄像头已断开。", false));
                }
                @Override public void onError(CameraDevice camera, int error) {
                    onceListener.onResult(errorJson("摄像头忙碌（错误码 " + error + "）。", false));
                }
            }, h);
        } catch (Exception ex) {
            onceListener.onResult(errorJson("无法打开摄像头：" + ex.getMessage(), false));
        }
    }

    synchronized void startLive(String requestedSource, String externalUrlOverride, Listener listener) {
        if (closed) {
            listener.onResult(errorJson("视觉模块已关闭。", false));
            return;
        }
        stopLive();
        clearLastResult();
        final String source = ("back".equals(requestedSource) || "front".equals(requestedSource) || "external".equals(requestedSource))
                ? requestedSource
                : prefs.getString("source", "back");
        final String extUrl = (externalUrlOverride != null && !externalUrlOverride.trim().isEmpty())
                ? externalUrlOverride.trim()
                : prefs.getString("external_url", "");
        setConfig(source, extUrl);

        final int epoch = ++liveEpoch;
        liveActive = true;

        if ("external".equals(source)) {
            startExternalLoop(epoch, extUrl, listener);
            return;
        }

        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            liveActive = false;
            JSONObject err = errorJson("需要开启摄像头权限才能开启动态识别。", false);
            try { err.put("needPermission", true); } catch (Exception ignored) {}
            listener.onResult(err);
            return;
        }

        // Wait briefly if TextureView surface is still attaching on UI thread
        startLocalWhenSurfaceReady(epoch, "front".equals(source), listener, 0);
    }

    private void startLocalWhenSurfaceReady(int epoch, boolean useFront, Listener listener, int attempt) {
        if (!liveActive || liveEpoch != epoch || closed) return;
        TextureView tv = previewView;
        if (tv != null && !tv.isAvailable() && attempt < 15) {
            mainHandler.postDelayed(() -> startLocalWhenSurfaceReady(epoch, useFront, listener, attempt + 1), 40);
            return;
        }
        startLocalLiveCamera(epoch, useFront, listener);
    }

    private void startExternalLoop(int epoch, String url, Listener listener) {
        inferExec.execute(() -> {
            while (liveActive && liveEpoch == epoch && !closed) {
                long t0 = SystemClock.elapsedRealtime();
                Bitmap frame = null;
                try {
                    frame = captureExternalSnapshot(epoch, url);
                    if (!liveActive || liveEpoch != epoch) return;
                    YoloDetector.Output out = detector.detect(frame);
                    JSONObject res = buildResultJson("external", frame, out, true, true);
                    publishResult(epoch, res, "", out, false, listener);
                } catch (Exception e) {
                    if (liveActive && liveEpoch == epoch) {
                        listener.onResult(errorJson(e instanceof SnapshotException ? e.getMessage() : "外接摄像头拉流失败，请检查地址和连接。", true));
                    }
                    try { Thread.sleep(900); } catch (InterruptedException ie) { break; }
                    continue;
                } finally {
                    if (frame != null && !frame.isRecycled()) frame.recycle();
                }
                long spent = SystemClock.elapsedRealtime() - t0;
                long wait = Math.max(60L, 250L - spent);
                try { Thread.sleep(wait); } catch (InterruptedException ie) { break; }
            }
        });
    }

    private void startLocalLiveCamera(int epoch, boolean useFront, Listener listener) {
        CameraManager mgr = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (mgr == null) {
            stopLive();
            listener.onResult(errorJson("当前设备无可用相机服务。", false));
            return;
        }

        String cameraId = null;
        int sensorOrientation = 90;
        Range<Integer> bestFpsRange = null;
        int targetFacing = useFront ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
        try {
            for (String id : mgr.getCameraIdList()) {
                CameraCharacteristics cc = mgr.getCameraCharacteristics(id);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == targetFacing) {
                    cameraId = id;
                    Integer orient = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    sensorOrientation = orient == null ? 90 : orient;
                    Range<Integer>[] ranges = cc.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                    if (ranges != null) {
                        // Prefer dynamic [15,30] or [20,30] over locked [30,30] so indoor lighting stays
                        // bright and crisp for YOLOX-S accuracy while still running 24-30 FPS in good light.
                        for (Range<Integer> r : ranges) {
                            if (r.getUpper() == 30 && r.getLower() >= 15 && r.getLower() <= 24) {
                                if (bestFpsRange == null || r.getLower() > bestFpsRange.getLower()) {
                                    bestFpsRange = r;
                                }
                            }
                        }
                        if (bestFpsRange == null) {
                            for (Range<Integer> r : ranges) {
                                if (r.getUpper() >= 24 && r.getUpper() <= 30 && r.getLower() < r.getUpper()) {
                                    bestFpsRange = r;
                                    break;
                                }
                            }
                        }
                    }
                    break;
                }
            }
        } catch (Exception e) {
            stopLive();
            listener.onResult(errorJson("读取摄像头列表失败。", false));
            return;
        }
        if (cameraId == null) {
            stopLive();
            listener.onResult(errorJson(useFront ? "未找到前置摄像头。" : "未找到后置摄像头。", false));
            return;
        }

        final int sensorOrientFinal = sensorOrientation;
        final Range<Integer> fpsRangeFinal = bestFpsRange;
        final String sourceTag = useFront ? "front" : "back";
        Handler h = handler();
        ImageReader reader = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 3);
        liveReader = reader;

        // Bind hardware 30 FPS TextureView surface if attached & available
        Surface pSurface = null;
        TextureView tv = previewView;
        if (tv != null && tv.isAvailable()) {
            SurfaceTexture st = tv.getSurfaceTexture();
            if (st != null) {
                st.setDefaultBufferSize(640, 480);
                pSurface = new Surface(st);
                previewSurface = pSurface;
                applyPreviewTransform(tv, useFront);
            }
        }
        final Surface finalPreviewSurface = pSurface;

        reader.setOnImageAvailableListener(r -> {
            Image img = null;
            try {
                img = r.acquireLatestImage();
                if (img == null) return;
                if (!liveActive || liveEpoch != epoch || closed) return;
                if (!inferBusy.compareAndSet(false, true)) return;

                int rotation = computeRotationDegrees(sensorOrientFinal, useFront);
                final Bitmap frame = yuvToBitmap(img, rotation, useFront);
                inferExec.execute(() -> {
                    try {
                        if (!liveActive || liveEpoch != epoch || closed) return;
                        YoloDetector.Output out = detector.detect(frame);
                        boolean includeSnap = (finalPreviewSurface == null);
                        JSONObject res = buildResultJson(sourceTag, frame, out, true, includeSnap);
                        String snapshot = includeSnap ? "" : encodePreviewJpeg(frame);
                        publishResult(epoch, res, snapshot, out, true, listener);
                    } catch (Exception ex) {
                        if (liveActive && liveEpoch == epoch) {
                            listener.onResult(errorJson("本帧识别失败，请稍候。", true));
                        }
                    } finally {
                        if (!frame.isRecycled()) frame.recycle();
                        inferBusy.set(false);
                    }
                });
            } catch (Exception ignored) {
                inferBusy.set(false);
            } finally {
                if (img != null) img.close();
            }
        }, h);

        try {
            mgr.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    synchronized (VisionCameraController.this) {
                        if (!liveActive || liveEpoch != epoch || closed) {
                            camera.close();
                            return;
                        }
                        liveDevice = camera;
                    }
                    try {
                        List<Surface> targets = new ArrayList<>();
                        if (finalPreviewSurface != null) targets.add(finalPreviewSurface);
                        targets.add(reader.getSurface());

                        camera.createCaptureSession(targets,
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(CameraCaptureSession session) {
                                        synchronized (VisionCameraController.this) {
                                            if (!liveActive || liveEpoch != epoch || closed) {
                                                session.close();
                                                return;
                                            }
                                            liveSession = session;
                                        }
                                        try {
                                            CaptureRequest.Builder req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                            if (finalPreviewSurface != null) req.addTarget(finalPreviewSurface);
                                            req.addTarget(reader.getSurface());
                                            req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
                                            req.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                            req.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO);
                                            if (fpsRangeFinal != null) {
                                                req.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRangeFinal);
                                            }
                                            session.setRepeatingRequest(req.build(), null, h);
                                        } catch (Exception ex) {
                                            stopLive();
                                            listener.onResult(errorJson("启动实时预览失败。", false));
                                        }
                                    }
                                    @Override public void onConfigureFailed(CameraCaptureSession session) {
                                        stopLive();
                                        listener.onResult(errorJson("相机会话配置失败。", false));
                                    }
                                }, h);
                    } catch (Exception ex) {
                        stopLive();
                        listener.onResult(errorJson("创建相机会话失败。", false));
                    }
                }
                @Override public void onDisconnected(CameraDevice camera) {
                    stopLive();
                    listener.onResult(errorJson("摄像头已断开。", false));
                }
                @Override public void onError(CameraDevice camera, int error) {
                    stopLive();
                    listener.onResult(errorJson("摄像头忙碌或出错（错误码 " + error + "）。", false));
                }
            }, h);
        } catch (SecurityException se) {
            stopLive();
            listener.onResult(errorJson("摄像头权限未开启。", false));
        } catch (Exception ex) {
            stopLive();
            listener.onResult(errorJson("无法打开摄像头：" + ex.getMessage(), false));
        }
    }

    /**
     * Standard Android Camera2 TextureView transform (matches Google Camera2Basic):
     * compensates for HAL's natural-portrait SurfaceTexture orientation when activity is landscape,
     * keeping the 640x480 4:3 buffer upright, unstretched, and pixel-aligned with YOLO boxes.
     */
    private void applyPreviewTransform(TextureView tv, boolean useFront) {
        mainHandler.post(() -> {
            int vw = tv.getWidth(), vh = tv.getHeight();
            if (vw < 2 || vh < 2) return;
            int rot = Surface.ROTATION_90;
            try {
                WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
                rot = wm.getDefaultDisplay().getRotation();
            } catch (Exception ignored) {}

            Matrix mx = new Matrix();
            RectF viewRect = new RectF(0f, 0f, vw, vh);
            // Camera2 buffer is 640x480; in ROTATION_90/270 SurfaceTexture reports swapped portrait axes (480x640)
            RectF bufferRect = new RectF(0f, 0f, 480f, 640f);
            float cx = viewRect.centerX(), cy = viewRect.centerY();

            if (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) {
                bufferRect.offset(cx - bufferRect.centerX(), cy - bufferRect.centerY());
                mx.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL);
                float scale = Math.max((float) vh / 480f, (float) vw / 640f);
                mx.postScale(scale, scale, cx, cy);
                mx.postRotate(90f * (rot - 2), cx, cy);
            } else if (rot == Surface.ROTATION_180) {
                mx.postRotate(180f, cx, cy);
            }
            // Note: Camera2 SurfaceTexture already applies horizontal mirroring for front cameras;
            // do not mirror a second time, so preview matches yuvToBitmap(..., mirrorHorizontal=true) 1:1.
            tv.setTransform(mx);
        });
    }

    private int computeRotationDegrees(int sensorOrientation, boolean isFront) {
        int displayDegrees = 90;
        try {
            WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            int rot = wm.getDefaultDisplay().getRotation();
            if (rot == Surface.ROTATION_0) displayDegrees = 0;
            else if (rot == Surface.ROTATION_90) displayDegrees = 90;
            else if (rot == Surface.ROTATION_180) displayDegrees = 180;
            else if (rot == Surface.ROTATION_270) displayDegrees = 270;
        } catch (Exception ignored) {}
        if (isFront) return (sensorOrientation + displayDegrees) % 360;
        return (sensorOrientation - displayDegrees + 360) % 360;
    }

    private static Bitmap yuvToBitmap(Image img, int rotationDegrees, boolean mirrorHorizontal) {
        int w = img.getWidth();
        int h = img.getHeight();
        Image.Plane[] planes = img.getPlanes();
        ByteBuffer yBuf = planes[0].getBuffer();
        ByteBuffer uBuf = planes[1].getBuffer();
        ByteBuffer vBuf = planes[2].getBuffer();
        int yRowStride = planes[0].getRowStride();
        int uvRowStride = planes[1].getRowStride();
        int uvPixelStride = planes[1].getPixelStride();

        int[] argb = new int[w * h];
        for (int row = 0; row < h; row++) {
            int yRow = row * yRowStride;
            int uvRow = (row >> 1) * uvRowStride;
            int outRow = row * w;
            for (int col = 0; col < w; col++) {
                int y = yBuf.get(yRow + col) & 0xFF;
                int uvIdx = uvRow + (col >> 1) * uvPixelStride;
                int u = (uBuf.get(uvIdx) & 0xFF) - 128;
                int v = (vBuf.get(uvIdx) & 0xFF) - 128;
                int r = y + ((1436 * v) >> 10);
                int g = y - ((352 * u + 731 * v) >> 10);
                int b = y + ((1815 * u) >> 10);
                if (r < 0) r = 0; else if (r > 255) r = 255;
                if (g < 0) g = 0; else if (g > 255) g = 255;
                if (b < 0) b = 0; else if (b > 255) b = 255;
                argb[outRow + col] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        Bitmap raw = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        if (rotationDegrees == 0 && !mirrorHorizontal) return raw;
        Matrix mx = new Matrix();
        if (rotationDegrees != 0) mx.postRotate(rotationDegrees);
        if (mirrorHorizontal) mx.postScale(-1f, 1f);
        Bitmap transformed = Bitmap.createBitmap(raw, 0, 0, w, h, mx, false);
        raw.recycle();
        return transformed;
    }

    private synchronized void publishResult(int epoch, JSONObject result, String snapshot,
                                            YoloDetector.Output output, boolean nativePreview, Listener listener) {
        if (!liveActive || liveEpoch != epoch || closed) return;
        lastInferMs = output.inferenceMs;
        lastResult = result;
        lastSnapshotB64 = snapshot;
        if (nativePreview && overlayView != null) overlayView.updateDetections(output.items, formatBadge());
        listener.onResult(result);
    }

    private static final class SnapshotException extends IOException {
        SnapshotException(String message) { super(message); }
    }

    private static boolean allowedSnapshotHost(HttpUrl url) {
        if (url == null || !url.username().isEmpty() || !url.password().isEmpty()) return false;
        if (url.isHttps()) return true;
        String host = url.host();
        return "127.0.0.1".equals(host) || CallConnection.privateIp(host);
    }

    private Bitmap captureExternalSnapshot(int epoch, String url) throws IOException {
        if (url == null || url.isEmpty()) {
            throw new SnapshotException("请填写外接摄像头的快照地址。");
        }
        HttpUrl target = HttpUrl.parse(url);
        if (!allowedSnapshotHost(target)) {
            throw new SnapshotException("请输入局域网 IP 的 HTTP 地址或 HTTPS 地址，凭据请勿写入地址。");
        }
        Call call = http.newCall(new Request.Builder().url(target).get().build());
        synchronized (this) {
            if (!liveActive || liveEpoch != epoch || closed) throw new IOException("Capture ended");
            externalCall = call;
        }
        try (Response resp = call.execute()) {
            if (!resp.isSuccessful() || resp.body() == null) {
                throw new SnapshotException("外接摄像头未响应（HTTP " + resp.code() + "）。");
            }
            if (resp.body().contentLength() > MAX_SNAPSHOT_BYTES) throw new SnapshotException("快照文件太大。");
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (InputStream input = resp.body().byteStream()) {
                byte[] chunk = new byte[8192];
                for (int count; (count = input.read(chunk)) != -1;) {
                    if (buffer.size() + count > MAX_SNAPSHOT_BYTES) throw new SnapshotException("快照文件太大。");
                    buffer.write(chunk, 0, count);
                }
            }
            byte[] bytes = buffer.toByteArray();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                    || (!"image/jpeg".equals(bounds.outMimeType) && !"image/png".equals(bounds.outMimeType)))
                throw new SnapshotException("只支持 JPEG/PNG 快照。");
            if ((long) bounds.outWidth * bounds.outHeight > MAX_SNAPSHOT_PIXELS)
                throw new SnapshotException("快照分辨率太高。");
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp == null) throw new SnapshotException("快照解码失败。");
            return bmp;
        } finally {
            synchronized (this) { if (externalCall == call) externalCall = null; }
        }
    }

    private String encodePreviewJpeg(Bitmap frame) {
        int tw = Math.min(400, frame.getWidth());
        int th = Math.max(1, Math.round(frame.getHeight() * (tw / (float) frame.getWidth())));
        Bitmap preview = (tw == frame.getWidth()) ? frame : Bitmap.createScaledBitmap(frame, tw, th, true);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        preview.compress(Bitmap.CompressFormat.JPEG, 70, baos);
        if (preview != frame) preview.recycle();
        return "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
    }

    private JSONObject buildResultJson(String source, Bitmap frame, YoloDetector.Output out, boolean live, boolean includeSnapshot) {
        JSONObject res = new JSONObject();
        try {
            JSONArray arr = new JSONArray();
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (YoloDetector.Detection d : out.items) {
                arr.put(d.toJson());
                counts.put(d.zh, counts.getOrDefault(d.zh, 0) + 1);
            }
            String summary;
            if (counts.isEmpty()) {
                summary = "实时扫描中 · 暂未检测到明确物品";
            } else {
                StringBuilder sb = new StringBuilder("识别到：");
                boolean first = true;
                for (Map.Entry<String, Integer> e : counts.entrySet()) {
                    if (!first) sb.append("、");
                    first = false;
                    sb.append(e.getKey());
                    if (e.getValue() > 1) sb.append("×").append(e.getValue());
                }
                summary = sb.toString();
            }

            YoloDetector.ModelPack pack = detector.activePack();
            res.put("ok", true);
            res.put("live", live);
            res.put("nativePreview", !includeSnapshot);
            res.put("source", source);
            res.put("packId", pack.id);
            res.put("model", pack.name);
            res.put("provider", detector.provider());
            res.put("previewFps", Math.round(measuredPreviewFps * 10f) / 10f);
            res.put("inferenceMs", out.inferenceMs);
            res.put("width", frame.getWidth());
            res.put("height", frame.getHeight());
            res.put("items", arr);
            res.put("summary", summary);
            res.put("capturedAt", System.currentTimeMillis());
            if (includeSnapshot) {
                String b64 = encodePreviewJpeg(frame);
                lastSnapshotB64 = b64;
                res.put("snapshot", b64);
            }
            res.put("vlmReady", true);
        } catch (Exception ignored) {}
        return res;
    }

    private JSONObject errorJson(String message, boolean live) {
        try { DiagLogger.get(context).error("VISION", "VISION_ERROR", "live=" + live); } catch (Exception ignored) {}
        JSONObject o = new JSONObject();
        try {
            o.put("ok", false);
            o.put("live", live);
            o.put("message", message);
        } catch (Exception ignored) {}
        return o;
    }

    synchronized void close() {
        closed = true;
        stopLive();
        inferExec.shutdownNow();
        detector.close();
        if (camThread != null) {
            try { camThread.quitSafely(); } catch (Exception ignored) {}
            camThread = null;
            camHandler = null;
        }
    }
}
