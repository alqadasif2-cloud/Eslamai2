package com.myassistant.remote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

public class VoiceListenService extends Service {
    public static final String ACTION_START = "com.myassistant.remote.START_MIC";
    public static final String ACTION_STOP = "com.myassistant.remote.STOP_MIC";
    public static final String ACTION_UI_EVENT = "com.myassistant.remote.UI_EVENT";

    public static final String EXTRA_RUNNING = "running";
    public static final String EXTRA_PARTIAL = "partial";
    public static final String EXTRA_FINAL = "final_text";
    public static final String EXTRA_STATUS = "status";
    public static final String EXTRA_LOG_LINE = "log_line";

    private static final String CHANNEL_ID = "assistant_mic_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final int MAX_LOG = 80;

    private static volatile boolean running = false;
    private static volatile String lastSpoken = "";
    private static final LinkedList<String> sharedLogs = new LinkedList<>();

    private Handler mainHandler;
    private SpeechRecognizer recognizer;
    private SharedPreferences prefs;
    private PowerManager.WakeLock wakeLock;
    private boolean restartScheduled = false;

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
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = (intent != null) ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(action)) {
            stopEverything("تم إيقاف المايك يدوياً");
            return START_NOT_STICKY;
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
            // Wake lock is optional best-effort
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

    private void ensureRecognizer() {
        if (recognizer != null) return;
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                if (running) emitStatus("● أستمع الآن… تكلم مباشرة");
            }

            @Override
            public void onBeginningOfSpeech() {
                if (running) emitStatus("● أسمع كلامك…");
            }

            @Override
            public void onRmsChanged(float rmsdB) {}

            @Override
            public void onBufferReceived(byte[] buffer) {}

            @Override
            public void onEndOfSpeech() {
                if (running) emitStatus("● جار تحليل الأمر…");
            }

            @Override
            public void onError(int error) {
                if (!running) return;
                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        || error == SpeechRecognizer.ERROR_CLIENT
                        || error == SpeechRecognizer.ERROR_AUDIO) {
                    releaseRecognizer();
                    scheduleRestart(700);
                } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    stopEverything("✖ لا يوجد إذن لاستخدام الميكروفون");
                } else {
                    // ERROR_NO_MATCH, ERROR_SPEECH_TIMEOUT, network blips: keep listening continuously
                    scheduleRestart(250);
                }
            }

            @Override
            public void onResults(Bundle results) {
                if (!running) return;
                ArrayList<String> matches =
                        results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    String spoken = matches.get(0).trim();
                    if (!spoken.isEmpty()) {
                        lastSpoken = spoken;
                        emitFinalSpoken(spoken);
                        updateNotification("آخر أمر: " + spoken);
                        sendCommandImmediately(spoken);
                    }
                }
                scheduleRestart(200);
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                if (!running) return;
                ArrayList<String> partial =
                        partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (partial != null && !partial.isEmpty()) {
                    String live = partial.get(0).trim();
                    if (!live.isEmpty()) {
                        emitPartial(live);
                    }
                }
            }

            @Override
            public void onEvent(int eventType, Bundle params) {}
        });
    }

    private void startListeningNow() {
        restartScheduled = false;
        if (!running) return;
        try {
            ensureRecognizer();
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SA");
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            // Fast automatic pickup without waiting for Enter/OK
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 850L);
            recognizer.startListening(intent);
        } catch (Exception e) {
            releaseRecognizer();
            scheduleRestart(800);
        }
    }

    private void scheduleRestart(long delayMs) {
        if (!running || restartScheduled) return;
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

    private void sendCommandImmediately(String spoken) {
        String host = prefs.getString("ip", "").trim();
        String code = prefs.getString("pin", "").trim();
        boolean bt = prefs.getBoolean("bt", false);

        if (code.isEmpty()) {
            emitLog("⚠ سمعت: " + spoken + " (أدخل الرمز السري أولاً لإرساله للكمبيوتر)");
            return;
        }

        emitLog("🎤 قلت: " + spoken);
        new Thread(() -> {
            String reply = PcClient.exchange(prefs, host, code, spoken, bt);
            emitLog(reply);
            updateNotification("آخر رد: " + reply.replace("\n", " "));
        }).start();
    }

    private void stopEverything(String reason) {
        running = false;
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
