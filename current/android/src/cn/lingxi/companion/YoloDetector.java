package cn.lingxi.companion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.os.SystemClock;
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Hot-swappable offline ONNX object detector running on bundled libonnxruntime.so (v1.17.1) via JNA.
 * Supports:
 * - Built-in Apache-2.0 YOLOX-S (640x640, COCO 80 classes)
 * - External user packs dropped in /sdcard/Android/data/cn.lingxi.companion/files/vision-packs/<id>/
 *   containing model.onnx + pack.json with format: "yolox" | "yolov8" (incl. YOLO-World/v11) | "yolov10".
 */
final class YoloDetector {
    static final String BUILTIN_PACK_ID = "builtin-yolox-s";

    private static final int ORT_API_VERSION = 17;
    private static final long BUILTIN_EXPECTED_BYTES = 35858002L;

    // Verified OrtApi 1.17.1 function pointer indices from official onnxruntime_c_api.h
    private static final int SLOT_GET_ERROR_MESSAGE = 2;
    private static final int SLOT_CREATE_ENV = 3;
    private static final int SLOT_CREATE_SESSION = 7;
    private static final int SLOT_RUN = 9;
    private static final int SLOT_CREATE_SESSION_OPTIONS = 10;
    private static final int SLOT_SET_OPT_LEVEL = 23;
    private static final int SLOT_SET_INTRA_THREADS = 24;
    private static final int SLOT_CREATE_TENSOR_WITH_DATA = 49;
    private static final int SLOT_GET_TENSOR_MUTABLE_DATA = 51;
    private static final int SLOT_CREATE_CPU_MEMORY_INFO = 69;
    private static final int SLOT_RELEASE_ENV = 92;
    private static final int SLOT_RELEASE_STATUS = 93;
    private static final int SLOT_RELEASE_MEMORY_INFO = 94;
    private static final int SLOT_RELEASE_SESSION = 95;
    private static final int SLOT_RELEASE_VALUE = 96;
    private static final int SLOT_RELEASE_SESSION_OPTIONS = 100;

    static final String[] COCO_EN = {
        "person","bicycle","car","motorcycle","airplane","bus","train","truck","boat","traffic light",
        "fire hydrant","stop sign","parking meter","bench","bird","cat","dog","horse","sheep","cow",
        "elephant","bear","zebra","giraffe","backpack","umbrella","handbag","tie","suitcase","frisbee",
        "skis","snowboard","sports ball","kite","baseball bat","baseball glove","skateboard","surfboard","tennis racket","bottle",
        "wine glass","cup","fork","knife","spoon","bowl","banana","apple","sandwich","orange",
        "broccoli","carrot","hot dog","pizza","donut","cake","chair","couch","potted plant","bed",
        "dining table","toilet","tv","laptop","mouse","remote","keyboard","cell phone","microwave","oven",
        "toaster","sink","refrigerator","book","clock","vase","scissors","teddy bear","hair drier","toothbrush"
    };

    static final String[] COCO_ZH = {
        "人","自行车","汽车","摩托车","飞机","公交车","火车","卡车","船","红绿灯",
        "消防栓","停止标志","停车计时器","长椅","鸟","猫","狗","马","羊","牛",
        "大象","熊","斑马","长颈鹿","背包","雨伞","手提包","领带","行李箱","飞盘",
        "滑雪板","单板","球类","风筝","棒球棒","棒球手套","滑板","冲浪板","网球拍","瓶子",
        "红酒杯","杯子","叉子","刀","勺子","碗","香蕉","苹果","三明治","橙子",
        "西兰花","胡萝卜","热狗","披萨","甜甜圈","蛋糕","椅子","沙发","盆栽","床",
        "餐桌","马桶","电视","笔记本电脑","鼠标","遥控器","键盘","手机","微波炉","烤箱",
        "烤面包机","洗手池","冰箱","书","时钟","花瓶","剪刀","泰迪熊","吹风机","牙刷"
    };

