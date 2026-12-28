package com.darksigma.datareader;

import android.graphics.Bitmap;
import android.graphics.Color;

public class CandleAnalyzer {

    private static class Result {
        int count;
        int totalWidth;
        int totalHeight;
        int latestX;
        int latestTop;
        int latestBottom;
    }

    public static String analyze(Bitmap bitmap) {
        if (bitmap == null) return "IMAGE NOT AVAILABLE";

        int left = bitmap.getWidth() / 20;
        int right = bitmap.getWidth() * 19 / 20;
        int top = bitmap.getHeight() * 24 / 100;
        int bottom = bitmap.getHeight() * 63 / 100;

        Result red = detect(bitmap, left, right, top, bottom, true);
        Result green = detect(bitmap, left, right, top, bottom, false);

        return "CANDLE GEOMETRY SCAN\n" +
            "RED CANDIDATES: " + red.count + "\n" +
            "GREEN CANDIDATES: " + green.count + "\n" +
            "RED AVG W/H: " + average(red.totalWidth, red.count) +
            "/" + average(red.totalHeight, red.count) + "\n" +
            "GREEN AVG W/H: " + average(green.totalWidth, green.count) +
            "/" + average(green.totalHeight, green.count) + "\n" +
            "RED LAST X: " + red.latestX + "\n" +
            "GREEN LAST X: " + green.latestX + "\n" +
            "STATUS: GEOMETRY EXPERIMENTAL";
    }

    private static int average(int total, int count) {
        return count == 0 ? 0 : total / count;
    }

    private static Result detect(
        Bitmap bitmap,
        int left,
        int right,
        int top,
        int bottom,
        boolean findRed
    ) {
        Result result = new Result();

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

        int i = 0;

        while (i < width) {
            if (pixels[i] < 2) {
                i++;
                continue;
            }

            int start = i;
            int last = i;
            int highest = minY[i];
            int lowest = maxY[i];
            int pixelCount = 0;
            int activeColumns = 0;

            while (i < width && pixels[i] >= 2) {
                last = i;
                highest = Math.min(highest, minY[i]);
                lowest = Math.max(lowest, maxY[i]);
                pixelCount += pixels[i];
                activeColumns++;
                i++;
            }

            int candleWidth = last - start + 1;
            int candleHeight = lowest - highest + 1;

            if (candleWidth >= 3 && candleWidth <= 20
                && candleHeight >= 8 && candleHeight <= 180
                && activeColumns >= 3 && pixelCount >= 10) {

                result.count++;
                result.totalWidth += candleWidth;
                result.totalHeight += candleHeight;
                result.latestX = left + last;
                result.latestTop = highest;
                result.latestBottom = lowest;
            }
        }

        return result;
    }
}
