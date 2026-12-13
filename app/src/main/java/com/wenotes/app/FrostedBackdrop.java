package com.wenotes.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.view.Gravity;
import android.view.View;

final class FrostedBackdrop {
    private FrostedBackdrop() {}

    static void apply(View overlay, View source) {
        if (overlay.getWidth() == 0 || overlay.getHeight() == 0) return;

        // A small snapshot keeps blur inexpensive and works on every supported Android version.
        int width = (overlay.getWidth() + 5) / 6;
        int height = (overlay.getHeight() + 5) / 6;
        Bitmap backdrop = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(backdrop);
        canvas.drawColor(overlay.getContext().getColor(R.color.background));
        int[] overlayPosition = new int[2];
        int[] sourcePosition = new int[2];
        overlay.getLocationOnScreen(overlayPosition);
        source.getLocationOnScreen(sourcePosition);
        canvas.save();
        canvas.scale((float) width / overlay.getWidth(), (float) height / overlay.getHeight());
        canvas.translate(sourcePosition[0] - overlayPosition[0], sourcePosition[1] - overlayPosition[1]);
        source.draw(canvas);
        canvas.restore();

        int[] pixels = new int[width * height];
        int[] buffer = new int[pixels.length];
        backdrop.getPixels(pixels, 0, width, 0, 0, width, height);
        float density = overlay.getResources().getDisplayMetrics().density;
        int radius = Math.max(1, Math.round(12 * density) / 6);
        // Three box passes approximate a soft Gaussian blur; clamp edges to avoid dark borders.
        for (int pass = 0; pass < 3; pass++) {
            blur(pixels, buffer, width, height, radius, true);
            blur(buffer, pixels, width, height, radius, false);
        }
        backdrop.setPixels(pixels, 0, width, 0, 0, width, height);
        canvas.drawColor(Color.argb(72, 255, 255, 255));
        BitmapDrawable background = new BitmapDrawable(overlay.getResources(), backdrop);
        background.setFilterBitmap(true);
        background.setGravity(Gravity.FILL);
        overlay.setBackground(background);
    }

    private static void blur(int[] input, int[] output, int width, int height, int radius, boolean horizontal) {
        int length = horizontal ? width : height;
        int lines = horizontal ? height : width;
        int step = horizontal ? 1 : width;
        int count = radius * 2 + 1;
        for (int line = 0; line < lines; line++) {
            int start = horizontal ? line * width : line;
            int red = 0, green = 0, blue = 0;
            for (int i = -radius; i <= radius; i++) {
                int color = input[start + Math.max(0, Math.min(length - 1, i)) * step];
                red += Color.red(color);
                green += Color.green(color);
                blue += Color.blue(color);
            }
            for (int i = 0; i < length; i++) {
                output[start + i * step] = Color.rgb(red / count, green / count, blue / count);
                int leaving = input[start + Math.max(0, i - radius) * step];
                int entering = input[start + Math.min(length - 1, i + radius + 1) * step];
                red += Color.red(entering) - Color.red(leaving);
                green += Color.green(entering) - Color.green(leaving);
                blue += Color.blue(entering) - Color.blue(leaving);
            }
        }
    }
}
