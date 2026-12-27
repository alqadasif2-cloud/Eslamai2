package com.myassistant.remote;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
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
    private static final long POLL_INTERVAL_MS = 3000L;

    EditText ip, pin, command, clipInput;
    CheckBox useBluetooth;
    TextView statusView, liveSpeechView, output, sharedStatusView;
    Button device, micToggle, undoBtn, tabVoiceBtn, tabSharedBtn, ttsToggleBtn, ttsGenderBtn;
    ScrollView scroll;
    LinearLayout voicePanel, sharedPanel, sharedListLayout;
    SharedPreferences prefs;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private boolean onSharedTab = false;
    private boolean isForeground = false;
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
                command.setText(finalText);
                liveSpeechView.setText("🎤 آخر ما قلته: " + finalText);
            }
            String logLine = intent.getStringExtra(VoiceListenService.EXTRA_LOG_LINE);
            if (logLine != null) {
                refreshLog();
            }
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("s", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(30, 44, 30, 26);
        root.setBackgroundColor(Color.parseColor("#0f172a"));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // Header
        TextView title = new TextView(this);
        title.setText("✦ مساعدي");
        title.setTextSize(20);
        title.setTextColor(Color.WHITE);
        root.addView(title);

        statusView = new TextView(this);
        statusView.setText("● جاهز");
        statusView.setTextColor(Color.parseColor("#22c55e"));
        statusView.setTextSize(12);
        statusView.setPadding(0, 4, 0, 12);
        root.addView(statusView);

        // Tabs: Voice/Commands vs Clipboard/Files
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabVoiceBtn = makeTabButton("🎤 الأوامر والمايك", true, v -> switchTab(false));
        tabSharedBtn = makeTabButton("📋 الحافظة والملفات", false, v -> switchTab(true));
        tabs.addView(tabVoiceBtn);
        tabs.addView(tabSharedBtn);
        root.addView(tabs);

        // ===== TAB 1: VOICE & COMMANDS =====
        voicePanel = new LinearLayout(this);
        voicePanel.setOrientation(LinearLayout.VERTICAL);
        voicePanel.setPadding(0, 12, 0, 0);

        // Yemeni Voice Responder Controls (ON/OFF + Male/Female)
        LinearLayout ttsRow = new LinearLayout(this);
        ttsRow.setOrientation(LinearLayout.HORIZONTAL);
        ttsToggleBtn = makeRowButton("🔊 الصوت: مفعّل", "#059669", v -> toggleTts());
        ttsGenderBtn = makeRowButton("👨 ذكر (صالح)", "#2563eb", v -> toggleTtsGender());
        ttsRow.addView(ttsToggleBtn);
        ttsRow.addView(ttsGenderBtn);
        voicePanel.addView(ttsRow);
        refreshTtsButtons();

        liveSpeechView = new TextView(this);
        liveSpeechView.setText("🎤 آخر ما قلته: لا يوجد أمر صوتي بعد");
        liveSpeechView.setTextColor(Color.parseColor("#93c5fd"));
        liveSpeechView.setBackgroundColor(Color.parseColor("#1e293b"));
        liveSpeechView.setPadding(22, 16, 22, 16);
        liveSpeechView.setTextSize(13);
        LinearLayout.LayoutParams liveLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        liveLp.topMargin = 10;
        voicePanel.addView(liveSpeechView, liveLp);

        ip = field(voicePanel, "IP الكمبيوتر (للواي فاي)", prefs.getString("ip", ""));
        pin = field(voicePanel, "الرمز السري", prefs.getString("pin", ""));

        useBluetooth = new CheckBox(this);
        useBluetooth.setText("استخدام البلوتوث");
        useBluetooth.setTextColor(Color.parseColor("#e2e8f0"));
        useBluetooth.setChecked(prefs.getBoolean("bt", false));
        voicePanel.addView(useBluetooth);

        String savedDeviceName = prefs.getString("mac_name", "");
        device = button(
                voicePanel,
                savedDeviceName.isEmpty() ? "اختيار الكمبيوتر (بلوتوث)" : savedDeviceName,
                "#1e293b",
                v -> chooseDevice()
        );

        command = field(voicePanel, "اكتب أمرك (أو تحدث مباشرة بالمايك)", "");

        micToggle = button(voicePanel, "🎤 تشغيل المايك دائماً (يعمل في الخلفية)", "#3b82f6", v -> toggleMic());
        undoBtn = button(voicePanel, "↩ إلغاء آخر أمر", "#b45309", v -> send("الغي اخر امر"));
        button(voicePanel, "الاتصال بالكمبيوتر", "#1e293b", v -> connect());
        button(voicePanel, "إرسال", "#1e293b", v -> {
            String txt = command.getText().toString();
            send(txt);
            command.setText("");
        });

        output = new TextView(this);
        output.setTextSize(13);
        output.setTextColor(Color.parseColor("#e2e8f0"));
        output.setPadding(16, 16, 16, 16);

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#1e293b"));
        scroll.addView(output);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        );
        scrollParams.topMargin = 14;
        voicePanel.addView(scroll, scrollParams);

        root.addView(voicePanel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        // ===== TAB 2: TWO-WAY CLIPBOARD & FILES =====
        sharedPanel = new LinearLayout(this);
        sharedPanel.setOrientation(LinearLayout.VERTICAL);
        sharedPanel.setPadding(0, 12, 0, 0);
        sharedPanel.setVisibility(View.GONE);

        sharedStatusView = new TextView(this);
        sharedStatusView.setText("شارك النصوص والصور والفيديوهات والملفات بين الهاتف والكمبيوتر");
        sharedStatusView.setTextColor(Color.parseColor("#94a3b8"));
        sharedStatusView.setTextSize(12);
        sharedStatusView.setPadding(0, 0, 0, 8);
        sharedPanel.addView(sharedStatusView);

        clipInput = field(sharedPanel, "الصق نصاً هنا لإرساله إلى حافظة الكمبيوتر…", "");
        clipInput.setMinLines(2);
        clipInput.setMaxLines(4);

        LinearLayout clipBtns = new LinearLayout(this);
        clipBtns.setOrientation(LinearLayout.HORIZONTAL);
        Button sendClipBtn = makeRowButton("📤 إرسال النص", "#3b82f6", v -> sendTypedClipboard());
        Button pasteSendBtn = makeRowButton("📋 لصق من الهاتف وإرسال", "#0284c7", v -> pasteAndSendClipboard());
        clipBtns.addView(sendClipBtn);
        clipBtns.addView(pasteSendBtn);
        sharedPanel.addView(clipBtns);

        LinearLayout fileBtns = new LinearLayout(this);
        fileBtns.setOrientation(LinearLayout.HORIZONTAL);
        Button attachBtn = makeRowButton("📎 إرفاق ملف / صورة / فيديو", "#b45309", v -> openFilePicker());
        Button refreshBtn = makeRowButton("↻ تحديث", "#334155", v -> refreshSharedFromPc(true));
        fileBtns.addView(attachBtn);
        fileBtns.addView(refreshBtn);
        sharedPanel.addView(fileBtns);

        ScrollView sharedScroll = new ScrollView(this);
        LinearLayout.LayoutParams sharedScrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        );
        sharedScrollParams.topMargin = 14;
        sharedListLayout = new LinearLayout(this);
        sharedListLayout.setOrientation(LinearLayout.VERTICAL);
        sharedScroll.addView(sharedListLayout);
        sharedPanel.addView(sharedScroll, sharedScrollParams);

        root.addView(sharedPanel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        setContentView(root);
        updateMicButton(VoiceListenService.isRunning());
        refreshLog();

        String last = VoiceListenService.getLastSpoken();
        if (!last.isEmpty()) {
            liveSpeechView.setText("🎤 آخر ما قلته: " + last);
        }
        renderSharedItems();
    }

    private void refreshTtsButtons() {
        boolean on = prefs.getBoolean("tts_enabled", true);
        boolean fem = "female".equals(prefs.getString("tts_gender", "male"));
        if (ttsToggleBtn != null) {
            ttsToggleBtn.setText(on ? "🔊 الصوت: مفعّل" : "🔇 الصوت: متوقف");
            ttsToggleBtn.setBackgroundColor(Color.parseColor(on ? "#059669" : "#475569"));
        }
        if (ttsGenderBtn != null) {
            ttsGenderBtn.setText(fem ? "👩 أنثى (مريم)" : "👨 ذكر (صالح)");
            ttsGenderBtn.setBackgroundColor(Color.parseColor(fem ? "#9333ea" : "#2563eb"));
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
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor(active ? "#3b82f6" : "#1e293b"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(4, 0, 4, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(listener);
        return b;
    }

    private Button makeRowButton(String label, String hexBg, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor(hexBg));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(4, 8, 4, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(listener);
        return b;
    }

    private void switchTab(boolean showShared) {
        onSharedTab = showShared;
        voicePanel.setVisibility(showShared ? View.GONE : View.VISIBLE);
        sharedPanel.setVisibility(showShared ? View.VISIBLE : View.GONE);
        tabVoiceBtn.setBackgroundColor(Color.parseColor(showShared ? "#1e293b" : "#3b82f6"));
        tabSharedBtn.setBackgroundColor(Color.parseColor(showShared ? "#3b82f6" : "#1e293b"));
        if (showShared) {
            refreshSharedFromPc(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isForeground = true;
        IntentFilter filter = new IntentFilter(VoiceListenService.ACTION_UI_EVENT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(serviceReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(serviceReceiver, filter);
        }
        updateMicButton(VoiceListenService.isRunning());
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
        // NOTE: Do NOT stop VoiceListenService here so the mic keeps running in background.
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
            sharedStatusView.setText("أدخل الرمز السري في تبويب الأوامر أولاً");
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
            sharedStatusView.setText("أدخل الرمز السري في تبويب الأوامر أولاً");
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
                    tabSharedBtn.setText("📋 الحافظة والملفات (" + parsed.size() + ")");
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
            empty.setPadding(24, 60, 24, 60);
            empty.setTextSize(13);
            sharedListLayout.addView(empty);
            return;
        }

        for (JSONObject item : sharedItems) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundColor(Color.parseColor("#1e293b"));
            card.setPadding(22, 18, 22, 18);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            );
            cardLp.bottomMargin = 12;
            card.setLayoutParams(cardLp);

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
                body.setPadding(0, 10, 0, 10);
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
                body.setPadding(0, 10, 0, 10);
                card.addView(body);

                Button dlBtn = button(card, "⬇ تنزيل وفتح الملف", "#0284c7", v -> downloadSharedFile(id, name));
                dlBtn.setTextSize(12);
            }

            sharedListLayout.addView(card);
        }
    }

    // ============================================================
    // Voice / Commands Helpers
    // ============================================================

    EditText field(LinearLayout root, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Color.parseColor("#64748b"));
        e.setTextColor(Color.WHITE);
        e.setText(value);
        root.addView(e);
        return e;
    }

    Button button(LinearLayout root, String label, String hexBg, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor(hexBg));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = 8;
        b.setLayoutParams(lp);
        b.setOnClickListener(action);
        root.addView(b);
        return b;
    }

    private void updateMicButton(boolean running) {
        if (running) {
            micToggle.setText("⏹ إيقاف المايك (يعمل الآن في الخلفية)");
            micToggle.setBackgroundColor(Color.parseColor("#ef4444"));
        } else {
            micToggle.setText("🎤 تشغيل المايك دائماً (يعمل في الخلفية)");
            micToggle.setBackgroundColor(Color.parseColor("#3b82f6"));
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
            statusView.setText("أدخل الرمز السري أولاً ثم شغّل المايك");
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
            statusView.setText("البلوتوث غير متاح على هذا الجهاز");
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
                statusView.setText("لا توجد أجهزة بلوتوث مقترنة بالهاتف");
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
            statusView.setText("يرجى منح إذن البلوتوث من إعدادات التطبيق");
        }
    }

    void connect() {
        saveConnectionPrefs();
        String code = pin.getText().toString().trim();
        String saved = ip.getText().toString().trim();
        boolean bt = useBluetooth.isChecked();

        if (code.isEmpty()) {
            statusView.setText("أدخل الرمز السري الظاهر في برنامج الكمبيوتر");
            return;
        }
        if (bt) {
            if (!bluetoothAllowed()) return;
            if (prefs.getString("mac", "").isEmpty()) {
                statusView.setText("اختر الكمبيوتر من قائمة البلوتوث أولاً");
                return;
            }
        }

        statusView.setText("جار الاتصال بالكمبيوتر…");
        new Thread(() -> {
            String host = saved;
            String reply;
            if (!bt && host.isEmpty()) {
                String found = PcClient.discover();
                if (found != null) {
                    host = found;
                    reply = PcClient.exchange(prefs, host, code, "__ping__", false);
                } else {
                    reply = "✖ لم يُعثر على الكمبيوتر في الشبكة. تأكد من تشغيل المساعد وكتابة IP الصحيح";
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
                    statusView.setText("✔ متصل بالكمبيوتر");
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
                statusView.setText("اختر الكمبيوتر من قائمة البلوتوث أولاً");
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
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }
}
