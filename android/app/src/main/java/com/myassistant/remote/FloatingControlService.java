package com.myassistant.remote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public class FloatingControlService extends Service {
    public static final String ACTION_SHOW = "com.myassistant.remote.OVERLAY_SHOW";
    public static final String ACTION_HIDE = "com.myassistant.remote.OVERLAY_HIDE";
    public static final String ACTION_APP_VISIBILITY = "com.myassistant.remote.OVERLAY_APP_VIS";
    public static final String ACTION_OVERLAY_STATE = "com.myassistant.remote.OVERLAY_STATE";
    public static final String EXTRA_VISIBLE = "visible";
    public static final String EXTRA_APP_FOREGROUND = "app_fg";

    private static final String CHANNEL_ID = "assistant_overlay_channel";
    private static final int NOTIFICATION_ID = 1002;

    private static volatile boolean showing = false;
    private static volatile boolean userEnabled = false;
    private static volatile boolean appInForeground = false;

    private WindowManager windowManager;
    private WindowManager.LayoutParams params;
    private SharedPreferences prefs;

    private LinearLayout rootContainer;
    private LinearLayout collapsedPill;
    private LinearLayout expandedDock;
    private LinearLayout keyboardDrawer;
    private EditText remoteInput;
    private Button kbToggleBtn;

    private boolean keyboardOpen = false;

    public static boolean isUserEnabled() {
        return userEnabled;
    }

    public static boolean isShowing() {
        return showing;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("s", MODE_PRIVATE);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_SHOW;

        if (ACTION_HIDE.equals(action)) {
            userEnabled = false;
            prefs.edit().putBoolean("overlay_enabled", false).apply();
            hideOverlay();
            stopOverlayForeground();
            broadcastState(false);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_APP_VISIBILITY.equals(action)) {
            appInForeground = intent != null && intent.getBooleanExtra(EXTRA_APP_FOREGROUND, false);
            boolean enabled = userEnabled || prefs.getBoolean("overlay_enabled", false);
            if (!enabled) {
                hideOverlay();
                return START_NOT_STICKY;
            }
            userEnabled = true;
            boolean keepOutside = prefs.getBoolean("overlay_keep_outside", true);
            if (appInForeground || keepOutside) {
                startOverlayForeground();
                showOverlayIfAllowed();
            } else {
                hideOverlay();
            }
            return START_STICKY;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            userEnabled = false;
            broadcastState(false);
            stopSelf();
            return START_NOT_STICKY;
        }

        userEnabled = true;
        prefs.edit().putBoolean("overlay_enabled", true).apply();
        startOverlayForeground();
        showOverlayIfAllowed();
        broadcastState(true);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        hideOverlay();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startOverlayForeground() {
        Notification notif = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notif);
        }
    }

    private void stopOverlayForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "الماوس والكيبورد العائم",
                    NotificationManager.IMPORTANCE_LOW
            );
            ch.setDescription("أداة تحكم عائمة للماوس والعجلة والكيبورد");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 10, openIntent, piFlags);

        Intent hideIntent = new Intent(this, FloatingControlService.class);
        hideIntent.setAction(ACTION_HIDE);
        PendingIntent hidePi = PendingIntent.getService(this, 11, hideIntent, piFlags);

        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        return b.setContentTitle("مساعدي — الماوس العائم نشط")
                .setContentText("اسحب الزر لتحريك المؤشر • اضغط إخفاء للإغلاق")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إخفاء", hidePi)
                .build();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()
        ));
    }

    private GradientDrawable roundedBox(String bgHex, String strokeHex, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(bgHex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null) {
            gd.setStroke(dp(1), Color.parseColor(strokeHex));
        }
        return gd;
    }

    private void showOverlayIfAllowed() {
        if (showing || windowManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return;

        int overlayType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = prefs.getInt("overlay_x", dp(16));
        params.y = prefs.getInt("overlay_y", dp(240));

        buildViews();
        try {
            windowManager.addView(rootContainer, params);
            showing = true;
        } catch (Exception ignored) {
            showing = false;
        }
    }

    private void hideOverlay() {
        if (keyboardOpen && remoteInput != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(remoteInput.getWindowToken(), 0);
            }
        }
        if (showing && rootContainer != null && windowManager != null) {
            try {
                windowManager.removeView(rootContainer);
            } catch (Exception ignored) {
            }
        }
        showing = false;
        keyboardOpen = false;
    }

    private void setFocusable(boolean focusable) {
        if (!showing || params == null || rootContainer == null) return;
        if (focusable) {
            params.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        } else {
            params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        }
        try {
            windowManager.updateViewLayout(rootContainer, params);
        } catch (Exception ignored) {
        }
    }

    private void savePosition() {
        if (params != null) {
            prefs.edit().putInt("overlay_x", params.x).putInt("overlay_y", params.y).apply();
        }
    }

    private void attachWindowDrag(View handle, boolean tapExpandsPill) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY;
            float touchX, touchY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - touchX;
                        float dy = e.getRawY() - touchY;
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved = true;
                        params.x = Math.max(0, startX + Math.round(dx));
                        params.y = Math.max(dp(24), startY + Math.round(dy));
                        try {
                            windowManager.updateViewLayout(rootContainer, params);
                        } catch (Exception ignored) {
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        savePosition();
                        if (tapExpandsPill && !moved) {
                            setExpanded(true);
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void setExpanded(boolean expand) {
        collapsedPill.setVisibility(expand ? View.GONE : View.VISIBLE);
        expandedDock.setVisibility(expand ? View.VISIBLE : View.GONE);
        if (!expand && keyboardOpen) {
            toggleKeyboardDrawer(false);
        }
    }

    private void toggleKeyboardDrawer(boolean open) {
        keyboardOpen = open;
        keyboardDrawer.setVisibility(open ? View.VISIBLE : View.GONE);
        if (kbToggleBtn != null) {
            kbToggleBtn.setText(open ? "⌨ إخفاء الكيبورد" : "⌨ كيبورد");
            kbToggleBtn.setBackground(roundedBox(open ? "#2563eb" : "#1e293b", "#475569", 10));
        }
        setFocusable(open);
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (open) {
            remoteInput.requestFocus();
            remoteInput.postDelayed(() -> {
                if (imm != null) imm.showSoftInput(remoteInput, InputMethodManager.SHOW_IMPLICIT);
            }, 120);
        } else if (imm != null) {
            imm.hideSoftInputFromWindow(remoteInput.getWindowToken(), 0);
        }
    }

    private Button makeDockBtn(String text, String bgHex, int textSp, int padH, int padV) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        b.setBackground(roundedBox(bgHex, "#334155", 10));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(padH), dp(padV), dp(padH), dp(padV));
        return b;
    }

    private void buildViews() {
        rootContainer = new LinearLayout(this);
        rootContainer.setOrientation(LinearLayout.VERTICAL);
        rootContainer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // ===== 1. COLLAPSED EDGE PILL =====
        collapsedPill = new LinearLayout(this);
        collapsedPill.setOrientation(LinearLayout.HORIZONTAL);
        collapsedPill.setGravity(Gravity.CENTER);
        collapsedPill.setBackground(roundedBox("#EE0f172a", "#3b82f6", 24));
        collapsedPill.setPadding(dp(14), dp(10), dp(14), dp(10));
        collapsedPill.setElevation(dp(8));
        TextView pillIcon = new TextView(this);
        pillIcon.setText("🖱");
        pillIcon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        collapsedPill.addView(pillIcon);
        attachWindowDrag(collapsedPill, true);
        collapsedPill.setVisibility(View.GONE);
        rootContainer.addView(collapsedPill);

        // ===== 2. EXPANDED SLEEK FLOATING DOCK =====
        expandedDock = new LinearLayout(this);
        expandedDock.setOrientation(LinearLayout.VERTICAL);
        expandedDock.setBackground(roundedBox("#EE0b1220", "#334155", 18));
        expandedDock.setPadding(dp(10), dp(8), dp(10), dp(10));
        expandedDock.setElevation(dp(12));

        // Top Drag Bar (reposition + minimize + close)
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(2), dp(4), dp(6));

        TextView dragTitle = new TextView(this);
        dragTitle.setText("⋮⋮ ماوس مساعدي");
        dragTitle.setTextColor(Color.parseColor("#94a3b8"));
        dragTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        dragTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(dragTitle);

        TextView minBtn = new TextView(this);
        minBtn.setText("—");
        minBtn.setTextColor(Color.WHITE);
        minBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        minBtn.setPadding(dp(10), dp(2), dp(10), dp(2));
        minBtn.setOnClickListener(v -> setExpanded(false));
        header.addView(minBtn);

        TextView closeBtn = new TextView(this);
        closeBtn.setText("✕");
        closeBtn.setTextColor(Color.parseColor("#f87171"));
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        closeBtn.setPadding(dp(8), dp(2), dp(4), dp(2));
        closeBtn.setOnClickListener(v -> {
            Intent hide = new Intent(this, FloatingControlService.class);
            hide.setAction(ACTION_HIDE);
            startService(hide);
        });
        header.addView(closeBtn);
        attachWindowDrag(dragTitle, false);
        expandedDock.addView(header);

        // Main Symmetric Row: [Left Click] [Center Scroll Wheel] [Right Click]
        LinearLayout buttonsRow = new LinearLayout(this);
        buttonsRow.setOrientation(LinearLayout.HORIZONTAL);
        buttonsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        rowLp.bottomMargin = dp(8);

        Button leftBtn = makeDockBtn("يسار", "#1e293b", 12, 14, 16);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(dp(64), dp(68));
        btnLp.setMargins(dp(3), 0, dp(3), 0);
        leftBtn.setLayoutParams(btnLp);
        leftBtn.setOnClickListener(v -> PcClient.sendMouseClick(prefs, "left"));

        // Center Scroll Wheel
        LinearLayout wheel = new LinearLayout(this);
        wheel.setOrientation(LinearLayout.VERTICAL);
        wheel.setGravity(Gravity.CENTER);
        wheel.setBackground(roundedBox("#1e3a5f", "#38bdf8", 16));
        LinearLayout.LayoutParams wheelLp = new LinearLayout.LayoutParams(dp(46), dp(68));
        wheelLp.setMargins(dp(3), 0, dp(3), 0);
        wheel.setLayoutParams(wheelLp);

        TextView wheelText = new TextView(this);
        wheelText.setText("▲\n≡\n▼");
        wheelText.setGravity(Gravity.CENTER);
        wheelText.setTextColor(Color.parseColor("#bae6fd"));
        wheelText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        wheel.addView(wheelText);

        wheel.setOnTouchListener(new View.OnTouchListener() {
            float lastY;
            float accum;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        lastY = e.getRawY();
                        accum = 0f;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dy = lastY - e.getRawY();
                        lastY = e.getRawY();
                        accum += dy;
                        if (Math.abs(accum) >= 6f) {
                            int delta = Math.round(accum * 6.5f);
                            PcClient.sendMouseScroll(prefs, delta);
                            accum = 0f;
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        return true;
                }
                return false;
            }
        });

        Button rightBtn = makeDockBtn("يمين", "#1e293b", 12, 14, 16);
        LinearLayout.LayoutParams rBtnLp = new LinearLayout.LayoutParams(dp(64), dp(68));
        rBtnLp.setMargins(dp(3), 0, dp(3), 0);
        rightBtn.setLayoutParams(rBtnLp);
        rightBtn.setOnClickListener(v -> PcClient.sendMouseClick(prefs, "right"));

        buttonsRow.addView(leftBtn);
        buttonsRow.addView(wheel);
        buttonsRow.addView(rightBtn);
        expandedDock.addView(buttonsRow, rowLp);

        // Large Ergonomic Floating Cursor Puck (drag = move PC mouse, tap = click, double tap = double click)
        LinearLayout trackPuck = new LinearLayout(this);
        trackPuck.setOrientation(LinearLayout.VERTICAL);
        trackPuck.setGravity(Gravity.CENTER);
        trackPuck.setBackground(roundedBox("#162544", "#3b82f6", 20));
        LinearLayout.LayoutParams puckLp = new LinearLayout.LayoutParams(dp(186), dp(78));
        puckLp.bottomMargin = dp(8);
        trackPuck.setLayoutParams(puckLp);

        TextView puckIcon = new TextView(this);
        puckIcon.setText("🖱 اسحب لتحريك المؤشر");
        puckIcon.setTextColor(Color.parseColor("#dbeafe"));
        puckIcon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        trackPuck.addView(puckIcon);

        TextView puckHint = new TextView(this);
        puckHint.setText("نقرة = يسار • نقرتان = فتح");
        puckHint.setTextColor(Color.parseColor("#64748b"));
        puckHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        trackPuck.addView(puckHint);

        trackPuck.setOnTouchListener(new View.OnTouchListener() {
            float lastX, lastY;
            float downX, downY;
            long lastTapTime = 0;
            boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        lastX = downX = e.getRawX();
                        lastY = downY = e.getRawY();
                        dragged = false;
                        trackPuck.setBackground(roundedBox("#1d4ed8", "#93c5fd", 20));
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - lastX;
                        float dy = e.getRawY() - lastY;
                        lastX = e.getRawX();
                        lastY = e.getRawY();
                        if (Math.abs(e.getRawX() - downX) > 6 || Math.abs(e.getRawY() - downY) > 6) {
                            dragged = true;
                        }
                        if (Math.abs(dx) >= 0.5f || Math.abs(dy) >= 0.5f) {
                            // استجابة سلسة مع تسارع خفيف يشبه لوحة لمس اللابتوب
                            float speed = Math.hypot(dx, dy) > 10 ? 2.15f : 1.55f;
                            int mx = Math.round(dx * speed);
                            int my = Math.round(dy * speed);
                            if (mx != 0 || my != 0) {
                                PcClient.sendMouseMove(prefs, mx, my);
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        trackPuck.setBackground(roundedBox("#162544", "#3b82f6", 20));
                        if (!dragged) {
                            long now = System.currentTimeMillis();
                            if (now - lastTapTime < 280) {
                                PcClient.sendMouseClick(prefs, "double");
                                lastTapTime = 0;
                            } else {
                                PcClient.sendMouseClick(prefs, "left");
                                lastTapTime = now;
                            }
                        }
                        return true;
                }
                return false;
            }
        });
        expandedDock.addView(trackPuck);

        // Collapsible Keyboard Toggle Button
        kbToggleBtn = makeDockBtn("⌨ كيبورد", "#1e293b", 12, 12, 9);
        kbToggleBtn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));
        kbToggleBtn.setOnClickListener(v -> toggleKeyboardDrawer(!keyboardOpen));
        expandedDock.addView(kbToggleBtn);

        // Hidden-by-Default Keyboard Drawer
        keyboardDrawer = new LinearLayout(this);
        keyboardDrawer.setOrientation(LinearLayout.VERTICAL);
        keyboardDrawer.setVisibility(View.GONE);
        LinearLayout.LayoutParams kbLp = new LinearLayout.LayoutParams(
                dp(186), LinearLayout.LayoutParams.WRAP_CONTENT
        );
        kbLp.topMargin = dp(8);
        keyboardDrawer.setLayoutParams(kbLp);

        remoteInput = new EditText(this);
        remoteInput.setHint("اكتب للكمبيوتر…");
        remoteInput.setHintTextColor(Color.parseColor("#64748b"));
        remoteInput.setTextColor(Color.WHITE);
        remoteInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        remoteInput.setBackground(roundedBox("#0f172a", "#475569", 10));
        remoteInput.setPadding(dp(10), dp(8), dp(10), dp(8));
        remoteInput.setMinLines(1);
        remoteInput.setMaxLines(3);
        keyboardDrawer.addView(remoteInput);

        LinearLayout kbActions = new LinearLayout(this);
        kbActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams kaLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        kaLp.topMargin = dp(6);
        kbActions.setLayoutParams(kaLp);

        Button sendTxtBtn = makeDockBtn("إرسال", "#059669", 11, 8, 7);
        sendTxtBtn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f));
        sendTxtBtn.setOnClickListener(v -> {
            String txt = remoteInput.getText().toString();
            if (!txt.isEmpty()) {
                PcClient.sendRemoteText(prefs, txt);
                remoteInput.setText("");
            }
        });

        Button enterBtn = makeDockBtn("↵", "#334155", 12, 6, 7);
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f);
        skLp.setMarginStart(dp(4));
        enterBtn.setLayoutParams(skLp);
        enterBtn.setOnClickListener(v -> PcClient.sendRemoteKey(prefs, "enter"));

        Button bkspBtn = makeDockBtn("⌫", "#334155", 12, 6, 7);
        LinearLayout.LayoutParams bkLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f);
        bkLp.setMarginStart(dp(4));
        bkspBtn.setLayoutParams(bkLp);
        bkspBtn.setOnClickListener(v -> PcClient.sendRemoteKey(prefs, "backspace"));

        kbActions.addView(sendTxtBtn);
        kbActions.addView(enterBtn);
        kbActions.addView(bkspBtn);
        keyboardDrawer.addView(kbActions);

        // Second quick key row: Space / Tab / Esc
        LinearLayout kbQuick = new LinearLayout(this);
        kbQuick.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams kqLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        kqLp.topMargin = dp(4);
        kbQuick.setLayoutParams(kqLp);

        Button spaceBtn = makeDockBtn("مسافة", "#1e293b", 10, 6, 6);
        spaceBtn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f));
        spaceBtn.setOnClickListener(v -> PcClient.sendRemoteKey(prefs, "space"));

        Button tabBtn = makeDockBtn("Tab", "#1e293b", 10, 6, 6);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f);
        tbLp.setMarginStart(dp(4));
        tabBtn.setLayoutParams(tbLp);
        tabBtn.setOnClickListener(v -> PcClient.sendRemoteKey(prefs, "tab"));

        Button escBtn = makeDockBtn("Esc", "#1e293b", 10, 6, 6);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f);
        esLp.setMarginStart(dp(4));
        escBtn.setLayoutParams(esLp);
        escBtn.setOnClickListener(v -> PcClient.sendRemoteKey(prefs, "esc"));

        kbQuick.addView(spaceBtn);
        kbQuick.addView(tabBtn);
        kbQuick.addView(escBtn);
        keyboardDrawer.addView(kbQuick);

        expandedDock.addView(keyboardDrawer);
        rootContainer.addView(expandedDock);
    }

    private void broadcastState(boolean visible) {
        Intent i = new Intent(ACTION_OVERLAY_STATE);
        i.setPackage(getPackageName());
        i.putExtra(EXTRA_VISIBLE, visible);
        sendBroadcast(i);
    }
}
