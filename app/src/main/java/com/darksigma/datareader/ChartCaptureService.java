package com.darksigma.datareader;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.WindowManager;

public class ChartCaptureService extends Service {

    private static final String CHANNEL = "dark_sigma_capture";
    private static final int NOTIFICATION_ID = 31;

    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread worker;
    private Handler handler;
    private WindowManager windowManager;
    private View floatingButton;
    public static volatile boolean isCapturing = false;
    public static volatile boolean scanRequested = false;

    public static void requestScan() {
        scanRequested = true;
    }

    private int frameCount = 0;
    private long lastNotice = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();

        worker = new HandlerThread("DS-ChartCapture");
        worker.start();
        handler = new Handler(worker.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if ("STOP".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification("Waiting for screen capture permission"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            );
        } else {
            startForeground(
                NOTIFICATION_ID,
                notification("Waiting for screen capture permission")
            );
        }

        int resultCode = intent.getIntExtra("resultCode", Activity.RESULT_CANCELED);
        Intent data = intent.getParcelableExtra("projectionData");

        if (resultCode != Activity.RESULT_OK || data == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            MediaProjectionManager manager =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);

            projection = manager.getMediaProjection(resultCode, data);

            if (projection == null) {
                stopSelf();
                return START_NOT_STICKY;
            }

            projection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    stopSelf();
                }
            }, handler);

            startReader();

        } catch (Exception e) {
            android.util.Log.e("DARK_SIGMA", "Capture start failed", e);
            stopSelf();
        }

        return START_NOT_STICKY;
    }

    private void startReader() {
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);

        int width = metrics.widthPixels;
        int height = metrics.heightPixels;
        int density = metrics.densityDpi;

        reader = ImageReader.newInstance(
            width, height, PixelFormat.RGBA_8888, 2
        );

        reader.setOnImageAvailableListener(source -> {
            Image image = null;
            try {
                image = source.acquireLatestImage();
                if (image != null) {
                    frameCount++;

                    if (scanRequested) {
                        scanRequested = false;
                        android.util.Log.i(
                            "DARK_SIGMA",
                            "Scan requested; OHLC extraction engine pending."
                        );
                    }

                    long now = System.currentTimeMillis();
                    if (now - lastNotice >= 3000) {
                        lastNotice = now;
                        updateNotification("Live frames received: " + frameCount);
                    }

                    // Frame reception verified here.
                    // Candle extraction will be implemented in the next stage.
                }
            } catch (Exception e) {
                android.util.Log.e("DARK_SIGMA", "Frame error", e);
            } finally {
                if (image != null) image.close();
            }
        }, handler);

        display = projection.createVirtualDisplay(
            "DARK_SIGMA_LIVE_CHART",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.getSurface(),
            null,
            handler
        );

        isCapturing = true;
        createFloatingButton();
        updateNotification("Live chart capture active");
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void createFloatingButton() {
        if (!Settings.canDrawOverlays(this) || floatingButton != null) return;

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        TextView button = new TextView(this);
        button.setText("DS");
        button.setTextColor(Color.BLACK);
        button.setTextSize(19);
        button.setTypeface(null, android.graphics.Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setElevation(dp(8));

        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(Color.rgb(0, 255, 130));
        shape.setStroke(dp(3), Color.WHITE);
        button.setBackground(shape);

        button.setOnClickListener(v -> {
            requestScan();
            updateNotification("DS tapped - scan requested; OHLC engine pending");
        });

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
            dp(58),
            dp(58),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.END;
        params.x = dp(18);
        params.y = dp(180);

        try {
            windowManager.addView(button, params);
            floatingButton = button;
        } catch (Exception e) {
            android.util.Log.e("DARK_SIGMA", "Overlay creation failed", e);
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL,
                "DARK SIGMA Live Capture",
                NotificationManager.IMPORTANCE_LOW
            );
            getSystemService(NotificationManager.class)
                .createNotificationChannel(channel);
        }
    }

    private Notification notification(String message) {
        Notification.Builder builder;

        if (Build.VERSION.SDK_INT >= 26) {
            builder = new Notification.Builder(this, CHANNEL);
        } else {
            builder = new Notification.Builder(this);
        }

        return builder
            .setContentTitle("DARK SIGMA DATA READER V3")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build();
    }

    private void updateNotification(String message) {
        NotificationManager manager =
            (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.notify(NOTIFICATION_ID, notification(message));
    }

    @Override
    public void onDestroy() {
        isCapturing = false;
        scanRequested = false;
        if (floatingButton != null && windowManager != null) {
            try {
                windowManager.removeView(floatingButton);
            } catch (Exception ignored) {}
            floatingButton = null;
        }
        if (display != null) display.release();
        if (reader != null) reader.close();

        if (projection != null) {
            projection.stop();
            projection = null;
        }

        if (worker != null) worker.quitSafely();

        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public android.os.IBinder onBind(Intent intent) {
        return null;
    }
}
