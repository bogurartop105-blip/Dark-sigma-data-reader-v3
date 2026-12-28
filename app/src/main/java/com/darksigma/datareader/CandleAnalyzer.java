package com.darksigma.datareader;

import android.graphics.Bitmap;
import android.graphics.Color;

public class CandleAnalyzer {

    private static class Result {
        int count;
        int bodyCount;
        int totalWidth;
        int totalHeight;
        int totalBodyHeight;
        int latestX;
        int latestBodyHeight;
        int latestBodyWidth;
        int latestUpperWick;
        int latestLowerWick;
        int latestOpenY;
        int latestCloseY;
        int latestHighY;
        int latestLowY;
    }

    public static String analyze(Bitmap bitmap) {
        if (bitmap == null) return "IMAGE NOT AVAILABLE";

        int left = bitmap.getWidth() / 20;
        int right = bitmap.getWidth() * 19 / 20;
        int top = bitmap.getHeight() * 24 / 100;
        int bottom = bitmap.getHeight() * 63 / 100;

        Result red = detect(bitmap, left, right, top, bottom, true);
        Result green = detect(bitmap, left, right, top, bottom, false);

        return "2D CANDLE COMPONENT SCAN\n" +
            "RED COMPONENTS: " + red.count + "\n" +
            "GREEN COMPONENTS: " + green.count + "\n" +
            "RED DENSE BODY CANDIDATES: " + red.bodyCount + "\n" +
            "GREEN DENSE BODY CANDIDATES: " + green.bodyCount + "\n" +
            "RED AVG SIZE: " +
            avg(red.totalWidth, red.count) + "x" +
            avg(red.totalHeight, red.count) + "\n" +
            "GREEN AVG SIZE: " +
            avg(green.totalWidth, green.count) + "x" +
            avg(green.totalHeight, green.count) + "\n" +
            "RED LAST X: " + red.latestX + "\n" +
            "GREEN LAST X: " + green.latestX + "\n" +
            "RED BODY H/W: " +
            red.latestBodyHeight + "/" +
            red.latestBodyWidth + "\n" +
            "RED WICKS U/L: " +
            red.latestUpperWick + "/" +
            red.latestLowerWick + "\n" +
            "GREEN BODY H/W: " +
            green.latestBodyHeight + "/" +
            green.latestBodyWidth + "\n" +
            "GREEN WICKS U/L: " +
            green.latestUpperWick + "/" +
            green.latestLowerWick + "\n" +
            "OHLC PIXEL Y (OPEN/CLOSE): " + red.latestOpenY + "/" + red.latestCloseY + " | " + green.latestOpenY + "/" + green.latestCloseY + "\n" +
            "HIGH/LOW PIXEL Y: " + red.latestHighY + "/" + red.latestLowY + " | " + green.latestHighY + "/" + green.latestLowY + "\n" +
            "STATUS: PIXEL OHLC - PRICE NOT CALIBRATED";
    }

