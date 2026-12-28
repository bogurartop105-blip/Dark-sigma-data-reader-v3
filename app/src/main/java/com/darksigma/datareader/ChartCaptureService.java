package com.darksigma.datareader;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Bitmap;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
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
    private TextView scanResultView;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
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
                        saveScanFrame(image);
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

    private void saveScanFrame(Image image) {
        Bitmap padded = null;
        Bitmap cropped = null;

        try {
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int paddedWidth = rowStride / pixelStride;

            padded = Bitmap.createBitmap(
                paddedWidth, image.getHeight(), Bitmap.Config.ARGB_8888
            );
            buffer.rewind();
            padded.copyPixelsFromBuffer(buffer);

            cropped = Bitmap.createBitmap(
                padded, 0, 0, image.getWidth(), image.getHeight()
            );

            File output = new File(getFilesDir(), "latest_chart_scan.png");
            try (FileOutputStream stream = new FileOutputStream(output)) {
                cropped.compress(Bitmap.CompressFormat.PNG, 100, stream);
                stream.flush();
            }

            int centerColor = cropped.getPixel(
                cropped.getWidth() / 2, cropped.getHeight() / 2
            );
            String centerHex = String.format("#%06X", centerColor & 0xFFFFFF);

            String candleResult = CandleAnalyzer.analyze(cropped);
            int[] zones = countChartColors(cropped);
            int totalRed = 0;
            int totalGreen = 0;
            StringBuilder zoneText = new StringBuilder();

            for (int i = 0; i < 8; i++) {
                int red = zones[i * 2];
                int green = zones[i * 2 + 1];
                totalRed += red;
                totalGreen += green;
                zoneText.append("Z").append(i + 1)
                    .append(" R:").append(red)
                    .append(" G:").append(green).append("\n");
            }

            showScanResult(
                "RED PIXELS: " + totalRed + "\n" +
                "GREEN PIXELS: " + totalGreen + "\n" +
                zoneText +
                candleResult + "\n" +
                "CENTER PIXEL: " + centerHex + "\n" +
                "CHART FRAME SAVED\n" +
                image.getWidth() + " x " + image.getHeight() +
                "\nIMAGE READY - OHLC PENDING"
            );
            updateNotification("Chart frame saved for analysis");

            android.util.Log.i(
                "DARK_SIGMA",
                "Scan frame saved: " + output.getAbsolutePath()
            );

        } catch (Exception e) {
            showScanResult("FRAME SAVE FAILED\n" + e.getMessage());
            android.util.Log.e("DARK_SIGMA", "Frame save failed", e);
        } finally {
            if (cropped != null && cropped != padded) cropped.recycle();
            if (padded != null) padded.recycle();
        }
    }

    private int[] countChartColors(Bitmap bitmap) {
        int[] zones = new int[16];

        int left = bitmap.getWidth() / 20;
        int right = bitmap.getWidth() * 19 / 20;
        int top = bitmap.getHeight() * 15 / 100;
        int bottom = bitmap.getHeight() * 80 / 100;
        int zoneHeight = Math.max(1, (bottom - top) / 8);

        for (int y = top; y < bottom; y += 2) {
            int zone = Math.min(7, (y - top) / zoneHeight);

            for (int x = left; x < right; x += 2) {
                int color = bitmap.getPixel(x, y);
                int r = Color.red(color);
                int g = Color.green(color);
                int b = Color.blue(color);

                if (r > 110 && r > g * 1.25 && r > b * 1.15) {
                    zones[zone * 2]++;
                } else if (g > 100 && g > r * 1.25 && g > b * 1.15) {
                    zones[zone * 2 + 1]++;
                }
            }
        }
        return zones;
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

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
            dp(58),
            dp(58),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.END;

        android.content.SharedPreferences positionPrefs =
            getSharedPreferences("ds_overlay_position", MODE_PRIVATE);
        params.x = positionPrefs.getInt("x", dp(18));
        params.y = positionPrefs.getInt("y", dp(180));

        final int[] startPosition = new int[2];
        final float[] touchStart = new float[2];
        final boolean[] dragging = new boolean[1];

        button.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    startPosition[0] = params.x;
                    startPosition[1] = params.y;
                    touchStart[0] = event.getRawX();
                    touchStart[1] = event.getRawY();
                    dragging[0] = false;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - touchStart[0];
                    float dy = event.getRawY() - touchStart[1];

                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) {
                        dragging[0] = true;
                    }

                    if (dragging[0]) {
                        params.x = Math.max(0, startPosition[0] - (int) dx);
                        params.y = Math.max(0, startPosition[1] + (int) dy);
                        try {
                            windowManager.updateViewLayout(button, params);
                        } catch (Exception e) {
                            android.util.Log.e("DARK_SIGMA", "DS drag failed", e);
                        }
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    positionPrefs.edit().putInt("x", params.x)
                        .putInt("y", params.y).apply();

                    if (!dragging[0]) {
                        requestScan();
                        showScanResult("SCAN REQUESTED\nWAITING FOR FRAME");
                        updateNotification("DS tapped - scan requested");
                    }
                    return true;

                case MotionEvent.ACTION_CANCEL:
                    positionPrefs.edit().putInt("x", params.x)
                        .putInt("y", params.y).apply();
                    return true;
            }
            return true;
        });

        try {
            windowManager.addView(button, params);
            floatingButton = button;

            scanResultView = new TextView(this);
            scanResultView.setText("DS READY");
            scanResultView.setTextColor(Color.WHITE);
            scanResultView.setTextSize(12);
            scanResultView.setGravity(Gravity.CENTER);
            scanResultView.setPadding(dp(10), dp(8), dp(10), dp(8));

            GradientDrawable resultBg = new GradientDrawable();
            resultBg.setColor(Color.rgb(15, 25, 22));
            resultBg.setCornerRadius(dp(8));
            resultBg.setStroke(dp(1), Color.rgb(0, 255, 130));
            scanResultView.setBackground(resultBg);

            WindowManager.LayoutParams resultParams =
                new WindowManager.LayoutParams(
                    dp(190),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                );
            resultParams.gravity = Gravity.TOP | Gravity.END;
            resultParams.x = dp(8);
            resultParams.y = dp(245);
            windowManager.addView(scanResultView, resultParams);
        } catch (Exception e) {
            android.util.Log.e("DARK_SIGMA", "Overlay creation failed", e);
        }
    }

    private void showScanResult(String message) {
        mainHandler.post(() -> {
            if (scanResultView != null) {
                scanResultView.setText(message);
                scanResultView.setVisibility(View.VISIBLE);
            }
        });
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
        if (scanResultView != null && windowManager != null) {
            try {
                windowManager.removeView(scanResultView);
            } catch (Exception ignored) {}
            scanResultView = null;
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
