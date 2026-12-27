package com.myassistant.remote;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final int REQ_BT_PERMISSION = 1;
    private static final int REQ_AUDIO_PERMISSION = 2;
    private static final int REQ_PICK_FILE = 3;
    private static final int REQ_GOOGLE_DICTATE = 4;
    private static final int REQ_OVERLAY_PERMISSION = 5;
    private static final long POLL_INTERVAL_MS = 3000L;

    private static final String[] STT_DIALECT_CODES = {"ar-YE", "ar-SA", "ar-EG", "ar-JO", "ar-001"};
    private static final String[] STT_DIALECT_LABELS = {"يمني", "خليجي/سعودي", "مصري", "شامي", "عربي عام"};

    EditText ip, pin, command, clipInput;
    CheckBox useBluetooth, keepOverlayOutside;
    TextView statusView, liveSpeechView, output, sharedStatusView, connHeaderView;
    Button device, micToggle, undoBtn, tabVoiceBtn, tabSharedBtn, ttsToggleBtn, ttsGenderBtn, sttDialectBtn, overlayToggleBtn;
    ScrollView mainScroll;
    LinearLayout voicePanel, sharedPanel, sharedListLayout, connBody;
    SharedPreferences prefs;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private boolean onSharedTab = false;
    private boolean isForeground = false;
    private boolean connExpanded = true;
    private final List<JSONObject> sharedItems = new ArrayList<>();
    private int lastSharedCount = -1;

    private final Runnable sharedPollTask = new Runnable() {
        @Override
        public void run() {
            if (!isForeground) return;
            if (!pin.getText().toString().trim().isEmpty()) {
                refreshSharedFromPc(false);
            }
            uiHandler.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    private final BroadcastReceiver serviceReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (FloatingControlService.ACTION_OVERLAY_STATE.equals(action)) {
                updateOverlayButton(intent.getBooleanExtra(FloatingControlService.EXTRA_VISIBLE, false));
                return;
            }
            if (intent.hasExtra(VoiceListenService.EXTRA_RUNNING)) {
                updateMicButton(intent.getBooleanExtra(VoiceListenService.EXTRA_RUNNING, false));
            }
            String status = intent.getStringExtra(VoiceListenService.EXTRA_STATUS);
            if (status != null) {
                statusView.setText(status);
            }
            String partial = intent.getStringExtra(VoiceListenService.EXTRA_PARTIAL);
            if (partial != null) {
                liveSpeechView.setText("🎤 أسمعك الآن: " + partial);
            }
            String finalText = intent.getStringExtra(VoiceListenService.EXTRA_FINAL);
            if (finalText != null) {
                liveSpeechView.setText("🎤 آخر ما قلته: " + finalText);
            }
            String logLine = intent.getStringExtra(VoiceListenService.EXTRA_LOG_LINE);
            if (logLine != null) {
                refreshLog();
            }
        }
    };

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()
        ));
    }

    private GradientDrawable rounded(String bgHex, String strokeHex, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(bgHex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null) {
            gd.setStroke(dp(1), Color.parseColor(strokeHex));
        }
        return gd;
    }

    private LinearLayout makeCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded("#131e33", "#22304a", 16));
        card.setPadding(dp(12), dp(10), dp(12), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(10);
        parent.addView(card, lp);
        return card;
    }

    private TextView makeSectionLabel(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTextColor(Color.parseColor("#94a3b8"));
        tv.setPadding(dp(2), 0, dp(2), dp(6));
        parent.addView(tv);
        return tv;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("s", MODE_PRIVATE);
        connExpanded = prefs.getString("pin", "").trim().isEmpty();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(22), dp(14), dp(10));
        root.setBackgroundColor(Color.parseColor("#0b1220"));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // ===== MODERN TOP HEADER =====
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(2), dp(4), dp(8));

        TextView title = new TextView(this);
        title.setText("✦ مساعدي");
        title.setTextSize(20);
        title.setTextColor(Color.WHITE);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        statusView = new TextView(this);
        statusView.setText("● جاهز");
        statusView.setTextColor(Color.parseColor("#34d399"));
        statusView.setTextSize(11);
        statusView.setBackground(rounded("#132a27", "#10b981", 20));
        statusView.setPadding(dp(10), dp(4), dp(10), dp(4));
        header.addView(statusView);
        root.addView(header);

        // ===== SEGMENTED TABS =====
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackground(rounded("#131e33", "#22304a", 14));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabVoiceBtn = makeTabButton("🎤 التحكم والمايك", true, v -> switchTab(false));
        tabSharedBtn = makeTabButton("📋 الحافظة والملفات", false, v -> switchTab(true));
        tabs.addView(tabVoiceBtn);
        tabs.addView(tabSharedBtn);
        LinearLayout.LayoutParams tabsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        tabsLp.bottomMargin = dp(10);
        root.addView(tabs, tabsLp);

        // ===== TAB 1: VOICE, FLOATING MOUSE & AUTO-EXPANDING COMPOSER =====
        voicePanel = new LinearLayout(this);
        voicePanel.setOrientation(LinearLayout.VERTICAL);

        mainScroll = new ScrollView(this);
        mainScroll.setFillViewport(false);
        mainScroll.setVerticalScrollBarEnabled(false);

        LinearLayout scrollContent = new LinearLayout(this);
        scrollContent.setOrientation(LinearLayout.VERTICAL);
        scrollContent.setPadding(0, 0, 0, dp(8));

        // Card 1: Voice Responder & Google Dictation
        LinearLayout voiceCard = makeCard(scrollContent);
        makeSectionLabel(voiceCard, "الصوت واللهجة");

        LinearLayout ttsRow = new LinearLayout(this);
        ttsRow.setOrientation(LinearLayout.HORIZONTAL);
        ttsToggleBtn = makeRowButton("🔊 الصوت: مفعّل", "#059669", v -> toggleTts());
        ttsGenderBtn = makeRowButton("👨 ذكر (صالح)", "#2563eb", v -> toggleTtsGender());
        ttsRow.addView(ttsToggleBtn);
        ttsRow.addView(ttsGenderBtn);
        voiceCard.addView(ttsRow);

        LinearLayout sttRow = new LinearLayout(this);
        sttRow.setOrientation(LinearLayout.HORIZONTAL);
        Button googleDictateBtn = makeRowButton("🎙 إملاء جوجل (دقة عالية)", "#0f766e", v -> openGoogleDictation());
        sttDialectBtn = makeRowButton("🗣 لهجة: يمني", "#334155", v -> cycleSttDialect());
        sttRow.addView(googleDictateBtn);
        sttRow.addView(sttDialectBtn);
        voiceCard.addView(sttRow);

        // Card 2: Sleek Floating Mouse + Wheel + Click + Collapsible Keyboard
        LinearLayout overlayCard = makeCard(scrollContent);
        makeSectionLabel(overlayCard, "الماوس والكيبورد العائم على الشاشة");
        overlayToggleBtn = button(overlayCard, "🖱 إظهار الماوس العائم (مع العجلة والكيبورد)", "#4f46e5", v -> toggleOverlay());
        keepOverlayOutside = new CheckBox(this);
        keepOverlayOutside.setText("يبقى ظاهراً على الشاشة عند إغلاق التطبيق");
        keepOverlayOutside.setTextSize(12);
        keepOverlayOutside.setTextColor(Color.parseColor("#cbd5e1"));
        keepOverlayOutside.setChecked(prefs.getBoolean("overlay_keep_outside", true));
        keepOverlayOutside.setOnCheckedChangeListener((btn, checked) -> {
            prefs.edit().putBoolean("overlay_keep_outside", checked).apply();
            notifyOverlayAppVisibility(isForeground);
        });
        LinearLayout.LayoutParams chkLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        chkLp.topMargin = dp(4);
        overlayCard.addView(keepOverlayOutside, chkLp);

        // Card 3: Collapsible Connection Settings
        LinearLayout connCard = makeCard(scrollContent);
        connHeaderView = new TextView(this);
        connHeaderView.setTextColor(Color.parseColor("#e2e8f0"));
        connHeaderView.setTextSize(13);
        connHeaderView.setPadding(dp(2), dp(2), dp(2), dp(4));
        connHeaderView.setOnClickListener(v -> {
            connExpanded = !connExpanded;
            updateConnSection();
        });
        connCard.addView(connHeaderView);

        connBody = new LinearLayout(this);
        connBody.setOrientation(LinearLayout.VERTICAL);
        ip = field(connBody, "IP الكمبيوتر (للواي فاي)", prefs.getString("ip", ""));
        pin = field(connBody, "الرمز السري", prefs.getString("pin", ""));

        useBluetooth = new CheckBox(this);
        useBluetooth.setText("استخدام البلوتوث");
        useBluetooth.setTextColor(Color.parseColor("#e2e8f0"));
        useBluetooth.setChecked(prefs.getBoolean("bt", false));
        connBody.addView(useBluetooth);

        String savedDeviceName = prefs.getString("mac_name", "");
        device = button(
                connBody,
                savedDeviceName.isEmpty() ? "اختيار الكمبيوتر (بلوتوث)" : savedDeviceName,
                "#1e293b",
                v -> chooseDevice()
        );
        button(connBody, "الاتصال بالكمبيوتر", "#2563eb", v -> connect());
        connCard.addView(connBody);
        updateConnSection();

        // Live Spoken Banner
        liveSpeechView = new TextView(this);
        liveSpeechView.setText("🎤 آخر ما قلته: لا يوجد أمر صوتي بعد");
        liveSpeechView.setTextColor(Color.parseColor("#93c5fd"));
        liveSpeechView.setBackground(rounded("#172554", "#3b82f6", 12));
        liveSpeechView.setPadding(dp(12), dp(10), dp(12), dp(10));
        liveSpeechView.setTextSize(12);
        LinearLayout.LayoutParams liveLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        liveLp.bottomMargin = dp(10);
        scrollContent.addView(liveSpeechView, liveLp);

        // Log Card
        LinearLayout logCard = makeCard(scrollContent);
        makeSectionLabel(logCard, "سجل المحادثة والأوامر");
        output = new TextView(this);
        output.setTextSize(13);
        output.setTextColor(Color.parseColor("#e2e8f0"));
        output.setMinHeight(dp(90));
        output.setLineSpacing(dp(2), 1.08f);
        logCard.addView(output);

        mainScroll.addView(scrollContent);
        voicePanel.addView(mainScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        // ===== PINNED BOTTOM COMPOSER (AUTO-EXPANDS UPWARD — NEVER COVERS BUTTONS) =====
        LinearLayout composerDock = new LinearLayout(this);
        composerDock.setOrientation(LinearLayout.VERTICAL);
        composerDock.setBackground(rounded("#131e33", "#2b3b59", 18));
        composerDock.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams dockLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        dockLp.topMargin = dp(8);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.BOTTOM);

        command = new EditText(this);
        command.setHint("اكتب أمرك أو رسالتك… (يتوسع تلقائياً)");
        command.setHintTextColor(Color.parseColor("#64748b"));
        command.setTextColor(Color.WHITE);
        command.setTextSize(14);
        command.setBackground(rounded("#0b1220", "#334155", 14));
        command.setPadding(dp(12), dp(10), dp(12), dp(10));
        command.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        command.setSingleLine(false);
        command.setHorizontallyScrolling(false);
        command.setMinLines(1);
        command.setMaxLines(5);
        command.setVerticalScrollBarEnabled(true);
        command.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams cmdLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cmdLp.leftMargin = dp(8);
        inputRow.addView(command, cmdLp);

        Button sendBtn = new Button(this);
        sendBtn.setText("إرسال");
        sendBtn.setAllCaps(false);
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setTextSize(13);
        sendBtn.setBackground(rounded("#3b82f6", null, 14));
        sendBtn.setPadding(dp(16), dp(10), dp(16), dp(10));
        sendBtn.setOnClickListener(v -> {
            String txt = command.getText().toString();
            send(txt);
            command.setText("");
        });
        inputRow.addView(sendBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));
        composerDock.addView(inputRow);

        // Quick Action Row directly underneath the expanding input (never occluded!)
        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        qrLp.topMargin = dp(8);
        quickRow.setLayoutParams(qrLp);

        micToggle = makeRowButton("🎤 تشغيل المايك", "#3b82f6", v -> toggleMic());
        micToggle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f));
        undoBtn = makeRowButton("↩ إلغاء آخر أمر", "#b45309", v -> send("الغي اخر امر"));
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        uLp.rightMargin = dp(6);
        undoBtn.setLayoutParams(uLp);
        quickRow.addView(micToggle);
        quickRow.addView(undoBtn);
        composerDock.addView(quickRow);

        voicePanel.addView(composerDock, dockLp);

        root.addView(voicePanel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        // ===== TAB 2: TWO-WAY CLIPBOARD & FILES =====
        sharedPanel = new LinearLayout(this);
        sharedPanel.setOrientation(LinearLayout.VERTICAL);
        sharedPanel.setVisibility(View.GONE);

        LinearLayout sharedTopCard = makeCard(sharedPanel);
        sharedStatusView = new TextView(this);
        sharedStatusView.setText("شارك النصوص والصور والفيديوهات والملفات بين الهاتف والكمبيوتر");
        sharedStatusView.setTextColor(Color.parseColor("#94a3b8"));
        sharedStatusView.setTextSize(12);
        sharedStatusView.setPadding(0, 0, 0, dp(6));
        sharedTopCard.addView(sharedStatusView);

        clipInput = field(sharedTopCard, "الصق نصاً هنا لإرساله إلى حافظة الكمبيوتر…", "");
        clipInput.setMinLines(2);
        clipInput.setMaxLines(4);

        LinearLayout clipBtns = new LinearLayout(this);
        clipBtns.setOrientation(LinearLayout.HORIZONTAL);
        clipBtns.addView(makeRowButton("📤 إرسال النص", "#3b82f6", v -> sendTypedClipboard()));
        clipBtns.addView(makeRowButton("📋 لصق وإرسال", "#0284c7", v -> pasteAndSendClipboard()));
        sharedTopCard.addView(clipBtns);

        LinearLayout fileBtns = new LinearLayout(this);
        fileBtns.setOrientation(LinearLayout.HORIZONTAL);
        fileBtns.addView(makeRowButton("📎 إرفاق ملف/صورة/فيديو", "#b45309", v -> openFilePicker()));
        fileBtns.addView(makeRowButton("↻ تحديث", "#334155", v -> refreshSharedFromPc(true)));
        sharedTopCard.addView(fileBtns);

        ScrollView sharedScroll = new ScrollView(this);
        LinearLayout.LayoutParams sharedScrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        );
        sharedListLayout = new LinearLayout(this);
        sharedListLayout.setOrientation(LinearLayout.VERTICAL);
        sharedScroll.addView(sharedListLayout);
        sharedPanel.addView(sharedScroll, sharedScrollParams);

        root.addView(sharedPanel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        setContentView(root);
        refreshTtsButtons();
        updateMicButton(VoiceListenService.isRunning());
        updateOverlayButton(FloatingControlService.isUserEnabled());
        refreshLog();

        String last = VoiceListenService.getLastSpoken();
        if (!last.isEmpty()) {
            liveSpeechView.setText("🎤 آخر ما قلته: " + last);
        }
        renderSharedItems();
    }

    private void updateConnSection() {
        if (connBody != null) {
            connBody.setVisibility(connExpanded ? View.VISIBLE : View.GONE);
        }
        if (connHeaderView != null) {
            String savedIp = prefs.getString("ip", "").trim();
            String summary = savedIp.isEmpty() ? "غير متصل بعد" : savedIp;
            connHeaderView.setText((connExpanded ? "▾ " : "▸ ") + "⚙ إعدادات الاتصال (" + summary + ")");
        }
    }

    private void updateOverlayButton(boolean enabled) {
        if (overlayToggleBtn == null) return;
        if (enabled) {
            overlayToggleBtn.setText("✖ إخفاء الماوس العائم");
            overlayToggleBtn.setBackground(rounded("#dc2626", null, 12));
        } else {
            overlayToggleBtn.setText("🖱 إظهار الماوس العائم (مع العجلة والكيبورد)");
            overlayToggleBtn.setBackground(rounded("#4f46e5", null, 12));
        }
    }

    private void toggleOverlay() {
        saveConnectionPrefs();
        if (FloatingControlService.isUserEnabled()) {
            Intent hide = new Intent(this, FloatingControlService.class);
            hide.setAction(FloatingControlService.ACTION_HIDE);
            startService(hide);
            updateOverlayButton(false);
            return;
        }
        if (pin.getText().toString().trim().isEmpty()) {
            statusView.setText("أدخل الرمز السري أولاً للتحكم بالماوس");
            connExpanded = true;
            updateConnSection();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())
            );
            try {
                startActivityForResult(intent, REQ_OVERLAY_PERMISSION);
                statusView.setText("فعّل إذن «الظهور فوق التطبيقات» ثم عد للتطبيق");
            } catch (Exception e) {
                statusView.setText("تعذر فتح إعدادات الظهور فوق التطبيقات");
            }
            return;
        }
        startOverlayService();
    }

    private void startOverlayService() {
        Intent show = new Intent(this, FloatingControlService.class);
        show.setAction(FloatingControlService.ACTION_SHOW);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(show);
        } else {
            startService(show);
        }
        updateOverlayButton(true);
    }

    private void notifyOverlayAppVisibility(boolean appFg) {
        if (!FloatingControlService.isUserEnabled()) return;
        try {
            Intent vis = new Intent(this, FloatingControlService.class);
            vis.setAction(FloatingControlService.ACTION_APP_VISIBILITY);
            vis.putExtra(FloatingControlService.EXTRA_APP_FOREGROUND, appFg);
            startService(vis);
        } catch (Exception ignored) {
        }
    }

    private void refreshTtsButtons() {
        boolean on = prefs.getBoolean("tts_enabled", true);
        boolean fem = "female".equals(prefs.getString("tts_gender", "male"));
        if (ttsToggleBtn != null) {
            ttsToggleBtn.setText(on ? "🔊 الصوت: مفعّل" : "🔇 الصوت: متوقف");
            ttsToggleBtn.setBackground(rounded(on ? "#059669" : "#475569", null, 12));
        }
        if (ttsGenderBtn != null) {
            ttsGenderBtn.setText(fem ? "👩 أنثى (مريم)" : "👨 ذكر (صالح)");
            ttsGenderBtn.setBackground(rounded(fem ? "#9333ea" : "#2563eb", null, 12));
        }
        if (sttDialectBtn != null) {
            String code = prefs.getString("stt_dialect", "ar-YE");
            String label = STT_DIALECT_LABELS[0];
            for (int i = 0; i < STT_DIALECT_CODES.length; i++) {
                if (STT_DIALECT_CODES[i].equals(code)) {
                    label = STT_DIALECT_LABELS[i];
                    break;
                }
            }
            sttDialectBtn.setText("🗣 لهجة: " + label);
        }
    }

    private void cycleSttDialect() {
        String current = prefs.getString("stt_dialect", "ar-YE");
        int idx = 0;
        for (int i = 0; i < STT_DIALECT_CODES.length; i++) {
            if (STT_DIALECT_CODES[i].equals(current)) {
                idx = (i + 1) % STT_DIALECT_CODES.length;
                break;
            }
        }
        String nextCode = STT_DIALECT_CODES[idx];
        prefs.edit().putString("stt_dialect", nextCode).apply();
        refreshTtsButtons();
        statusView.setText("لهجة الكتابة: " + STT_DIALECT_LABELS[idx]);
        if (VoiceListenService.isRunning()) {
            Intent reload = new Intent(this, VoiceListenService.class);
            reload.setAction(VoiceListenService.ACTION_RELOAD_DIALECT);
            startService(reload);
        }
    }

    private void openGoogleDictation() {
        String dialect = prefs.getString("stt_dialect", "ar-YE");
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, dialect);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, dialect);
        intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false);
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "تكلم بالعربية الآن (إملاء جوجل)");
        try {
            startActivityForResult(intent, REQ_GOOGLE_DICTATE);
        } catch (ActivityNotFoundException e) {
            statusView.setText("تطبيق جوجل غير متاح للإملاء الصوتي");
        }
    }

    private void speakViaService(String text) {
        Intent i = new Intent(this, VoiceListenService.class);
        i.setAction(VoiceListenService.ACTION_SPEAK);
        i.putExtra(VoiceListenService.EXTRA_SPEAK_TEXT, text);
        startService(i);
    }

    private void toggleTts() {
        boolean next = !prefs.getBoolean("tts_enabled", true);
        prefs.edit().putBoolean("tts_enabled", next).apply();
        refreshTtsButtons();
        if (next) {
            speakViaService("تمام، شغلت لك المجيب الصوتي. أبشر بأي أمر.");
        }
    }

    private void toggleTtsGender() {
        String next = "female".equals(prefs.getString("tts_gender", "male")) ? "male" : "female";
        prefs.edit().putString("tts_gender", next).apply();
        refreshTtsButtons();
        if (prefs.getBoolean("tts_enabled", true)) {
            speakViaService("female".equals(next)
                    ? "أهلاً بك، أنا مريم. دحين بأرد عليك بصوت يمني."
                    : "حياك الله، أنا صالح. دحين بأرد عليك بصوت يمني.");
        }
    }

    private Button makeTabButton(String label, boolean active, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(active ? "#3b82f6" : "#131e33", null, 10));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        b.setLayoutParams(lp);
        b.setOnClickListener(listener);
        return b;
    }

    private Button makeRowButton(String label, String hexBg, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(hexBg, null, 12));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), dp(5), dp(3), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(listener);
        return b;
    }

    private void switchTab(boolean showShared) {
        onSharedTab = showShared;
        voicePanel.setVisibility(showShared ? View.GONE : View.VISIBLE);
        sharedPanel.setVisibility(showShared ? View.VISIBLE : View.GONE);
        tabVoiceBtn.setBackground(rounded(showShared ? "#131e33" : "#3b82f6", null, 10));
        tabSharedBtn.setBackground(rounded(showShared ? "#3b82f6" : "#131e33", null, 10));
        if (showShared) {
            refreshSharedFromPc(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isForeground = true;
        IntentFilter filter = new IntentFilter();
        filter.addAction(VoiceListenService.ACTION_UI_EVENT);
        filter.addAction(FloatingControlService.ACTION_OVERLAY_STATE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(serviceReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(serviceReceiver, filter);
        }
        updateMicButton(VoiceListenService.isRunning());
        updateOverlayButton(FloatingControlService.isUserEnabled());
        notifyOverlayAppVisibility(true);
        refreshLog();
        uiHandler.removeCallbacks(sharedPollTask);
        uiHandler.post(sharedPollTask);
    }

    @Override
    protected void onPause() {
        super.onPause();
        isForeground = false;
        uiHandler.removeCallbacks(sharedPollTask);
        try {
            unregisterReceiver(serviceReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        notifyOverlayAppVisibility(false);
    }

    // ============================================================
    // Shared Clipboard & Files / Images / Videos
    // ============================================================

    private void sendTypedClipboard() {
        String txt = clipInput.getText().toString().trim();
        if (txt.isEmpty()) {
            sharedStatusView.setText("الصق نصاً أولاً");
            return;
        }
        sendClipTextToPc(txt, true);
    }

    private void pasteAndSendClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip() == null
                || cm.getPrimaryClip().getItemCount() == 0) {
            sharedStatusView.setText("حافظة الهاتف فارغة");
            return;
        }
        CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        String txt = cs == null ? "" : cs.toString().trim();
        if (txt.isEmpty()) {
            sharedStatusView.setText("لا يوجد نص في حافظة الهاتف");
            return;
        }
        clipInput.setText(txt);
        sendClipTextToPc(txt, true);
    }

    private void sendClipTextToPc(String txt, boolean clearInput) {
        saveConnectionPrefs();
        String host = ip.getText().toString().trim();
        String code = pin.getText().toString().trim();
        boolean bt = useBluetooth.isChecked();
        if (code.isEmpty()) {
            sharedStatusView.setText("أدخل الرمز السري في تبويب التحكم أولاً");
            return;
        }
        if (bt && !bluetoothAllowed()) return;
        sharedStatusView.setText("جار إرسال النص إلى حافظة الكمبيوتر…");
        new Thread(() -> {
            JSONObject resp = PcClient.sendClipboard(prefs, host, code, txt, bt);
            runOnUiThread(() -> {
                if (resp.optBoolean("ok", false)) {
                    sharedStatusView.setText("✔ تم إرسال النص — ظهر الآن في سكربت المساعد");
                    if (clearInput) clipInput.setText("");
                    refreshSharedFromPc(false);
                } else {
                    sharedStatusView.setText("✖ " + resp.optString("error", "تعذر الإرسال"));
                }
            });
        }).start();
    }

    private void copyToPhoneClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("assistant", text));
            sharedStatusView.setText("✔ تم نسخ النص إلى حافظة الهاتف");
            Toast.makeText(this, "تم النسخ", Toast.LENGTH_SHORT).show();
        }
    }

    private void openFilePicker() {
        saveConnectionPrefs();
        if (pin.getText().toString().trim().isEmpty()) {
            sharedStatusView.setText("أدخل الرمز السري في تبويب التحكم أولاً");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_PICK_FILE);
        } catch (ActivityNotFoundException e) {
            sharedStatusView.setText("لا يوجد متصفح ملفات على هذا الجهاز");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            uploadSelectedUri(data.getData());
        } else if (requestCode == REQ_GOOGLE_DICTATE && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                String text = results.get(0).trim();
                if (!text.isEmpty()) {
                    command.setText(text);
                    liveSpeechView.setText("🎤 آخر ما قلته: " + text);
                    send(text);
                    command.setText("");
                }
            }
        } else if (requestCode == REQ_OVERLAY_PERMISSION) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                startOverlayService();
            } else {
                statusView.setText("تم رفض إذن الظهور فوق التطبيقات");
            }
        }
    }

    private void uploadSelectedUri(Uri uri) {
        saveConnectionPrefs();
        String host = ip.getText().toString().trim();
        String code = pin.getText().toString().trim();
        boolean bt = useBluetooth.isChecked();
        if (bt && !bluetoothAllowed()) return;

        sharedStatusView.setText("جار رفع الملف إلى الكمبيوتر…");
        new Thread(() -> {
            String name = "file.bin";
            long size = -1;
            String mime = getContentResolver().getType(uri);
            if (mime == null) mime = "application/octet-stream";

            try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    int sizeIdx = c.getColumnIndex(OpenableColumns.SIZE);
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx);
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx);
                }
            }

            File tempFile = null;
            try {
                InputStream in;
                if (size > 0) {
                    in = getContentResolver().openInputStream(uri);
                } else {
                    tempFile = File.createTempFile("upload_", ".tmp", getCacheDir());
                    try (InputStream raw = getContentResolver().openInputStream(uri);
                         OutputStream out = new FileOutputStream(tempFile)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while (raw != null && (n = raw.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    size = tempFile.length();
                    in = new FileInputStream(tempFile);
                }
                if (in == null) throw new IOException("تعذر قراءة الملف المختار");

                JSONObject resp;
                try (InputStream uploadIn = in) {
                    resp = PcClient.uploadFile(prefs, host, code, name, mime, size, uploadIn, bt);
                }
                final JSONObject finalResp = resp;
                final String finalName = finalResp.optString("name", name);
                runOnUiThread(() -> {
                    if (finalResp.optBoolean("ok", false)) {
                        sharedStatusView.setText("✔ تم إرسال الملف للكمبيوتر: " + finalName);
                        refreshSharedFromPc(false);
                    } else {
                        sharedStatusView.setText("✖ فشل الرفع: " + finalResp.optString("error", "خطأ"));
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> sharedStatusView.setText("✖ خطأ في قراءة الملف: " + e.getMessage()));
            } finally {
                if (tempFile != null && tempFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tempFile.delete();
                }
            }
        }).start();
    }

    private void downloadSharedFile(int itemId, String expectedName) {
        saveConnectionPrefs();
        String host = ip.getText().toString().trim();
        String code = pin.getText().toString().trim();
        boolean bt = useBluetooth.isChecked();
        if (bt && !bluetoothAllowed()) return;

        sharedStatusView.setText("جار تنزيل: " + expectedName + "…");
        new Thread(() -> {
            final Uri[] savedUri = {null};
            final File[] savedFile = {null};
            JSONObject resp = PcClient.downloadFile(prefs, host, code, itemId, new PcClient.OutputSink() {
                @Override
                public OutputStream open(String name, String mime) throws IOException {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ContentValues values = new ContentValues();
                        values.put(MediaStore.Downloads.DISPLAY_NAME, name);
                        values.put(MediaStore.Downloads.MIME_TYPE, mime);
                        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AssistantShared");
                        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                        if (uri == null) throw new IOException("تعذر حفظ الملف في Downloads");
                        savedUri[0] = uri;
                        OutputStream os = getContentResolver().openOutputStream(uri);
                        if (os == null) throw new IOException("تعذر فتح مسار الحفظ");
                        return os;
                    }
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "AssistantShared");
                    if (!dir.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        dir.mkdirs();
                    }
                    File f = new File(dir, name);
                    savedFile[0] = f;
                    return new FileOutputStream(f);
                }

                @Override
                public void onComplete(String name, String mime) {}
            }, bt);

            runOnUiThread(() -> {
                if (resp.optBoolean("ok", false)) {
                    sharedStatusView.setText("✔ تم الحفظ في Downloads/AssistantShared: " + expectedName);
                    if (savedUri[0] != null) {
                        openDownloadedUri(savedUri[0], resp.optString("mime", "*/*"));
                    } else if (savedFile[0] != null) {
                        Toast.makeText(this, "تم الحفظ في: " + savedFile[0].getAbsolutePath(), Toast.LENGTH_LONG).show();
                    }
                } else {
                    sharedStatusView.setText("✖ فشل التنزيل: " + resp.optString("error", "خطأ"));
                }
            });
        }).start();
    }

    private void openDownloadedUri(Uri uri, String mime) {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, mime);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(view);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "تم حفظ الملف في مجلد Downloads/AssistantShared", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshSharedFromPc(boolean verbose) {
        String host = ip.getText().toString().trim();
        String code = pin.getText().toString().trim();
        boolean bt = useBluetooth.isChecked();
        if (code.isEmpty()) return;
        if (bt && Build.VERSION.SDK_INT >= 31
                && checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        new Thread(() -> {
            JSONObject resp = PcClient.fetchShared(prefs, host, code, 0, bt);
            if (!resp.optBoolean("ok", false)) {
                if (verbose) {
                    runOnUiThread(() -> sharedStatusView.setText("✖ تعذر التحديث: " + resp.optString("error", "تحقق من الاتصال")));
                }
                return;
            }
            JSONArray arr = resp.optJSONArray("items");
            List<JSONObject> parsed = new ArrayList<>();
            if (arr != null) {
                for (int i = arr.length() - 1; i >= 0; i--) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item != null) parsed.add(item);
                }
            }
            runOnUiThread(() -> {
                sharedItems.clear();
                sharedItems.addAll(parsed);
                if (parsed.size() != lastSharedCount || verbose) {
                    lastSharedCount = parsed.size();
                    tabSharedBtn.setText("📋 الحافظة (" + parsed.size() + ")");
                    renderSharedItems();
                    if (verbose) sharedStatusView.setText("✔ تم التحديث (" + parsed.size() + " عنصر)");
                }
            });
        }).start();
    }

    private String formatBytes(long bytes) {
        double n = bytes;
        String[] units = {"B", "KB", "MB", "GB"};
        int idx = 0;
        while (n >= 1024 && idx < units.length - 1) {
            n /= 1024;
            idx++;
        }
        return idx == 0 ? bytes + " B" : String.format(Locale.US, "%.1f %s", n, units[idx]);
    }

    private String kindEmoji(String mime) {
        String m = mime == null ? "" : mime.toLowerCase(Locale.US);
        if (m.startsWith("image/")) return "🖼";
        if (m.startsWith("video/")) return "🎬";
        if (m.startsWith("audio/")) return "🎵";
        return "📄";
    }

    private void renderSharedItems() {
        sharedListLayout.removeAllViews();
        if (sharedItems.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("لا توجد عناصر بعد.\nالصق نصاً أو أرفق ملفاً من هنا أو من سكربت الكمبيوتر.");
            empty.setTextColor(Color.parseColor("#64748b"));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(40), dp(16), dp(40));
            empty.setTextSize(13);
            sharedListLayout.addView(empty);
            return;
        }

        for (JSONObject item : sharedItems) {
            LinearLayout card = makeCard(sharedListLayout);
            String from = "phone".equals(item.optString("from")) ? "📱 من الهاتف" : "💻 من الكمبيوتر";
            TextView meta = new TextView(this);
            meta.setText(from + " · " + item.optString("time"));
            meta.setTextColor(Color.parseColor("#94a3b8"));
            meta.setTextSize(11);
            card.addView(meta);

            if ("clip".equals(item.optString("kind"))) {
                String text = item.optString("text");
                TextView body = new TextView(this);
                body.setText(text);
                body.setTextColor(Color.WHITE);
                body.setTextSize(14);
                body.setPadding(0, dp(6), 0, dp(8));
                card.addView(body);

                Button copyBtn = button(card, "📋 نسخ للحافظة", "#3b82f6", v -> copyToPhoneClipboard(text));
                copyBtn.setTextSize(12);
            } else {
                int id = item.optInt("id");
                String name = item.optString("name", "file");
                long size = item.optLong("size", 0);
                String mime = item.optString("mime", "");

                TextView body = new TextView(this);
                body.setText(kindEmoji(mime) + " " + name + " (" + formatBytes(size) + ")");
                body.setTextColor(Color.parseColor("#93c5fd"));
                body.setTextSize(14);
                body.setPadding(0, dp(6), 0, dp(8));
                card.addView(body);

                Button dlBtn = button(card, "⬇ تنزيل وفتح الملف", "#0284c7", v -> downloadSharedFile(id, name));
                dlBtn.setTextSize(12);
            }
        }
    }

    // ============================================================
    // UI Builders & Connection Helpers
    // ============================================================

    EditText field(LinearLayout root, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Color.parseColor("#64748b"));
        e.setTextColor(Color.WHITE);
        e.setTextSize(13);
        e.setBackground(rounded("#0b1220", "#334155", 10));
        e.setPadding(dp(12), dp(9), dp(12), dp(9));
        e.setText(value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(6);
        root.addView(e, lp);
        return e;
    }

    Button button(LinearLayout root, String label, String hexBg, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(13);
        b.setBackground(rounded(hexBg, null, 12));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(6);
        b.setLayoutParams(lp);
        b.setOnClickListener(action);
        root.addView(b);
        return b;
    }

    private void updateMicButton(boolean running) {
        if (micToggle == null) return;
        if (running) {
            micToggle.setText("⏹ إيقاف المايك");
            micToggle.setBackground(rounded("#ef4444", null, 12));
        } else {
            micToggle.setText("🎤 تشغيل المايك");
            micToggle.setBackground(rounded("#3b82f6", null, 12));
        }
    }

    private void saveConnectionPrefs() {
        prefs.edit()
                .putString("ip", ip.getText().toString().trim())
                .putString("pin", pin.getText().toString().trim())
                .putBoolean("bt", useBluetooth.isChecked())
                .apply();
    }

    private void toggleMic() {
        saveConnectionPrefs();
        if (VoiceListenService.isRunning()) {
            Intent stop = new Intent(this, VoiceListenService.class);
            stop.setAction(VoiceListenService.ACTION_STOP);
            startService(stop);
            return;
        }
        if (pin.getText().toString().trim().isEmpty()) {
            statusView.setText("أدخل الرمز السري أولاً");
            connExpanded = true;
            updateConnSection();
            return;
        }
        if (!micPermissionsAllowed()) return;
        startMicService();
    }

    private boolean micPermissionsAllowed() {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission("android.permission.RECORD_AUDIO") != PackageManager.PERMISSION_GRANTED) {
            needed.add("android.permission.RECORD_AUDIO");
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            needed.add("android.permission.POST_NOTIFICATIONS");
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_AUDIO_PERMISSION);
            return false;
        }
        return true;
    }

    private void startMicService() {
        Intent start = new Intent(this, VoiceListenService.class);
        start.setAction(VoiceListenService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(start);
        } else {
            startService(start);
        }
        updateMicButton(true);
    }

    boolean bluetoothAllowed() {
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission("android.permission.BLUETOOTH_CONNECT")
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{"android.permission.BLUETOOTH_CONNECT"},
                    REQ_BT_PERMISSION
            );
            return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO_PERMISSION) {
            boolean audioGranted = Build.VERSION.SDK_INT < 23
                    || checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED;
            if (audioGranted) {
                startMicService();
            } else {
                statusView.setText("تم رفض إذن الميكروفون");
            }
        } else if (requestCode == REQ_BT_PERMISSION) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            statusView.setText(granted
                    ? "تم منح إذن البلوتوث، اضغط مجدداً"
                    : "تم رفض إذن البلوتوث");
        }
    }

    void chooseDevice() {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            statusView.setText("البلوتوث غير متاح");
            return;
        }
        if (!adapter.isEnabled()) {
            statusView.setText("يرجى تشغيل البلوتوث أولاً");
            return;
        }
        if (!bluetoothAllowed()) return;

        try {
            List<BluetoothDevice> list = new ArrayList<>(adapter.getBondedDevices());
            if (list.isEmpty()) {
                statusView.setText("لا توجد أجهزة مقترنة");
                return;
            }
            String[] names = new String[list.size()];
            for (int i = 0; i < names.length; i++) {
                String n = list.get(i).getName();
                names[i] = (n != null && !n.isEmpty()) ? n : list.get(i).getAddress();
            }
            new AlertDialog.Builder(this).setItems(names, (d, i) -> {
                String chosenName = names[i];
                prefs.edit()
                        .putString("mac", list.get(i).getAddress())
                        .putString("mac_name", chosenName)
                        .apply();
                device.setText(chosenName);
            }).show();
        } catch (SecurityException e) {
            statusView.setText("يرجى منح إذن البلوتوث");
        }
    }

    void connect() {
        saveConnectionPrefs();
        String code = pin.getText().toString().trim();
        String saved = ip.getText().toString().trim();
        boolean bt = useBluetooth.isChecked();

        if (code.isEmpty()) {
            statusView.setText("أدخل الرمز السري الظاهر في الكمبيوتر");
            return;
        }
        if (bt) {
            if (!bluetoothAllowed()) return;
            if (prefs.getString("mac", "").isEmpty()) {
                statusView.setText("اختر الكمبيوتر من البلوتوث أولاً");
                return;
            }
        }

        statusView.setText("● جار الاتصال…");
        new Thread(() -> {
            String host = saved;
            String reply;
            if (!bt && host.isEmpty()) {
                String found = PcClient.discover();
                if (found != null) {
                    host = found;
                    reply = PcClient.exchange(prefs, host, code, "__ping__", false);
                } else {
                    reply = "✖ لم يُعثر على الكمبيوتر في الشبكة";
                }
            } else {
                reply = PcClient.exchange(prefs, host, code, "__ping__", bt);
                if (!bt && !"OK".equals(reply)) {
                    String found = PcClient.discover();
                    if (found != null) {
                        host = found;
                        reply = PcClient.exchange(prefs, host, code, "__ping__", false);
                    }
                }
            }

            final String result = reply;
            final String address = host;
            runOnUiThread(() -> {
                if ("OK".equals(result)) {
                    ip.setText(address);
                    prefs.edit().putString("ip", address).apply();
                    statusView.setText("● متصل");
                    connExpanded = false;
                    updateConnSection();
                    appendLog("✔ متصل بالكمبيوتر (" + (bt ? "Bluetooth" : address) + ")");
                    refreshSharedFromPc(false);
                } else {
                    statusView.setText("✖ تعذر الاتصال");
                    appendLog(result);
                }
            });
        }).start();
    }

    void send(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return;
        saveConnectionPrefs();
        String host = ip.getText().toString().trim();
        String code = pin.getText().toString().trim();
        boolean bt = useBluetooth.isChecked();
        if (bt) {
            if (!bluetoothAllowed()) return;
            if (prefs.getString("mac", "").isEmpty()) {
                statusView.setText("اختر الكمبيوتر من البلوتوث أولاً");
                return;
            }
        }
        appendLog("أنت: " + trimmed);
        new Thread(() -> {
            String reply = PcClient.exchange(prefs, host, code, trimmed, bt);
            runOnUiThread(() -> appendLog(reply));
        }).start();
    }

    private void appendLog(String line) {
        VoiceListenService.appendSharedLog(line);
        refreshLog();
    }

    private void refreshLog() {
        List<String> items = VoiceListenService.getLogsSnapshot();
        StringBuilder sb = new StringBuilder();
        for (String line : items) {
            sb.append(line).append("\n\n");
        }
        output.setText(sb.toString());
        if (mainScroll != null) {
            mainScroll.post(() -> mainScroll.fullScroll(View.FOCUS_DOWN));
        }
    }
}
