package com.darksigma.datareader;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.*;

public class MainActivity extends Activity {

    private static final int CAPTURE_REQUEST = 501;
    private static final int OVERLAY_REQUEST = 500;
    private TextView status;
    private int minutes = 1;

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(18, 24, 18, 18);
        root.setBackgroundColor(Color.rgb(5, 12, 10));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        add(root, "DARK SIGMA", 27, 0xff00ff83);
        add(root, "DATA READER V3", 17, Color.WHITE);
        add(root, "LIVE CHART CAPTURE ENGINE", 12, Color.GRAY);
        add(root, "--------------------------------", 14, Color.GRAY);

        status = add(root, "CAPTURE: NOT CONNECTED", 14, Color.YELLOW);

        add(root, "", 10, Color.WHITE);
        add(root, "[ CANDLE DATA ENGINE ]", 16, Color.WHITE);
        add(root, "OPEN   --     HIGH   --", 13, Color.LTGRAY);
        add(root, "LOW    --     CLOSE  --", 13, Color.LTGRAY);
        add(root, "WICK / BODY / SPEED / MOMENTUM", 12, Color.GRAY);

        add(root, "", 10, Color.WHITE);
        add(root, "[ 101 RULE ANALYSIS ENGINE ]", 16, Color.WHITE);
        add(root, "TREND / BREAKOUT / RETEST", 13, Color.LTGRAY);
        add(root, "BUYER / SELLER PRESSURE", 13, Color.LTGRAY);

        add(root, "", 10, Color.WHITE);
        add(root, "[ TIMEFRAME ]", 15, Color.WHITE);

        LinearLayout choices = new LinearLayout(this);
        for (int m : new int[]{1, 2, 5}) {
            Button b = new Button(this);
            b.setText(m + "M");
            b.setOnClickListener(v -> {
                minutes = m;
                status.setText("TIMEFRAME SELECTED: " + minutes + "M");
            });
            choices.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(choices);

        Button start = new Button(this);
        start.setText("START LIVE CHART CAPTURE");
        start.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                status.setText("ALLOW DISPLAY OVER OTHER APPS");
                Intent overlay = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())
                );
                startActivityForResult(overlay, OVERLAY_REQUEST);
            } else {
                beginCapturePermission();
            }
        });
        root.addView(start);

        Button stop = new Button(this);
        stop.setText("STOP CAPTURE");
        stop.setOnClickListener(v -> {
            stopService(new Intent(this, ChartCaptureService.class));
            status.setText("CAPTURE: STOPPED");
        });
        root.addView(stop);

        Button signal = new Button(this);
        signal.setText("DS SIGNAL");
        signal.setTextSize(18);
        signal.setOnClickListener(v -> {
            if (!ChartCaptureService.isCapturing) {
                status.setText("START LIVE CHART CAPTURE FIRST");
                return;
            }

            ChartCaptureService.requestScan();
            status.setText(
                "LIVE SCAN REQUESTED - OHLC ENGINE PENDING"
            );
        });
        root.addView(signal);

        add(root, "", 10, Color.WHITE);
        add(root, "SYSTEM: WAITING FOR PERMISSION", 12, 0xff00dd88);
        add(root, "SIGNAL ENGINE: NOT STARTED", 12, Color.YELLOW);
    }

    private void beginCapturePermission() {
        MediaProjectionManager manager =
            (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(
            manager.createScreenCaptureIntent(), CAPTURE_REQUEST
        );
    }

    private TextView add(LinearLayout root, String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.MONOSPACE);
        t.setPadding(8, 8, 8, 8);
        root.addView(t);
        return t;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);

        if (request == OVERLAY_REQUEST) {
            if (Settings.canDrawOverlays(this)) {
                status.setText("OVERLAY ALLOWED - REQUESTING SCREEN CAPTURE");
                beginCapturePermission();
            } else {
                status.setText("OVERLAY PERMISSION DENIED");
            }
            return;
        }
        if (request == CAPTURE_REQUEST) {
            if (result == RESULT_OK && data != null) {
                Intent service = new Intent(this, ChartCaptureService.class);
                service.putExtra("resultCode", result);
                service.putExtra("projectionData", data);
                service.putExtra("timeframe", minutes);

                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    startForegroundService(service);
                } else {
                    startService(service);
                }

                status.setText("CAPTURE: STARTING");
            } else {
                status.setText("CAPTURE: PERMISSION DENIED");
            }
        }
    }
}