    static final class ModelPack {
        final String id;
        final String name;
        final String format; // "yolox" | "yolov8" | "yolov10"
        final int inputSize;
        final String inputName;
        final String outputName;
        final boolean rgb;
        final boolean normalize;
        final float confThreshold;
        final float nmsIouThreshold;
        final int maxDets;
        final String[] labelsEn;
        final String[] labelsZh;
        final boolean builtin;
        final File modelFile; // null for builtin until extracted
        final long sizeBytes;

        ModelPack(String id, String name, String format, int inputSize, String inputName, String outputName,
                  boolean rgb, boolean normalize, float confThreshold, float nmsIouThreshold, int maxDets,
                  String[] labelsEn, String[] labelsZh, boolean builtin, File modelFile, long sizeBytes) {
            this.id = id;
            this.name = name;
            this.format = format;
            this.inputSize = inputSize;
            this.inputName = inputName;
            this.outputName = outputName;
            this.rgb = rgb;
            this.normalize = normalize;
            this.confThreshold = confThreshold;
            this.nmsIouThreshold = nmsIouThreshold;
            this.maxDets = maxDets;
            this.labelsEn = labelsEn;
            this.labelsZh = labelsZh;
            this.builtin = builtin;
            this.modelFile = modelFile;
            this.sizeBytes = sizeBytes;
        }

        int numClasses() {
            return labelsEn.length;
        }