    private static int avg(int total, int count) {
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
        int height = bottom - top;
        int size = width * height;

        byte[] mask = new byte[size];
        boolean[] visited = new boolean[size];
        int[] labels = new int[size];
        int nextComponentId = 1;
        int[] queue = new int[size];

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int color = bitmap.getPixel(left + x, top + y);
                int r = Color.red(color);
                int g = Color.green(color);
                int b = Color.blue(color);

                boolean match = findRed
                    ? r > 110 && r > g * 1.25 && r > b * 1.15
                    : g > 100 && g > r * 1.25 && g > b * 1.15;

                if (match) mask[y * width + x] = 1;
            }
        }

        for (int start = 0; start < size; start++) {
            if (mask[start] == 0 || visited[start]) continue;

            int componentId = nextComponentId++;
            int head = 0;
            int tail = 0;
            queue[tail++] = start;
            visited[start] = true;
            labels[start] = componentId;

            int minX = width;
            int maxX = -1;
            int minY = height;
            int maxY = -1;
            int pixelCount = 0;
            int[] componentRows = new int[height];
            int[] rowMinX = new int[height];
            int[] rowMaxX = new int[height];

            java.util.Arrays.fill(rowMinX, width);
            java.util.Arrays.fill(rowMaxX, -1);

            while (head < tail) {
                int current = queue[head++];
                int x = current % width;
                int y = current / width;

                pixelCount++;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                componentRows[y]++;
                rowMinX[y] = Math.min(rowMinX[y], x);
                rowMaxX[y] = Math.max(rowMaxX[y], x);

                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) continue;

                        int nx = x + dx;
                        int ny = y + dy;

                        if (nx < 0 || nx >= width ||
                            ny < 0 || ny >= height) continue;

                        int next = ny * width + nx;

                        if (mask[next] != 0 && !visited[next]) {
                            visited[next] = true;
                            labels[next] = componentId;
                            queue[tail++] = next;
                        }
                    }
                }
            }

            int componentWidth = maxX - minX + 1;
            int componentHeight = maxY - minY + 1;

            if (componentWidth < 3 || componentWidth > 24 ||
                componentHeight < 8 || componentHeight > 180 ||
                pixelCount < 12) {
                continue;
            }

            result.count++;
            result.totalWidth += componentWidth;
            result.totalHeight += componentHeight;

            int threshold = Math.max(
                3, (componentWidth * 60 + 99) / 100
            );

            int bestStart = -1;
            int bestEnd = -1;
            int bestLength = 0;
            int bestBodyWidth = 0;
            int bestBodyMinX = width;
            int bestBodyMaxX = -1;
            int runStart = -1;

            for (int y = minY; y <= maxY + 1; y++) {
                boolean dense = y <= maxY &&
                    componentRows[y] >= threshold &&
                    rowMaxX[y] >= rowMinX[y] &&
                    (rowMaxX[y] - rowMinX[y] + 1) >= threshold;

                if (dense && runStart == -1) {
                    runStart = y;
                } else if (!dense && runStart != -1) {
                    int runLength = y - runStart;

                    if (runLength > bestLength) {
                        bestLength = runLength;
                        bestStart = runStart;
                        bestEnd = y - 1;

                        int widthTotal = 0;
                        int rowsMeasured = 0;
                        for (int bodyY = runStart; bodyY < y; bodyY++) {
                            int rowWidth =
                                rowMaxX[bodyY] - rowMinX[bodyY] + 1;
                            if (rowWidth > 0) {
                                widthTotal += rowWidth;
                                rowsMeasured++;
                            }
                        }
                        bestBodyWidth = rowsMeasured == 0
                            ? 0 : widthTotal / rowsMeasured;

                        bestBodyMinX = width;
                        bestBodyMaxX = -1;
                        for (int bodyY = runStart; bodyY < y; bodyY++) {
                            if (rowMaxX[bodyY] >= rowMinX[bodyY]) {
                                bestBodyMinX = Math.min(
                                    bestBodyMinX, rowMinX[bodyY]
                                );
                                bestBodyMaxX = Math.max(
                                    bestBodyMaxX, rowMaxX[bodyY]
                                );
                            }
                        }
                    }

                    runStart = -1;
                }
            }

            int minimumBodyHeight = Math.max(6, componentHeight * 18 / 100);
            int minimumBodyWidth = Math.max(3, componentWidth * 50 / 100);

            if (bestLength >= minimumBodyHeight &&
                bestLength * 100 >= componentHeight * 18 &&
                bestBodyWidth >= minimumBodyWidth) {
                result.bodyCount++;
                result.totalBodyHeight += bestLength;

                if (left + maxX >= result.latestX) {
                    result.latestX = left + maxX;
                    result.latestBodyHeight = bestLength;

                    result.latestBodyWidth = bestBodyWidth;

                    int upperWick = 0;
                    for (int wickY = bestStart - 1; wickY >= minY; wickY--) {
                        boolean connected = false;
                        for (int wickX = bestBodyMinX; wickX <= bestBodyMaxX; wickX++) {
                            if (labels[wickY * width + wickX] == componentId) {
                                connected = true;
                                break;
                            }
                        }
                        if (!connected) break;
                        upperWick++;
                    }

                    int lowerWick = 0;
                    for (int wickY = bestEnd + 1; wickY <= maxY; wickY++) {
                        boolean connected = false;
                        for (int wickX = bestBodyMinX; wickX <= bestBodyMaxX; wickX++) {
                            if (labels[wickY * width + wickX] == componentId) {
                                connected = true;
                                break;
                            }
                        }
                        if (!connected) break;
                        lowerWick++;
                    }

                    result.latestUpperWick = upperWick;
                    result.latestLowerWick = lowerWick;

                    result.latestHighY =
                        top + bestStart - upperWick;
                    result.latestLowY =
                        top + bestEnd + lowerWick;
                    result.latestOpenY = top + (findRed ? bestStart : bestEnd);
                    result.latestCloseY = top + (findRed ? bestEnd : bestStart);
                }
            }

        }

        return result;
    }
}
