package cn.lingxi.companion;

import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Lingxi self-developed Android IME (InputMethodService).
 * Matches the graphite/lavender visual system, supports offline Chinese Pinyin,
 * English with shift/caps, numbers & symbols, continuous backspace, and strict
 * no-candidate/no-log password mode.
 */
public final class LingxiImeService extends InputMethodService {
    private static final int BG_BASE = 0xff14141a;
    private static final int BG_BAR = 0xff1b1b23;
    private static final int BG_KEY = 0xff252532;
    private static final int BG_KEY_ALT = 0xff1e1e29;
    private static final int BG_ACCENT = 0xffb99df2;
    private static final int BG_ACCENT_SOFT = 0x33b99df2;
    private static final int INK_PRIMARY = 0xfff5f0eb;
    private static final int INK_DARK = 0xff14141a;
    private static final int INK_MUTED = 0xff9f98ad;
    private static final int LINE_COLOR = 0x1af5f0eb;

    private enum Mode { ZH, EN, SYM, NUM }

    private LingxiPinyinEngine.Session pinyin;
    private Mode mode = Mode.ZH;
    private boolean passwordMode = false;
    private int shiftState = 0; // 0=lower, 1=once upper, 2=caps lock
    private final StringBuilder composing = new StringBuilder();
    private List<LingxiPinyinEngine.Candidate> candidates = Collections.emptyList();
    private final List<TextView> candidateViews = new ArrayList<>();
    private String context = "";
    private String formatted = "";
    private boolean pending;
    private boolean waitingForCandidate;
    private boolean decoderAvailable = true;
    private final List<String> queuedKeys = new ArrayList<>();
    private int candidateRequest;
    private String actionLabel = "完成";
    private int currentImeAction = EditorInfo.IME_ACTION_DONE;

