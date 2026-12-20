package org.mtr.catenarytool.theme;

import net.minecraft.client.gui.DrawContext;

/**
 * MTR 科技风深色 UI 主题色。
 */
public final class MtrTechTheme {

    public static final int BG = 0xE012161C;
    public static final int PANEL_BG = 0xD91A222D;
    public static final int BORDER = 0xFF3A4A5C;
    public static final int ACCENT = 0xFF38BDF8;
    public static final int WARNING = 0xFFF59E0B;
    public static final int ERROR = 0xFFEF4444;
    public static final int SUCCESS = 0xFF22C55E;
    public static final int TEXT_PRIMARY = 0xFFE5E7EB;
    public static final int TEXT_SECONDARY = 0xFF94A3B8;
    public static final int BUTTON_BG = 0xCC1B2430;
    public static final int BUTTON_HOVER = 0xE6243344;
    public static final int PANEL_HEADER = 0xFF162230;
    public static final int BUTTON_ACTIVE = 0xE60F2B3D;
    public static final int SLIDER_TRACK = 0xFF0A1017;
    public static final int TOGGLE_OFF = 0xFF16212D;
    public static final int TOGGLE_ON = 0xCC0B5E78;

    private MtrTechTheme() {
    }

    public static void drawRoundedFill(DrawContext context, int x, int y, int width, int height, int radius, int color) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int r = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
        if (r <= 1) {
            context.fill(x, y, x + width, y + height, color);
            return;
        }
        int rr = r - 1;
        for (int i = 0; i < height; i++) {
            int row = Math.min(i, height - 1 - i);
            int inset = 0;
            if (row < rr) {
                int dy = rr - row;
                int inner = (int) Math.floor(Math.sqrt(Math.max(0, rr * rr - dy * dy)));
                inset = Math.max(0, rr - inner);
            }
            context.fill(x + inset, y + i, x + width - inset, y + i + 1, color);
        }
    }

    public static void drawRoundedPanel(DrawContext context, int x, int y, int width, int height, int radius, int fill, int border) {
        drawRoundedFill(context, x, y, width, height, radius, border);
        if (width > 2 && height > 2) {
            drawRoundedFill(context, x + 1, y + 1, width - 2, height - 2, Math.max(0, radius - 1), fill);
        }
    }

    public static void drawPartIcon(DrawContext context, String partId, int x, int y, int color, int size) {
        int s = Math.max(10, size);
        switch (partId == null ? "" : partId) {
            case "pole" -> {
                context.fill(x + s / 2 - 1, y + 1, x + s / 2 + 1, y + s - 2, color);
                context.fill(x + 3, y + s - 2, x + s - 3, y + s - 1, color);
                context.fill(x + 4, y + 3, x + s - 4, y + 4, color);
                context.fill(x + 2, y + 5, x + 5, y + 6, color);
                context.fill(x + s - 5, y + 5, x + s - 2, y + 6, color);
            }
            case "single_arm" -> {
                context.fill(x + 2, y + 2, x + 4, y + s - 1, color);
                context.fill(x + 1, y + s - 1, x + 6, y + s, color);
                for (int i = 0; i < 4; i++) {
                    context.fill(x + 4 + i * 2, y + 4 + i, x + 6 + i * 2, y + 5 + i, color);
                }
                context.fill(x + s - 3, y + 7, x + s - 2, y + s - 3, color);
            }
            case "double_arm" -> {
                context.fill(x + s / 2 - 1, y + 2, x + s / 2 + 1, y + s - 1, color);
                context.fill(x + s / 2 - 3, y + s - 2, x + s / 2 + 3, y + s - 1, color);
                context.fill(x + 3, y + 4, x + s / 2, y + 5, color);
                context.fill(x + 3, y + 6, x + 4, y + 10, color);
                context.fill(x + s / 2, y + 7, x + s - 3, y + 8, color);
                context.fill(x + s - 4, y + 8, x + s - 3, y + 12, color);
            }
            case "gantry" -> {
                context.fill(x + 2, y + 2, x + 4, y + s - 1, color);
                context.fill(x + s - 4, y + 2, x + s - 2, y + s - 1, color);
                context.fill(x + 2, y + 2, x + s - 2, y + 4, color);
                context.fill(x + s / 2 - 1, y + 4, x + s / 2 + 1, y + 8, color);
                context.fill(x + s / 2 - 3, y + 8, x + s / 2 - 1, y + 9, color);
                context.fill(x + s / 2 + 1, y + 8, x + s / 2 + 3, y + 9, color);
            }
            case "node" -> {
                context.fill(x + s / 2 - 2, y + s / 2 - 2, x + s / 2 + 2, y + s / 2 + 2, color);
                context.fill(x + s / 2 - 4, y + s / 2 - 1, x + s / 2 + 4, y + s / 2 + 1, color);
                context.fill(x + s / 2 - 1, y + s / 2 - 4, x + s / 2 + 1, y + s / 2 + 4, color);
                context.fill(x + 1, y + s / 2, x + s / 2 - 3, y + s / 2 + 1, color);
                context.fill(x + s / 2 + 3, y + s / 2, x + s - 1, y + s / 2 + 1, color);
            }
            default -> {
                drawBorder(context, x + 2, y + 2, s - 4, s - 4, color);
                context.fill(x + s / 2 - 1, y + s / 2 - 1, x + s / 2 + 1, y + s / 2 + 1, color);
            }
        }
    }

    public static void drawPanel(DrawContext context, int x, int y, int width, int height, boolean active) {
        context.fill(x, y, x + width, y + height, PANEL_BG);
        drawBorder(context, x, y, width, height, active ? ACCENT : BORDER);
    }

    public static void drawBorder(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x, y, x + width, y + 1, color);
        context.fill(x, y + height - 1, x + width, y + height, color);
        context.fill(x, y, x + 1, y + height, color);
        context.fill(x + width - 1, y, x + width, y + height, color);
    }

    public static int parseHex(String hex, int fallback) {
        if (hex == null) {
            return fallback;
        }
        String value = hex.trim();
        if (value.startsWith("#")) {
            value = value.substring(1);
        }
        if (value.length() != 6) {
            return fallback;
        }
        try {
            return 0xFF000000 | Integer.parseInt(value, 16);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static int withOpacity(int argb, double opacity) {
        int clamped = (int) Math.round(Math.max(0.0, Math.min(1.0, opacity)) * 255.0);
        return (clamped << 24) | (argb & 0x00FFFFFF);
    }

    public static String toHex(int argb) {
        return String.format("#%06X", argb & 0x00FFFFFF);
    }
}
