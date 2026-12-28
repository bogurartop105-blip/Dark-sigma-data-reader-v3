package com.darksigma.datareader;

import android.graphics.Bitmap;
import android.graphics.Color;

public class CandleAnalyzer {

    public static String analyze(Bitmap bitmap) {
        if (bitmap == null) return "IMAGE NOT AVAILABLE";

        int left = bitmap.getWidth() / 20;
        int right = bitmap.getWidth() * 19 / 20;
        int top = bitmap.getHeight() * 24 / 100;
        int bottom = bitmap.getHeight() * 63 / 100;

        int[] red = detect(bitmap, left, right, top, bottom, true);
        int[] green = detect(bitmap, left, right, top, bottom, false);

        return "CHART CANDIDATES\n" +
            "RED: " + red[0] + "\n" +
            "GREEN: " + green[0] + "\n" +
            "ROI: " + left + "-" + right +
            " / " + top + "-" + bottom + "\n" +
            "STATUS: EXPERIMENTAL - OHLC UNVERIFIED";
    }

    private static int[] detect(
        Bitmap bitmap,
        int left,
        int right,
        int top,
        int bottom,
        boolean findRed
    ) {
        int width = right - left;
        int[] minY = new int[width];
        int[] maxY = new int[width];
        int[] pixels = new int[width];

        for (int i = 0; i < width; i++) {
            minY[i] = bottom;
            maxY[i] = top;
        }

        for (int x = left; x < right; x++) {
            int index = x - left;

            for (int y = top; y < bottom; y++) {
                int color = bitmap.getPixel(x, y);
                int r = Color.red(color);
                int g = Color.green(color);
                int b = Color.blue(color);

                boolean match = findRed
                    ? r > 110 && r > g * 1.25 && r > b * 1.15
                    : g > 100 && g > r * 1.25 && g > b * 1.15;

                if (match) {
                    pixels[index]++;
                    minY[index] = Math.min(minY[index], y);
                    maxY[index] = Math.max(maxY[index], y);
                }
            }
        }

        int candidates = 0;
        int start = -1;
        int last = -1;
        int highest = bottom;
        int lowest = top;
        int pixelCount = 0;

        for (int i = 0; i <= width; i++) {
            boolean active = i < width && pixels[i] >= 2;

            if (active) {
                if (start == -1) {
                    start = i;
                    highest = bottom;
                    lowest = top;
                    pixelCount = 0;
                }

                last = i;
                highest = Math.min(highest, minY[i]);
                lowest = Math.max(lowest, maxY[i]);
                pixelCount += pixels[i];

            } else if (start != -1) {
                int candleWidth = last - start + 1;
                int candleHeight = lowest - highest + 1;

                if (candleWidth >= 2 && candleWidth <= 24
                    && candleHeight >= 6 && pixelCount >= 6) {
                    candidates++;
                }

                start = -1;
            }
        }

        return new int[]{candidates};
    }
}