    private LinearLayout rootView;
    private TextView composingView;
    private LinearLayout candidateRow;
    private LinearLayout rowsContainer;
    private final Handler repeatHandler = new Handler(Looper.getMainLooper());
    private boolean backspaceHeld = false;
    private final Runnable repeatBackspace = new Runnable() {
        @Override public void run() {
            if (!backspaceHeld) return;
            performBackspace();
            repeatHandler.postDelayed(this, 65);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        pinyin = new LingxiPinyinEngine.Session(this);
        pinyin.warmUp();
    }

    @Override public boolean onEvaluateFullscreenMode() {
        // Never cover the entire landscape screen with Android's extract view
        return false;
    }

    @Override public boolean onEvaluateInputViewShown() {
        EditorInfo info = getCurrentInputEditorInfo();
        // When Lingxi's own MainActivity WebView is foreground, WebView's embedded Lingxi IME handles
        // the input directly (so Live2D half-body framing & password mode stay pixel-accurate).
        if (MainActivity.webViewForeground && info != null && getPackageName().equals(info.packageName)) {
            return false;
        }
        return super.onEvaluateInputViewShown();
    }

    @Override public View onCreateInputView() {
        rootView = new LinearLayout(this);
        rootView.setOrientation(LinearLayout.VERTICAL);
        rootView.setBackgroundColor(BG_BASE);
        rootView.setPadding(dp(6), dp(4), dp(6), dp(6));

        // Top candidate / status bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(BG_BAR);
        topBar.setPadding(dp(8), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams topParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(32));
        topParams.bottomMargin = dp(4);

        composingView = new TextView(this);
        composingView.setTextColor(BG_ACCENT);
        composingView.setTextSize(12);
        composingView.setPadding(0, 0, dp(8), 0);
        topBar.addView(composingView);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        candidateRow = new LinearLayout(this);
        candidateRow.setOrientation(LinearLayout.HORIZONTAL);
        candidateRow.setGravity(Gravity.CENTER_VERTICAL);
        candidateViews.clear();
        scroll.addView(candidateRow);
        topBar.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        TextView hideBtn = makeKeyButton("⌄", BG_KEY_ALT, INK_MUTED, 14);
        hideBtn.setOnClickListener(v -> {
            clearComposing();
            requestHideSelf(0);
        });
        LinearLayout.LayoutParams hideLp = new LinearLayout.LayoutParams(dp(36), dp(26));
        hideLp.leftMargin = dp(4);
        topBar.addView(hideBtn, hideLp);
        rootView.addView(topBar, topParams);

        rowsContainer = new LinearLayout(this);
        rowsContainer.setOrientation(LinearLayout.VERTICAL);
        rootView.addView(rowsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        rebuildKeys();
        refreshCandidates();
        return rootView;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        clearComposing();
        int inputType = info == null ? 0 : info.inputType;
        int cls = inputType & InputType.TYPE_MASK_CLASS;
        int variation = inputType & InputType.TYPE_MASK_VARIATION;

        passwordMode = (cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
                || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD);

        if (passwordMode) {
            mode = Mode.EN;
            shiftState = 0;
        } else if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) {
            mode = Mode.NUM;
        } else if (cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_URI)) {
            mode = Mode.EN;
        } else {
            mode = Mode.ZH;
        }

        int imeAction = info == null ? EditorInfo.IME_ACTION_DONE : (info.imeOptions & EditorInfo.IME_MASK_ACTION);
        currentImeAction = imeAction;
        if (imeAction == EditorInfo.IME_ACTION_SEND) actionLabel = "发送";
        else if (imeAction == EditorInfo.IME_ACTION_NEXT) actionLabel = "下一项";
        else if (imeAction == EditorInfo.IME_ACTION_GO) actionLabel = "前往";
        else if (imeAction == EditorInfo.IME_ACTION_SEARCH) actionLabel = "搜索";
        else actionLabel = "完成";

        rebuildKeys();
        refreshCandidates();
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        stopBackspaceRepeat();
        clearComposing();
        super.onFinishInputView(finishingInput);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView makeKeyButton(String label, int bg, int fg, int textSp) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(fg);
        tv.setTextSize(textSp);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(7));
        d.setStroke(1, LINE_COLOR);
        tv.setBackground(d);
        return tv;
    }

    private void rebuildKeys() {
        if (rowsContainer == null) return;
        rowsContainer.removeAllViews();

        if (mode == Mode.NUM) {
            addRow(new String[]{"1", "2", "3", "⌫"}, new float[]{1f, 1f, 1f, 1.1f});
            addRow(new String[]{"4", "5", "6", "-"}, new float[]{1f, 1f, 1f, 1.1f});
            addRow(new String[]{"7", "8", "9", "."}, new float[]{1f, 1f, 1f, 1.1f});
            addRow(new String[]{passwordMode ? "ABC" : "中/En", "0", "空格", "ACTION"}, new float[]{1.1f, 1f, 1f, 1.3f});
            return;
        }

        if (mode == Mode.SYM) {
            addRow(new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"}, null);
            addRow(new String[]{"@", "#", "$", "%", "&", "*", "-", "+", "(", ")"}, null);
            addRow(new String[]{"!", "?", "/", ":", ";", "'", "\"", "_", "~", "⌫"}, null);
            addRow(new String[]{passwordMode ? "ABC" : "返回", "，", "。", "空格", ".", "ACTION"}, new float[]{1.3f, 0.9f, 0.9f, 2.4f, 0.9f, 1.5f});
            return;
        }

        String[] r1 = {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"};
        String[] r2 = {"a", "s", "d", "f", "g", "h", "j", "k", "l"};
        String[] r3 = {"SHIFT", "z", "x", "c", "v", "b", "n", "m", "⌫"};
        if (mode == Mode.EN && shiftState > 0) {
            for (int i = 0; i < r1.length; i++) r1[i] = r1[i].toUpperCase(Locale.ROOT);
            for (int i = 0; i < r2.length; i++) r2[i] = r2[i].toUpperCase(Locale.ROOT);
            for (int i = 1; i < r3.length - 1; i++) r3[i] = r3[i].toUpperCase(Locale.ROOT);
        }

        if (passwordMode) {
            addRow(new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"}, null);
        }
        addRow(r1, null);
        addRow(r2, null);
        addRow(r3, new float[]{1.4f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1.4f});

        if (passwordMode) {
            addRow(new String[]{"#+= ", "空格", ".", "_", "-", "ACTION"}, new float[]{1.4f, 3.2f, 0.9f, 0.9f, 0.9f, 1.8f});
        } else {
            String langLabel = mode == Mode.ZH ? "中/En" : "En/中";
            String c1 = mode == Mode.ZH ? "，" : ",";
            String c2 = mode == Mode.ZH ? "。" : ".";
            addRow(new String[]{"123", langLabel, c1, "空格", c2, "ACTION"}, new float[]{1.3f, 1.4f, 0.9f, 3.0f, 0.9f, 1.7f});
        }
    }

    private void addRow(String[] keys, float[] weights) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(passwordMode ? 30 : 35));
        rowLp.bottomMargin = dp(4);

        for (int i = 0; i < keys.length; i++) {
            final String code = keys[i];
            float w = weights != null ? weights[i] : 1f;
            String label = code;
            int bg = BG_KEY;
            int fg = INK_PRIMARY;
            int sp = 14;

            if ("ACTION".equals(code)) {
                label = actionLabel;
                bg = BG_ACCENT;
                fg = INK_DARK;
                sp = 13;
            } else if ("SHIFT".equals(code)) {
                label = shiftState == 2 ? "⇪" : "⇧";
                bg = shiftState > 0 ? BG_ACCENT_SOFT : BG_KEY_ALT;
                fg = shiftState > 0 ? BG_ACCENT : INK_PRIMARY;
            } else if ("⌫".equals(code) || "123".equals(code) || "#+= ".equals(code)
                    || "中/En".equals(code) || "En/中".equals(code) || "ABC".equals(code) || "返回".equals(code)) {
                bg = BG_KEY_ALT;
                fg = INK_MUTED;
                sp = 12;
            } else if ("空格".equals(code)) {
                label = mode == Mode.ZH && !passwordMode ? "空 格" : "Space";
                sp = 12;
            }

            TextView btn = makeKeyButton(label, bg, fg, sp);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w);
            if (i > 0) lp.leftMargin = dp(4);

            if ("⌫".equals(code)) {
                btn.setOnTouchListener((v, event) -> {
                    int act = event.getActionMasked();
                    if (act == MotionEvent.ACTION_DOWN) {
                        performBackspace();
                        backspaceHeld = true;
                        repeatHandler.removeCallbacks(repeatBackspace);
                        repeatHandler.postDelayed(repeatBackspace, 380);
                        return true;
                    } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                        stopBackspaceRepeat();
                        return true;
                    }
                    return false;
                });
            } else {
                btn.setOnClickListener(v -> onKeyTap(code));
            }
            row.addView(btn, lp);
        }
        rowsContainer.addView(row, rowLp);
    }

    private void stopBackspaceRepeat() {
        backspaceHeld = false;
        repeatHandler.removeCallbacks(repeatBackspace);
    }

    private void onKeyTap(String code) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;

        if (waitingForCandidate) {
            queuedKeys.add(code);
            return;
        }
        if ("⌫".equals(code)) {
            performBackspace();
            return;
        }
        if ("SHIFT".equals(code)) {
            if (mode == Mode.ZH) {
                commitComposingRaw();
                mode = Mode.EN;
                shiftState = 1;
            } else {
                shiftState = (shiftState + 1) % 3;
            }
            rebuildKeys();
            context = "";
            refreshCandidates();
            return;
        }
        if ("123".equals(code) || "#+= ".equals(code)) {
            commitComposingRaw();
            context = "";
            mode = Mode.SYM;
            rebuildKeys();
            refreshCandidates();
            return;
        }
        if ("ABC".equals(code) || "返回".equals(code)) {
            mode = passwordMode ? Mode.EN : Mode.ZH;
            rebuildKeys();
            refreshCandidates();
            return;
        }
        if ("中/En".equals(code) || "En/中".equals(code)) {
            if (passwordMode) return;
            commitComposingRaw();
            context = "";
            mode = (mode == Mode.ZH) ? Mode.EN : Mode.ZH;
            shiftState = 0;
            rebuildKeys();
            refreshCandidates();
            return;
        }
        if ("空格".equals(code)) {
            if (mode == Mode.ZH && !passwordMode && composing.length() > 0) {
                commitFirstCandidate();
            } else {
                ic.commitText(" ", 1);
                context = "";
                refreshCandidates();
            }
            return;
        }
        if ("ACTION".equals(code)) {
            if (composing.length() > 0) {
                commitFirstCandidate();
                return;
            }
            if (currentImeAction != EditorInfo.IME_ACTION_NONE && currentImeAction != EditorInfo.IME_ACTION_UNSPECIFIED) {
                ic.performEditorAction(currentImeAction);
            } else {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
            }
            return;
        }

        // Character key
        if (mode == Mode.ZH && !passwordMode && code.length() == 1
                && code.charAt(0) >= 'a' && code.charAt(0) <= 'z') {
            if (composing.length() < LingxiPinyinEngine.MAX_PINYIN) {
                composing.append(code.charAt(0));
                ic.setComposingText(composing.toString(), 1);
                refreshCandidates();
            }
            return;
        }

        if (composing.length() > 0) commitComposingRaw();
        ic.commitText(code, 1);
        context = "";
        refreshCandidates();
        if (mode == Mode.EN && shiftState == 1) {
            shiftState = 0;
            rebuildKeys();
        }
    }

    private void performBackspace() {
        if (waitingForCandidate) {
            queuedKeys.add("⌫");
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (composing.length() > 0) {
            composing.deleteCharAt(composing.length() - 1);
            ic.setComposingText(composing.toString(), 1);
            if (composing.length() == 0) ic.finishComposingText();
            refreshCandidates();
            return;
        }
        CharSequence selected = ic.getSelectedText(0);
        if (selected != null && selected.length() > 0) {
            ic.commitText("", 1);
        } else {
            ic.deleteSurroundingTextInCodePoints(1, 0);
        }
        context = "";
        refreshCandidates();
    }

    private void pickCandidate(LingxiPinyinEngine.Candidate c) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || c == null || passwordMode || mode != Mode.ZH) return;
        ic.commitText(c.text, 1);
        context = LingxiPinyinEngine.contextSuffix(context + c.text);
        int consume = Math.min(c.consumed, composing.length());
        composing.delete(0, consume);
        if (composing.length() > 0) {
            ic.setComposingText(composing.toString(), 1);
        }
        refreshCandidates();
    }

    private void commitComposingRaw() {
        if (composing.length() == 0) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(composing.toString(), 1);
        composing.setLength(0);
        context = "";
        refreshCandidates();
    }

    private void clearComposing() {
        composing.setLength(0);
        context = "";
        waitingForCandidate = false;
        queuedKeys.clear();
        refreshCandidates();
    }

    private void refreshCandidates() {
        int id = ++candidateRequest;
        candidates = Collections.emptyList();
        formatted = composing.toString();
        pending = !passwordMode && mode == Mode.ZH && (!formatted.isEmpty() || !context.isEmpty());
        if (pending) {
            pinyin.request(formatted, formatted.isEmpty() ? context : "", result ->
                    repeatHandler.post(() -> applyCandidates(id, result)));
        } else {
            pinyin.cancel();
        }
        renderCandidates();
    }

    private void applyCandidates(int id, LingxiPinyinEngine.Result result) {
        if (id != candidateRequest || !pending) return;
        pending = false;
        formatted = result.composing;
        decoderAvailable = result.available;
        candidates = result.candidates;
        if (!waitingForCandidate) {
            renderCandidates();
            return;
        }
        waitingForCandidate = false;
        commitFirstCandidate();
        while (!waitingForCandidate && !queuedKeys.isEmpty()) {
            onKeyTap(queuedKeys.remove(0));
        }
    }

    private void commitFirstCandidate() {
        if (pending) waitingForCandidate = true;
        else if (!candidates.isEmpty()) pickCandidate(candidates.get(0));
        else commitComposingRaw();
    }

    private void renderCandidates() {
        if (candidateRow == null) return;
        String label;
        if (passwordMode) label = "密码模式";
        else if (!formatted.isEmpty()) label = formatted;
        else if (!candidates.isEmpty()) label = "联想";
        else if (mode == Mode.ZH) label = decoderAvailable ? "灵犀拼音" : "拼音暂不可用";
        else label = mode == Mode.EN ? "English" : "符号";
        composingView.setText(label);
        composingView.setTextColor(passwordMode ? INK_MUTED : BG_ACCENT);

        while (candidateViews.size() < candidates.size()) {
            final int index = candidateViews.size();
            TextView tv = new TextView(this);
            tv.setTextSize(14);
            tv.setTextColor(index == 0 ? BG_ACCENT : INK_PRIMARY);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(10), 0, dp(10), 0);
            tv.setOnClickListener(v -> {
                if (index < candidates.size()) pickCandidate(candidates.get(index));
            });
            candidateViews.add(tv);
            candidateRow.addView(tv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        for (int i = 0; i < candidateViews.size(); i++) {
            TextView view = candidateViews.get(i);
            boolean visible = i < candidates.size();
            view.setVisibility(visible ? View.VISIBLE : View.GONE);
            if (visible) view.setText(candidates.get(i).text);
        }
    }
}
