package com.myassistant.remote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public class VoiceListenService extends Service {
    public static final String ACTION_START = "com.myassistant.remote.START_MIC";
    public static final String ACTION_STOP = "com.myassistant.remote.STOP_MIC";
    public static final String ACTION_SPEAK = "com.myassistant.remote.SPEAK";
    public static final String ACTION_RELOAD_DIALECT = "com.myassistant.remote.RELOAD_DIALECT";
    public static final String ACTION_UI_EVENT = "com.myassistant.remote.UI_EVENT";

    public static final String EXTRA_RUNNING = "running";
    public static final String EXTRA_PARTIAL = "partial";
    public static final String EXTRA_FINAL = "final_text";
    public static final String EXTRA_STATUS = "status";
    public static final String EXTRA_LOG_LINE = "log_line";
    public static final String EXTRA_SPEAK_TEXT = "speak_text";

    private static final String CHANNEL_ID = "assistant_mic_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final int MAX_LOG = 80;
    private static final long SILENCE_COMMIT_MS = 2200L;
    private static final long QUICK_CMD_COMMIT_MS = 950L;
    private static final Pattern EMOJI_STRIP = Pattern.compile("[✔✖↩🎤📱💻📋📎🖼🎬🎵📄👁⚡●▮⚠]+");

    private static volatile boolean running = false;
    private static volatile boolean ttsSpeaking = false;
    private static volatile String lastSpoken = "";
    private static final LinkedList<String> sharedLogs = new LinkedList<>();

    private Handler mainHandler;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SharedPreferences prefs;
    private PowerManager.WakeLock wakeLock;
    private boolean restartScheduled = false;
    private final StringBuilder pendingUtterance = new StringBuilder();
    private final Runnable commitUtteranceRunnable = this::commitPendingUtterance;

    public static boolean isRunning() {
        return running;
    }

    public static String getLastSpoken() {
        return lastSpoken;
    }

    public static synchronized List<String> getLogsSnapshot() {
        return new ArrayList<>(sharedLogs);
    }

    public static synchronized void appendSharedLog(String line) {
        sharedLogs.add(line);
        while (sharedLogs.size() > MAX_LOG) {
            sharedLogs.removeFirst();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        prefs = getSharedPreferences("s", MODE_PRIVATE);
        createChannel();
        initTts();
    }

    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                applyVoicePreferences();
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                        ttsSpeaking = true;
                        mainHandler.post(() -> pauseRecognizerForSpeech());
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        ttsSpeaking = false;
                        if (running) {
                            mainHandler.postDelayed(() -> startListeningNow(), 350);
                        }
                    }

                    @Override
                    public void onError(String utteranceId) {
                        ttsSpeaking = false;
                        if (running) {
                            mainHandler.postDelayed(() -> startListeningNow(), 350);
                        }
                    }
                });
            }
        });
    }

    private void applyVoicePreferences() {
        if (!ttsReady || tts == null) return;
        String gender = prefs.getString("tts_gender", "male");
        boolean wantFemale = "female".equals(gender);

        // Try Yemeni Arabic first, then general Arabic
        Locale ye = new Locale("ar", "YE");
        int res = tts.setLanguage(ye);
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            int arRes = tts.setLanguage(new Locale("ar"));
            if (arRes == TextToSpeech.LANG_MISSING_DATA || arRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                emitLog("⚠ بيانات الصوت العربي غير مثبتة على الهاتف — ثبّت اللغة العربية في إعدادات تحويل النص إلى كلام.");
            }
        }

        // Choose matching male/female Arabic voice when available on device
        try {
            Set<Voice> voices = tts.getVoices();
            if (voices != null) {
                Voice best = null;
                for (Voice v : voices) {
                    Locale loc = v.getLocale();
                    if (loc == null || !"ar".equalsIgnoreCase(loc.getLanguage())) continue;
                    String name = v.getName().toLowerCase(Locale.US);
                    boolean looksFemale = name.contains("female") || name.contains("maryam")
                            || name.contains("fatima") || name.contains("laila") || name.contains("-f")
                            || name.contains("_f") || name.contains("ard") || name.contains("ar-ye-x-");
                    boolean looksMale = name.contains("male") || name.contains("saleh")
                            || name.contains("omar") || name.contains("-m") || name.contains("_m");
                    if (wantFemale && looksFemale) {
                        best = v;
                        break;
                    }
                    if (!wantFemale && looksMale) {
                        best = v;
                        break;
                    }
                    if (best == null && "YE".equalsIgnoreCase(loc.getCountry())) {
                        best = v;
                    }
                }
                if (best != null) {
                    tts.setVoice(best);
                }
            }
        } catch (Exception ignored) {
        }

        // Pitch adjustment guarantees clear male vs female distinction even on single-voice devices
        tts.setPitch(wantFemale ? 1.18f : 0.84f);
        tts.setSpeechRate(1.02f);
    }

    private String extractCleanReplyForSpeech(String raw) {
        if (raw == null) return "";
        String[] lines = raw.split("\\r?\\n");
        StringBuilder ai = new StringBuilder();
        StringBuilder fallback = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            if (t.startsWith("أنت:") || t.startsWith("📱 قلت:") || t.startsWith("قلت:")) continue;
            if (t.startsWith("المساعد:")) {
                String body = t.substring("المساعد:".length()).trim();
                if (!body.isEmpty()) {
                    if (ai.length() > 0) ai.append(" ");
                    ai.append(body);
                }
                continue;
            }
            if (t.startsWith("الرد:")) {
                String body = t.substring("الرد:".length()).trim();
                if (!body.isEmpty()) {
                    if (ai.length() > 0) ai.append(" ");
                    ai.append(body);
                }
                continue;
            }
            if (t.equals("✔ تم التنفيذ") || t.equals("تم التنفيذ")) continue;
            if (fallback.length() > 0) fallback.append(" ");
            fallback.append(t);
        }
        String picked = ai.length() > 0 ? ai.toString() : fallback.toString();
        return EMOJI_STRIP.matcher(picked).replaceAll(" ").replaceAll("\\s+", " ").trim();
    }

    private void speakYemeni(String raw) {
        if (!prefs.getBoolean("tts_enabled", true) || !ttsReady || tts == null) return;
        String clean = extractCleanReplyForSpeech(raw);
        if (clean.isEmpty()) return;
        if (clean.length() > 420) clean = clean.substring(0, 420);

        applyVoicePreferences();
        ttsSpeaking = true;
        pauseRecognizerForSpeech();
        Bundle params = new Bundle();
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, params, "ye_" + System.currentTimeMillis());
    }

    private void pauseRecognizerForSpeech() {
        if (mainHandler != null) {
            mainHandler.removeCallbacks(commitUtteranceRunnable);
        }
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = (intent != null) ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(action)) {
            stopEverything("تم إيقاف المايك يدوياً");
            return START_NOT_STICKY;
        }

        if (ACTION_SPEAK.equals(action)) {
            String txt = intent != null ? intent.getStringExtra(EXTRA_SPEAK_TEXT) : null;
            if (txt != null) speakYemeni(txt);
            return running ? START_STICKY : START_NOT_STICKY;
        }

        if (ACTION_RELOAD_DIALECT.equals(action)) {
            if (running) {
                releaseRecognizer();
                scheduleRestart(150);
            }
            return running ? START_STICKY : START_NOT_STICKY;
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            emitStatus("خدمة التعرف على الصوت غير متاحة. ثبّت/حدّث تطبيق Google.");
            stopEverything("خدمة التعرف على الصوت غير متاحة");
            return START_NOT_STICKY;
        }

        running = true;
        prefs.edit().putBoolean("mic_always_on", true).apply();

        Notification notif = buildNotification("المايك يعمل في الخلفية — أستمع الآن…");
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIFICATION_ID, notif);
        }

        acquireWakeLock();
        broadcastState(true, "المايك يعمل في الخلفية طوال الوقت حتى توقفه");
        mainHandler.post(this::startListeningNow);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        releaseRecognizer();
        releaseWakeLock();
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Exception ignored) {
            }
            tts = null;
            ttsReady = false;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void acquireWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyAssistant:MicLock");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire();
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "الاستماع المستمر للمساعد",
                    NotificationManager.IMPORTANCE_LOW
            );
            ch.setDescription("إشعار دائم أثناء تشغيل المايك في الخلفية");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }

        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, openIntent, piFlags);

        Intent stopIntent = new Intent(this, VoiceListenService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent, piFlags);

        Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        builder.setContentTitle("مساعدي — المايك نشط")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "إيقاف المايك", stopPi);

        return builder.build();
    }

    private void updateNotification(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && running) {
                nm.notify(NOTIFICATION_ID, buildNotification(text));
            }
        } catch (Exception ignored) {
        }
    }

    private static final Pattern SPLIT_AL_PREFIX = Pattern.compile("(?<=^|\\s)ال\\s+(?=[\\u0621-\\u064A]{2,})");
    private static final Pattern ARABIC_CHARS = Pattern.compile("[\\u0600-\\u06FF]");

    private static final ArrayList<String> ARABIC_BIAS_TERMS = new ArrayList<>(Arrays.asList(
            "افتح", "المتصفح", "المفكرة", "الحاسبة", "الملفات", "الإعدادات", "يوتيوب",
            "انسخ", "أول سطر", "كل النص", "انقل", "احذف", "ألغِ", "الغي", "آخر أمر",
            "تراجع", "كنسل", "رجعه", "انظر للشاشة", "شوف الشاشة", "محادثة جديدة",
            "شغّل الصوت", "أطفئ الصوت", "أشتي", "ذلحين", "دحين", "كمل", "أصلحه",
            "ماذا ظهر", "ابحث عن", "الكمبيوتر", "الهاتف", "الحافظة"
    ));

    private ComponentName findGoogleRecognitionService() {
        String[] preferredPackages = new String[]{
                "com.google.android.tts",
                "com.google.android.googlequicksearchbox",
                "com.google.android.as"
        };
        try {
            List<ResolveInfo> services = getPackageManager().queryIntentServices(
                    new Intent(RecognitionService.SERVICE_INTERFACE), 0
            );
            if (services != null) {
                for (String pkg : preferredPackages) {
                    for (ResolveInfo info : services) {
                        if (info.serviceInfo != null && pkg.equals(info.serviceInfo.packageName)) {
                            return new ComponentName(info.serviceInfo.packageName, info.serviceInfo.name);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String cleanArabicTranscript(String raw) {
        if (raw == null) return "";
        String t = raw.replaceAll("\\s+", " ").trim();
        t = SPLIT_AL_PREFIX.matcher(t).replaceAll("ال");
        t = t.replaceAll("\\s+([،؟.!,:])", "$1");
        return t.trim();
    }

    private int countArabicChars(String s) {
        int count = 0;
        java.util.regex.Matcher m = ARABIC_CHARS.matcher(s);
        while (m.find()) count++;
        return count;
    }

    private String pickBestArabicResult(Bundle results) {
        ArrayList<String> matches =
                results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (matches == null || matches.isEmpty()) return "";
        float[] scores = results.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES);

        String bestText = matches.get(0);
        double bestWeight = -1.0;
        for (int i = 0; i < matches.size(); i++) {
            String candidate = matches.get(i);
            if (candidate == null || candidate.trim().isEmpty()) continue;
            String trimmed = candidate.trim();
            double conf = (scores != null && i < scores.length && scores[i] >= 0f)
                    ? scores[i]
                    : (0.75 - i * 0.08);
            int arCount = countArabicChars(trimmed);
            // فضّل النتائج العربية الواضحة ذات الثقة الأعلى تماماً مثل إملاء كيبورد جوجل
            double arBonus = arCount > 0 ? 0.35 + Math.min(0.25, arCount * 0.02) : -0.3;
            double weight = conf + arBonus;
            if (weight > bestWeight) {
                bestWeight = weight;
                bestText = trimmed;
            }
        }
        return cleanArabicTranscript(bestText);
    }

    private void ensureRecognizer() {
        if (recognizer != null) return;
        ComponentName googleService = findGoogleRecognitionService();
        if (googleService != null) {
            try {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this, googleService);
            } catch (Exception ignored) {
                recognizer = null;
            }
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        }
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                if (running && !ttsSpeaking) emitStatus("● أستمع الآن… تكلم مباشرة بأي لهجة عربية");
            }

            @Override
            public void onBeginningOfSpeech() {
                if (!running) return;
                // إذا استأنف المستخدم الكلام بعد وقفة قصيرة، ألغِ مؤقت الإرسال ليُكمل جملته
                mainHandler.removeCallbacks(commitUtteranceRunnable);
                emitStatus("● أسمع كلامك… خذ وقتك حتى تنتهي");
            }

            @Override
            public void onRmsChanged(float rmsdB) {}

            @Override
            public void onBufferReceived(byte[] buffer) {}

            @Override
            public void onEndOfSpeech() {
                if (running) {
                    if (pendingUtterance.length() > 0) {
                        emitStatus("● أنتظر إن كنت ستكمل كلامك…");
                    } else {
                        emitStatus("● جار التقاط كلامك…");
                    }
                }
            }

            @Override
            public void onError(int error) {
                if (!running || ttsSpeaking) return;
                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        || error == SpeechRecognizer.ERROR_CLIENT
                        || error == SpeechRecognizer.ERROR_AUDIO) {
                    releaseRecognizer();
                    scheduleRestart(700);
                } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    stopEverything("✖ لا يوجد إذن لاستخدام الميكروفون");
                } else {
                    scheduleRestart(250);
                }
            }

            @Override
            public void onResults(Bundle results) {
                if (!running) return;
                String spoken = pickBestArabicResult(results);
                if (!spoken.isEmpty()) {
                    if (pendingUtterance.length() > 0) pendingUtterance.append(" ");
                    pendingUtterance.append(spoken);
                    String combined = cleanArabicTranscript(pendingUtterance.toString());
                    lastSpoken = combined;
                    emitPartial(combined);
                    scheduleCommitUtterance(combined);
                }
                if (!ttsSpeaking) scheduleRestart(180);
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                if (!running) return;
                ArrayList<String> partial =
                        partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (partial != null && !partial.isEmpty()) {
                    String live = cleanArabicTranscript(partial.get(0));
                    if (!live.isEmpty()) {
                        mainHandler.removeCallbacks(commitUtteranceRunnable);
                        String preview = pendingUtterance.length() > 0
                                ? cleanArabicTranscript(pendingUtterance.toString() + " " + live)
                                : live;
                        emitPartial(preview);
                    }
                }
            }

            @Override
            public void onEvent(int eventType, Bundle params) {}
        });
    }

    private boolean isQuickStandaloneCommand(String text) {
        String t = text.trim();
        return t.equals("الغي") || t.equals("تراجع") || t.equals("كنسل")
                || t.equals("اسكت") || t.equals("وقف") || t.equals("خلاص");
    }

    private void scheduleCommitUtterance(String combined) {
        mainHandler.removeCallbacks(commitUtteranceRunnable);
        long delay = isQuickStandaloneCommand(combined) ? QUICK_CMD_COMMIT_MS : SILENCE_COMMIT_MS;
        mainHandler.postDelayed(commitUtteranceRunnable, delay);
    }

    private void commitPendingUtterance() {
        if (!running || pendingUtterance.length() == 0) return;
        String fullSentence = pendingUtterance.toString().trim();
        pendingUtterance.setLength(0);
        if (fullSentence.isEmpty()) return;
        lastSpoken = fullSentence;
        emitFinalSpoken(fullSentence);
        updateNotification("آخر أمر: " + fullSentence);
        sendCommandImmediately(fullSentence);
    }

    private void startListeningNow() {
        restartScheduled = false;
        if (!running || ttsSpeaking) return;
        try {
            ensureRecognizer();
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            String dialect = prefs.getString("stt_dialect", "ar-YE");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, dialect);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, dialect);
            intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false);
            // استخدام نموذج جوجل السحابي الكامل لنفس دقة حروف كيبورد جوجل (وليس الحزمة المصغرة أوفلاين)
            intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
            intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            if (Build.VERSION.SDK_INT >= 33) {
                intent.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ARABIC_BIAS_TERMS);
            }
            // مدة انتظار طبيعية تشبه الذكاء الاصطناعي الصوتي حتى ينهي المستخدم كلامه بالكامل
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L);
            recognizer.startListening(intent);
        } catch (Exception e) {
            releaseRecognizer();
            scheduleRestart(800);
        }
    }

    private void scheduleRestart(long delayMs) {
        if (!running || restartScheduled || ttsSpeaking) return;
        restartScheduled = true;
        mainHandler.postDelayed(this::startListeningNow, delayMs);
    }

    private void releaseRecognizer() {
        if (recognizer != null) {
            try {
                recognizer.cancel();
                recognizer.destroy();
            } catch (Exception ignored) {
            }
            recognizer = null;
        }
    }

    private String yemeniPreReply(String spoken) {
        if (spoken.contains("الغي") || spoken.contains("تراجع") || spoken.contains("كنسل")) {
            return "تمام، دحين بألغي آخر أمر وأرجّع كل شي زي ما كان.";
        }
        if (spoken.contains("انسخ")) {
            return "حاضر، دحين بأنسخ لك المطلوب.";
        }
        if (spoken.contains("انقل")) {
            return "أبشر، دحين بأنقل لك الملف.";
        }
        if (spoken.contains("افتح") || spoken.contains("شغل") || spoken.contains("فك")) {
            return "تمام، دحين بأفتح لك المطلوب.";
        }
        return "";
    }

    private void sendCommandImmediately(String spoken) {
        String host = prefs.getString("ip", "").trim();
        String code = prefs.getString("pin", "").trim();
        boolean bt = prefs.getBoolean("bt", false);

        if (code.isEmpty()) {
            emitLog("⚠ سمعت: " + spoken + " (أدخل الرمز السري أولاً لإرساله للكمبيوتر)");
            speakYemeni("أدخل الرمز السري أول عشان أرسل الأمر للكمبيوتر.");
            return;
        }

        emitLog("🎤 قلت: " + spoken);
        String pre = yemeniPreReply(spoken);
        if (!pre.isEmpty()) {
            speakYemeni(pre);
        }

        new Thread(() -> {
            String reply = PcClient.exchange(prefs, host, code, spoken, bt);
            String cleanForUi = extractCleanReplyForSpeech(reply);
            emitLog(cleanForUi.isEmpty() ? reply : cleanForUi);
            updateNotification("آخر رد: " + (cleanForUi.isEmpty() ? reply : cleanForUi));
            mainHandler.post(() -> speakYemeni(reply));
        }).start();
    }

    private void stopEverything(String reason) {
        running = false;
        ttsSpeaking = false;
        pendingUtterance.setLength(0);
        prefs.edit().putBoolean("mic_always_on", false).apply();
        if (mainHandler != null) mainHandler.removeCallbacksAndMessages(null);
        releaseRecognizer();
        releaseWakeLock();
        broadcastState(false, reason);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
        stopSelf();
    }

    private void broadcastState(boolean active, String status) {
        Intent i = new Intent(ACTION_UI_EVENT);
        i.setPackage(getPackageName());
        i.putExtra(EXTRA_RUNNING, active);
        i.putExtra(EXTRA_STATUS, status);
        sendBroadcast(i);
    }

    private void emitStatus(String status) {
        Intent i = new Intent(ACTION_UI_EVENT);
        i.setPackage(getPackageName());
        i.putExtra(EXTRA_STATUS, status);
        sendBroadcast(i);
    }

    private void emitPartial(String text) {
        Intent i = new Intent(ACTION_UI_EVENT);
        i.setPackage(getPackageName());
        i.putExtra(EXTRA_PARTIAL, text);
        sendBroadcast(i);
    }

    private void emitFinalSpoken(String text) {
        Intent i = new Intent(ACTION_UI_EVENT);
        i.setPackage(getPackageName());
        i.putExtra(EXTRA_FINAL, text);
        sendBroadcast(i);
    }

    private void emitLog(String line) {
        appendSharedLog(line);
        Intent i = new Intent(ACTION_UI_EVENT);
        i.setPackage(getPackageName());
        i.putExtra(EXTRA_LOG_LINE, line);
        sendBroadcast(i);
    }
}