        JSONObject toJson(boolean active) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("name", name);
                o.put("format", format);
                o.put("inputSize", inputSize);
                o.put("classes", labelsEn.length);
                o.put("builtin", builtin);
                o.put("active", active);
                o.put("sizeMb", Math.round(sizeBytes / 104857.6) / 10.0);
            } catch (Exception ignored) {}
            return o;
        }
    }

    static final class Detection {
        final int classId;
        final String label;
        final String zh;
        final float score;
        final float x1, y1, x2, y2; // normalized [0..1]
        Detection(int classId, String label, String zh, float score, float x1, float y1, float x2, float y2) {
            this.classId = classId;
            this.label = label;
            this.zh = zh;
            this.score = score;
            this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2;
        }
        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", classId);
                o.put("label", label);
                o.put("zh", zh);
                o.put("score", Math.round(score * 1000.0) / 1000.0);
                JSONArray box = new JSONArray();
                box.put(Math.round(x1 * 1000.0) / 1000.0);
                box.put(Math.round(y1 * 1000.0) / 1000.0);
                box.put(Math.round(x2 * 1000.0) / 1000.0);
                box.put(Math.round(y2 * 1000.0) / 1000.0);
                o.put("box", box);
            } catch (Exception ignored) {}
            return o;
        }
    }

    static final class Output {
        final List<Detection> items;
        final long inferenceMs;
        Output(List<Detection> items, long inferenceMs) {
            this.items = items;
            this.inferenceMs = inferenceMs;
        }
    }

    private final Context context;
    private Pointer ortApi;
    private Pointer env;
    private Pointer session;
    private Pointer memInfo;
    private String activeProvider = "CPU-4T";
    private boolean ortReady;
    private boolean sessionReady;
    private boolean closed;

    private ModelPack activePack;

    // Cached C API functions
    private Function fnGetErrorMessage, fnCreateEnv, fnCreateSession, fnRun;
    private Function fnCreateSessionOptions, fnSetOptLevel, fnSetIntraThreads;
    private Function fnCreateTensorWithData, fnGetTensorMutableData, fnCreateCpuMemInfo;
    private Function fnReleaseEnv, fnReleaseStatus, fnReleaseMemInfo, fnReleaseSession, fnReleaseValue, fnReleaseSessionOptions;

    // Reusable buffers sized for activePack.inputSize
    private Bitmap letterboxBmp;
    private Canvas letterboxCanvas;
    private final Paint letterboxPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix letterboxMatrix = new Matrix();
    private int[] pixelsBuf;
    private float[] inputFloatsBuf;
    private Memory inputMemBuf;
    private Memory shapeMemBuf;
    private Memory inNameStr, outNameStr, inNamesArr, outNamesArr, inValsArr, outValsArr;

    // Dynamic YOLOX anchor grid for current inputSize
    private int numAnchors;
    private int[] gridX;
    private int[] gridY;
    private int[] gridStride;

    YoloDetector(Context context) {
        this.context = context.getApplicationContext();
        this.activePack = builtinPack();
        ensurePacksDir();
    }

    private static ModelPack builtinPack() {
        return new ModelPack(
                BUILTIN_PACK_ID,
                "YOLOX-S 640 · 日常80类 (内置)",
                "yolox",
                640,
                "images",
                "output",
                false,
                false,
                0.28f,
                0.45f,
                15,
                COCO_EN,
                COCO_ZH,
                true,
                null,
                BUILTIN_EXPECTED_BYTES
        );
    }

    File packsDir() {
        File ext = context.getExternalFilesDir(null);
        File base = ext != null ? ext : context.getFilesDir();
        return new File(base, "vision-packs");
    }

    private void ensurePacksDir() {
        try {
            File dir = packsDir();
            if (!dir.isDirectory()) dir.mkdirs();
        } catch (Exception ignored) {}
    }

    synchronized ModelPack activePack() {
        return activePack;
    }

    synchronized List<ModelPack> listPacks() {
        ensurePacksDir();
        List<ModelPack> list = new ArrayList<>();
        list.add(builtinPack());
        File root = packsDir();
        File[] children = root.listFiles();
        if (children != null) {
            Arrays.sort(children, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File sub : children) {
                if (!sub.isDirectory()) continue;
                ModelPack parsed = loadExternalPackMeta(sub);
                if (parsed != null) list.add(parsed);
            }
        }
        return list;
    }

    private ModelPack loadExternalPackMeta(File dir) {
        File onnx = new File(dir, "model.onnx");
        File meta = new File(dir, "pack.json");
        if (!onnx.isFile() || onnx.length() < 1024L || !meta.isFile() || meta.length() > 512 * 1024L) {
            return null;
        }
        try {
            String raw = readTextFile(meta);
            JSONObject obj = new JSONObject(raw);
            String id = obj.optString("id", dir.getName()).trim();
            if (id.isEmpty() || BUILTIN_PACK_ID.equals(id)) id = "ext-" + dir.getName();
            String name = obj.optString("name", id).trim();
            String fmt = obj.optString("format", "yolov8").trim().toLowerCase();
            if (!"yolox".equals(fmt) && !"yolov8".equals(fmt) && !"yolov10".equals(fmt)) {
                fmt = "yolov8";
            }
            int inputSize = obj.optInt("inputSize", 640);
            if (inputSize < 160 || inputSize > 1280 || (inputSize % 32 != 0)) inputSize = 640;
            String defaultOut = "yolox".equals(fmt) ? "output" : "output0";
            String inputName = obj.optString("inputName", "images").trim();
            String outputName = obj.optString("outputName", defaultOut).trim();
            boolean rgb = obj.optBoolean("rgb", !"yolox".equals(fmt));
            boolean normalize = obj.optBoolean("normalize", !"yolox".equals(fmt));
            float conf = (float) obj.optDouble("conf", 0.28);
            if (conf < 0.05f || conf > 0.95f) conf = 0.28f;
            float iou = (float) obj.optDouble("iou", 0.45);
            if (iou < 0.1f || iou > 0.95f) iou = 0.45f;
            int maxDets = obj.optInt("maxDets", "yolov10".equals(fmt) ? 300 : 15);
            if (maxDets < 1 || maxDets > 300) maxDets = 15;

            JSONArray arrEn = obj.optJSONArray("labels");
            if (arrEn == null || arrEn.length() < 1 || arrEn.length() > 2000) return null;
            int count = arrEn.length();
            String[] en = new String[count];
            String[] zh = new String[count];
            JSONArray arrZh = obj.optJSONArray("labelsZh");
            for (int i = 0; i < count; i++) {
                en[i] = arrEn.optString(i, "cls_" + i).trim();
                String z = (arrZh != null && i < arrZh.length()) ? arrZh.optString(i, "").trim() : "";
                zh[i] = z.isEmpty() ? en[i] : z;
            }
            return new ModelPack(id, name, fmt, inputSize, inputName, outputName,
                    rgb, normalize, conf, iou, maxDets, en, zh, false, onnx, onnx.length());
        } catch (Exception e) {
            try { DiagLogger.get(context).warn("VISION_PACK", "Skip invalid pack " + dir.getName(), e.getMessage()); } catch (Exception ignored) {}
            return null;
        }
    }

    private static String readTextFile(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    synchronized ModelPack selectPack(String packId) {
        String wanted = (packId == null || packId.trim().isEmpty()) ? BUILTIN_PACK_ID : packId.trim();
        ModelPack found = null;
        for (ModelPack p : listPacks()) {
            if (p.id.equals(wanted)) {
                found = p;
                break;
            }
        }
        if (found == null) found = builtinPack();
        boolean changed = activePack == null || !activePack.id.equals(found.id)
                || (!found.builtin && (activePack.sizeBytes != found.sizeBytes || activePack.numClasses() != found.numClasses()));
        if (changed) {
            releaseSessionOnly();
            activePack = found;
        }
        return activePack;
    }

    private void releaseSessionOnly() {
        sessionReady = false;
        if (session != null && fnReleaseSession != null) {
            try { fnReleaseSession.invokeVoid(new Object[]{session}); } catch (Exception ignored) {}
        }
        session = null;
        if (letterboxBmp != null && !letterboxBmp.isRecycled()) {
            letterboxBmp.recycle();
        }
        letterboxBmp = null;
        letterboxCanvas = null;
    }

    private Function slot(int index) {
        Pointer ptr = ortApi.getPointer((long) index * Native.POINTER_SIZE);
        if (ptr == null) throw new IllegalStateException("ORT API slot " + index + " is null");
        return Function.getFunction(ptr);
    }

    private void checkStatus(Pointer status, String step) throws IOException {
        if (status == null) return;
        String msg = "unknown";
        try {
            Pointer msgPtr = fnGetErrorMessage.invokePointer(new Object[]{status});
            if (msgPtr != null) msg = msgPtr.getString(0, "UTF-8");
        } finally {
            fnReleaseStatus.invokeVoid(new Object[]{status});
        }
        throw new IOException("ORT " + step + " failed: " + msg);
    }

    private File ensureBuiltinModelFile() throws IOException {
        File dir = new File(context.getFilesDir(), "vision");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create vision dir");
        File oldNano = new File(dir, "yolox_nano.onnx");
        if (oldNano.exists()) oldNano.delete();

        File target = new File(dir, "yolox_s.onnx");
        if (target.isFile() && target.length() == BUILTIN_EXPECTED_BYTES) return target;
        File tmp = new File(dir, "yolox_s.onnx.tmp");
        try (InputStream in = context.getAssets().open("private/yolox_s.onnx");
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        if (target.exists()) target.delete();
        if (!tmp.renameTo(target)) throw new IOException("Cannot finalize yolox_s.onnx");
        return target;
    }

    String provider() {
        return activeProvider;
    }

    private synchronized void ensureOrtEnv() throws IOException {
        if (closed) throw new IOException("YoloDetector is closed");
        if (ortReady) return;

        NativeLibrary lib = NativeLibrary.getInstance("onnxruntime");
        Function getApiBase = lib.getFunction("OrtGetApiBase");
        Pointer apiBase = getApiBase.invokePointer(new Object[]{});
        if (apiBase == null) throw new IOException("OrtGetApiBase returned null");

        Function getApi = Function.getFunction(apiBase.getPointer(0));
        ortApi = getApi.invokePointer(new Object[]{ORT_API_VERSION});
        if (ortApi == null) throw new IOException("OrtGetApi(" + ORT_API_VERSION + ") returned null");

        fnGetErrorMessage = slot(SLOT_GET_ERROR_MESSAGE);
        fnCreateEnv = slot(SLOT_CREATE_ENV);
        fnCreateSession = slot(SLOT_CREATE_SESSION);
        fnRun = slot(SLOT_RUN);
        fnCreateSessionOptions = slot(SLOT_CREATE_SESSION_OPTIONS);
        fnSetOptLevel = slot(SLOT_SET_OPT_LEVEL);
        fnSetIntraThreads = slot(SLOT_SET_INTRA_THREADS);
        fnCreateTensorWithData = slot(SLOT_CREATE_TENSOR_WITH_DATA);
        fnGetTensorMutableData = slot(SLOT_GET_TENSOR_MUTABLE_DATA);
        fnCreateCpuMemInfo = slot(SLOT_CREATE_CPU_MEMORY_INFO);
        fnReleaseEnv = slot(SLOT_RELEASE_ENV);
        fnReleaseStatus = slot(SLOT_RELEASE_STATUS);
        fnReleaseMemInfo = slot(SLOT_RELEASE_MEMORY_INFO);
        fnReleaseSession = slot(SLOT_RELEASE_SESSION);
        fnReleaseValue = slot(SLOT_RELEASE_VALUE);
        fnReleaseSessionOptions = slot(SLOT_RELEASE_SESSION_OPTIONS);

        PointerByReference envRef = new PointerByReference();
        checkStatus(fnCreateEnv.invokePointer(new Object[]{2, "lingxi_vision", envRef}), "CreateEnv");
        env = envRef.getValue();

        PointerByReference memRef = new PointerByReference();
        checkStatus(fnCreateCpuMemInfo.invokePointer(new Object[]{0, 0, memRef}), "CreateCpuMemoryInfo");
        memInfo = memRef.getValue();

        inNamesArr = new Memory(Native.POINTER_SIZE);
        outNamesArr = new Memory(Native.POINTER_SIZE);
        inValsArr = new Memory(Native.POINTER_SIZE);
        outValsArr = new Memory(Native.POINTER_SIZE);
        shapeMemBuf = new Memory(4L * 8L);

        ortReady = true;
    }

    private synchronized void ensureSession() throws IOException {
        ensureOrtEnv();
        if (sessionReady && session != null) return;

        ModelPack pack = activePack;
        File modelFile = pack.builtin ? ensureBuiltinModelFile() : pack.modelFile;
        if (modelFile == null || !modelFile.isFile()) {
            throw new IOException("模型文件不存在：" + pack.name);
        }

        PointerByReference optRef = new PointerByReference();
        checkStatus(fnCreateSessionOptions.invokePointer(new Object[]{optRef}), "CreateSessionOptions");
        Pointer opts = optRef.getValue();
        try {
            checkStatus(fnSetIntraThreads.invokePointer(new Object[]{opts, 4}), "SetIntraOpNumThreads");
            checkStatus(fnSetOptLevel.invokePointer(new Object[]{opts, 2}), "SetOptLevel");
            PointerByReference sessRef = new PointerByReference();
            checkStatus(fnCreateSession.invokePointer(new Object[]{env, modelFile.getAbsolutePath(), opts, sessRef}), "CreateSession");
            session = sessRef.getValue();
            activeProvider = "CPU-4T";
        } finally {
            fnReleaseSessionOptions.invokeVoid(new Object[]{opts});
        }

        int sz = pack.inputSize;
        int plane = sz * sz;
        letterboxBmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
        letterboxCanvas = new Canvas(letterboxBmp);
        pixelsBuf = new int[plane];
        inputFloatsBuf = new float[3 * plane];
        inputMemBuf = new Memory((long) inputFloatsBuf.length * 4L);

        shapeMemBuf.setLong(0, 1L);
        shapeMemBuf.setLong(8, 3L);
        shapeMemBuf.setLong(16, sz);
        shapeMemBuf.setLong(24, sz);

        inNameStr = allocCString(pack.inputName);
        outNameStr = allocCString(pack.outputName);
        inNamesArr.setPointer(0, inNameStr);
        outNamesArr.setPointer(0, outNameStr);

        // Precompute anchor grid for strides 8, 16, 32
        int g8 = sz / 8, g16 = sz / 16, g32 = sz / 32;
        numAnchors = g8 * g8 + g16 * g16 + g32 * g32;
        gridX = new int[numAnchors];
        gridY = new int[numAnchors];
        gridStride = new int[numAnchors];
        int idx = 0;
        int[] strides = {8, 16, 32};
        for (int s : strides) {
            int g = sz / s;
            for (int y = 0; y < g; y++) {
                for (int x = 0; x < g; x++) {
                    gridX[idx] = x;
                    gridY[idx] = y;
                    gridStride[idx] = s;
                    idx++;
                }
            }
        }

        sessionReady = true;
    }

    synchronized Output detect(Bitmap src) throws IOException {
        try {
            ensureSession();
        } catch (IOException ex) {
            // If an external pack fails to load, gracefully fall back to built-in YOLOX-S
            if (!activePack.builtin) {
                try { DiagLogger.get(context).error("VISION_PACK", "External pack failed, falling back: " + activePack.id, ex.getMessage()); } catch (Exception ignored) {}
                releaseSessionOnly();
                activePack = builtinPack();
                ensureSession();
            } else {
                throw ex;
            }
        }
        if (src == null || src.getWidth() < 2 || src.getHeight() < 2) {
            throw new IOException("Invalid bitmap");
        }

        ModelPack pack = activePack;
        int sz = pack.inputSize;
        long t0 = SystemClock.elapsedRealtime();
        int origW = src.getWidth();
        int origH = src.getHeight();
        float scale = Math.min((float) sz / origW, (float) sz / origH);
        int newW = Math.max(1, Math.round(origW * scale));
        int newH = Math.max(1, Math.round(origH * scale));

        letterboxCanvas.drawColor(Color.rgb(114, 114, 114));
        letterboxMatrix.reset();
        letterboxMatrix.postScale((float) newW / origW, (float) newH / origH);
        letterboxCanvas.drawBitmap(src, letterboxMatrix, letterboxPaint);
        letterboxBmp.getPixels(pixelsBuf, 0, sz, 0, 0, sz, sz);

        int plane = sz * sz;
        int plane2 = plane * 2;
        if (pack.rgb) {
            if (pack.normalize) {
                final float inv = 1f / 255f;
                for (int i = 0; i < plane; i++) {
                    int px = pixelsBuf[i];
                    inputFloatsBuf[i] = ((px >> 16) & 0xFF) * inv;
                    inputFloatsBuf[plane + i] = ((px >> 8) & 0xFF) * inv;
                    inputFloatsBuf[plane2 + i] = (px & 0xFF) * inv;
                }
            } else {
                for (int i = 0; i < plane; i++) {
                    int px = pixelsBuf[i];
                    inputFloatsBuf[i] = ((px >> 16) & 0xFF);
                    inputFloatsBuf[plane + i] = ((px >> 8) & 0xFF);
                    inputFloatsBuf[plane2 + i] = (px & 0xFF);
                }
            }
        } else {
            // BGR order (default for YOLOX)
            if (pack.normalize) {
                final float inv = 1f / 255f;
                for (int i = 0; i < plane; i++) {
                    int px = pixelsBuf[i];
                    inputFloatsBuf[i] = (px & 0xFF) * inv;
                    inputFloatsBuf[plane + i] = ((px >> 8) & 0xFF) * inv;
                    inputFloatsBuf[plane2 + i] = ((px >> 16) & 0xFF) * inv;
                }
            } else {
                for (int i = 0; i < plane; i++) {
                    int px = pixelsBuf[i];
                    inputFloatsBuf[i] = (px & 0xFF);
                    inputFloatsBuf[plane + i] = ((px >> 8) & 0xFF);
                    inputFloatsBuf[plane2 + i] = ((px >> 16) & 0xFF);
                }
            }
        }
        inputMemBuf.write(0, inputFloatsBuf, 0, inputFloatsBuf.length);

        Pointer inputVal = null;
        Pointer outputVal = null;
        try {
            PointerByReference inValRef = new PointerByReference();
            checkStatus(fnCreateTensorWithData.invokePointer(new Object[]{
                memInfo, inputMemBuf, new NativeLong((long) inputFloatsBuf.length * 4L),
                shapeMemBuf, new NativeLong(4), 1, inValRef
            }), "CreateTensor");
            inputVal = inValRef.getValue();

            inValsArr.setPointer(0, inputVal);
            outValsArr.setPointer(0, null);
            checkStatus(fnRun.invokePointer(new Object[]{
                session, null,
                inNamesArr, inValsArr, new NativeLong(1),
                outNamesArr, new NativeLong(1), outValsArr
            }), "Run");
            outputVal = outValsArr.getPointer(0);

            PointerByReference outDataRef = new PointerByReference();
            checkStatus(fnGetTensorMutableData.invokePointer(new Object[]{outputVal, outDataRef}), "GetTensorMutableData");
            Pointer outPtr = outDataRef.getValue();

            List<Detection> detections;
            int numClasses = pack.numClasses();
            if ("yolov10".equals(pack.format)) {
                int detRows = Math.max(1, Math.min(300, pack.maxDets));
                float[] raw = outPtr.getFloatArray(0, detRows * 6);
                detections = decodeYoloV10(raw, detRows, pack, scale, origW, origH);
            } else if ("yolov8".equals(pack.format)) {
                float[] raw = outPtr.getFloatArray(0, (4 + numClasses) * numAnchors);
                detections = decodeYoloV8(raw, pack, scale, origW, origH);
            } else {
                float[] raw = outPtr.getFloatArray(0, numAnchors * (5 + numClasses));
                detections = decodeYolox(raw, pack, scale, origW, origH);
            }
            long elapsed = SystemClock.elapsedRealtime() - t0;
            return new Output(detections, elapsed);
        } finally {
            if (inputVal != null) fnReleaseValue.invokeVoid(new Object[]{inputVal});
            if (outputVal != null) fnReleaseValue.invokeVoid(new Object[]{outputVal});
        }
    }

    private Memory allocCString(String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        Memory m = new Memory(bytes.length + 1L);
        m.write(0, bytes, 0, bytes.length);
        m.setByte(bytes.length, (byte) 0);
        return m;
    }

    private List<Detection> decodeYolox(float[] raw, ModelPack pack, float scale, int origW, int origH) {
        List<Detection> proposals = new ArrayList<>();
        int numClasses = pack.numClasses();
        int strideCols = 5 + numClasses;
        for (int i = 0; i < numAnchors; i++) {
            int base = i * strideCols;
            float obj = raw[base + 4];
            if (obj < pack.confThreshold) continue;

            int bestCls = -1;
            float bestClsProb = 0f;
            for (int c = 0; c < numClasses; c++) {
                float prob = raw[base + 5 + c];
                if (prob > bestClsProb) {
                    bestClsProb = prob;
                    bestCls = c;
                }
            }
            float score = obj * bestClsProb;
            if (bestCls < 0 || score < pack.confThreshold) continue;

            int s = gridStride[i];
            float cx = (raw[base] + gridX[i]) * s;
            float cy = (raw[base + 1] + gridY[i]) * s;
            float bw = (float) Math.exp(raw[base + 2]) * s;
            float bh = (float) Math.exp(raw[base + 3]) * s;

            float x1 = clamp01((cx - bw * 0.5f) / scale / origW);
            float y1 = clamp01((cy - bh * 0.5f) / scale / origH);
            float x2 = clamp01((cx + bw * 0.5f) / scale / origW);
            float y2 = clamp01((cy + bh * 0.5f) / scale / origH);
            if (x2 > x1 + 0.01f && y2 > y1 + 0.01f) {
                proposals.add(new Detection(bestCls, pack.labelsEn[bestCls], pack.labelsZh[bestCls], score, x1, y1, x2, y2));
            }
        }
        return runNms(proposals, pack.nmsIouThreshold, Math.min(15, pack.maxDets));
    }

    /**
     * Standard Ultralytics YOLOv8 / YOLO-World / YOLOv11 output: [1, 4 + C, N]
     * Channel-major layout: row 0=cx, 1=cy, 2=w, 3=h, 4..4+C-1=class scores.
     */
    private List<Detection> decodeYoloV8(float[] raw, ModelPack pack, float scale, int origW, int origH) {
        List<Detection> proposals = new ArrayList<>();
        int numClasses = pack.numClasses();
        int n = numAnchors;
        for (int i = 0; i < n; i++) {
            int bestCls = -1;
            float bestScore = pack.confThreshold;
            for (int c = 0; c < numClasses; c++) {
                float score = raw[(4 + c) * n + i];
                if (score > bestScore) {
                    bestScore = score;
                    bestCls = c;
                }
            }
            if (bestCls < 0) continue;

            float cx = raw[i];
            float cy = raw[n + i];
            float bw = raw[2 * n + i];
            float bh = raw[3 * n + i];
            float x1 = clamp01((cx - bw * 0.5f) / scale / origW);
            float y1 = clamp01((cy - bh * 0.5f) / scale / origH);
            float x2 = clamp01((cx + bw * 0.5f) / scale / origW);
            float y2 = clamp01((cy + bh * 0.5f) / scale / origH);
            if (x2 > x1 + 0.01f && y2 > y1 + 0.01f) {
                proposals.add(new Detection(bestCls, pack.labelsEn[bestCls], pack.labelsZh[bestCls], bestScore, x1, y1, x2, y2));
            }
        }
        return runNms(proposals, pack.nmsIouThreshold, Math.min(15, pack.maxDets));
    }

    /**
     * End-to-end NMS-free YOLOv10 output: [1, maxDets, 6] -> [x1, y1, x2, y2, score, classId].
     */
    private List<Detection> decodeYoloV10(float[] raw, int rows, ModelPack pack, float scale, int origW, int origH) {
        List<Detection> out = new ArrayList<>();
        int numClasses = pack.numClasses();
        for (int i = 0; i < rows; i++) {
            int base = i * 6;
            float score = raw[base + 4];
            if (score < pack.confThreshold) continue;
            int cls = Math.round(raw[base + 5]);
            if (cls < 0 || cls >= numClasses) continue;
            float x1 = clamp01(raw[base] / scale / origW);
            float y1 = clamp01(raw[base + 1] / scale / origH);
            float x2 = clamp01(raw[base + 2] / scale / origW);
            float y2 = clamp01(raw[base + 3] / scale / origH);
            if (x2 > x1 + 0.01f && y2 > y1 + 0.01f) {
                out.add(new Detection(cls, pack.labelsEn[cls], pack.labelsZh[cls], score, x1, y1, x2, y2));
                if (out.size() >= 15) break;
            }
        }
        return out;
    }

    private static List<Detection> runNms(List<Detection> proposals, float iouThreshold, int limit) {
        Collections.sort(proposals, (a, b) -> Float.compare(b.score, a.score));
        List<Detection> kept = new ArrayList<>();
        for (Detection cand : proposals) {
            boolean suppressed = false;
            for (Detection k : kept) {
                if (k.classId == cand.classId && iou(k, cand) > iouThreshold) {
                    suppressed = true;
                    break;
                }
            }
            if (!suppressed) {
                kept.add(cand);
                if (kept.size() >= limit) break;
            }
        }
        return kept;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static float iou(Detection a, Detection b) {
        float ix1 = Math.max(a.x1, b.x1), iy1 = Math.max(a.y1, b.y1);
        float ix2 = Math.min(a.x2, b.x2), iy2 = Math.min(a.y2, b.y2);
        float iw = Math.max(0f, ix2 - ix1), ih = Math.max(0f, iy2 - iy1);
        float inter = iw * ih;
        if (inter <= 0f) return 0f;
        float areaA = (a.x2 - a.x1) * (a.y2 - a.y1);
        float areaB = (b.x2 - b.x1) * (b.y2 - b.y1);
        return inter / Math.max(1e-6f, areaA + areaB - inter);
    }

    synchronized void close() {
        closed = true;
        releaseSessionOnly();
        if (!ortReady) return;
        try { if (memInfo != null) fnReleaseMemInfo.invokeVoid(new Object[]{memInfo}); } catch (Exception ignored) {}
        try { if (env != null) fnReleaseEnv.invokeVoid(new Object[]{env}); } catch (Exception ignored) {}
        memInfo = null; env = null; ortReady = false;
    }
}
