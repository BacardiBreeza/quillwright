package quillwright.core;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.IntToDoubleFunction;

/**
 * Turns a photograph into a page of text the game can show.
 *
 * Minecraft's letters are all different widths, so a picture laid out on a fixed grid comes out crooked. Here every
 * line is solved as a whole instead: of all the ways to fill 114 pixels with the chosen characters, it takes the one
 * whose ink best matches the picture. What a line gets wrong is passed down to the line below.
 */
public final class Art {
    /** A character as the game draws it. Same meaning as the engine's glyph picture. */
    public record Sign(int w, int h, float dy, float scale, int[] argb) {}

    /**
     * @param style ink (solid blocks, the clearest), dots or letters
     * @param rows  lines of the page the picture takes up, 3 to 14
     * @param wide  1 for one page, 2 for a picture across two facing pages
     * @param light, contrast, detail  -100 to 100, 0 leaves the photograph as it is
     * @param fill  true crops the picture to the page, false shows all of it
     * @param across, down  which part to keep when cropping, 0 to 100
     */
    public record Options(String style, int rows, int wide, int light, int contrast, int detail, boolean invert, boolean colour, boolean fill, int across, int down, String caption) {}

    private static final int LINE = 9, W = Measurer.WIDTH;
    private static final String LETTERS = " .:-=+*/\\|oxsezaXOZ0H#%8&B@";
    /** Colours that can be read on the game's paper, with their codes. */
    private static final String CODES = "0123456789c";
    private static final int[] INKS = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA, 0x555555, 0x5555FF, 0xFF5555};

    private final Measurer m; private final IntFunction<Sign> signs; private final Options o;
    private Art(Measurer m, IntFunction<Sign> signs, Options o) { this.m = m; this.signs = signs; this.o = o; }

    /** One character ready to place: its ink on a grid of cells, each 2 pixels wide and 3 high. */
    private record Stamp(String text, int advance, float[] ink) {}
    private static final int CW = 2, CH = 3, DOWN = LINE / CH;

    /** The picture as pages of text: one, or two when it runs across a spread. */
    public static List<String> pages(Measurer m, IntFunction<Sign> signs, BufferedImage photo, Options o) {
        if (!List.of("ink", "dots", "letters").contains(o.style)) throw new IllegalArgumentException("Unknown picture style " + o.style);
        if (o.rows < 3 || o.rows > Measurer.MAX_LINES) throw new IllegalArgumentException("A picture takes from 3 to 14 lines");
        return new Art(m, signs, o).draw(solid(photo));
    }

    /** Pale artwork with a see-through background would vanish on white paper, so its tones are turned over first. */
    private static BufferedImage solid(BufferedImage s) {
        if (!s.getColorModel().hasAlpha()) return s; int w = s.getWidth(), h = s.getHeight(); long clear = 0; double tone = 0, ink = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int c = s.getRGB(x, y), a = c >>> 24; if (a < 40) clear++; ink += a; tone += a * (.299 * (c >> 16 & 255) + .587 * (c >> 8 & 255) + .114 * (c & 255)); }
        if (clear < w * (double) h * .02 || ink == 0 || tone / ink < 165) return s; BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int c = s.getRGB(x, y); o.setRGB(x, y, c & 0xff000000 | ~c & 0xffffff); } return o;
    }
    private List<String> draw(BufferedImage photo) {
        int wide = o.wide == 2 ? 2 : 1; List<String> caption = caption(wide); int rows = o.rows - (caption.isEmpty() ? 0 : caption.size());
        if (rows < 2) throw new IllegalArgumentException("That caption is too long for a picture this small");
        BufferedImage im = frame(photo, W * wide, rows * LINE); float[] dark = darkness(im); List<String> out = new ArrayList<>();
        for (int p = 0; p < wide; p++) {
            List<List<Stamp>> lines = o.style.equals("letters") ? solve(dark, W * wide, p * W, rows, stamps()) : cells(dark, W * wide, p * W, rows);
            String text = o.colour ? coloured(lines, im, p * W, Measurer.MAX_CHARS - (p == 0 ? length(caption) : 0)) : plain(lines);
            if (p == 0) for (String c : caption) text += "\n" + c;
            out.add(text);
        }
        return out;
    }
    private static int length(List<String> l) { int n = 0; for (String s : l) n += s.length() + 1; return n; }
    private List<String> caption(int wide) {
        String c = o.caption == null ? "" : Book.clean(o.caption).replace('\n', ' ').strip(); if (c.isEmpty()) return List.of();
        List<String> l = List.of(Craft.title(m, c).split("\n")); if (l.size() > 3) throw new IllegalArgumentException("Keep the caption to three lines"); return l;
    }

    // ---- the photograph
    /** Cropped or fitted to the space, on white. */
    private BufferedImage frame(BufferedImage src, int w, int h) {
        double k = o.fill ? Math.max(w / (double) src.getWidth(), h / (double) src.getHeight()) : Math.min(w / (double) src.getWidth(), h / (double) src.getHeight());
        double dw = src.getWidth() * k, dh = src.getHeight() * k, x = (w - dw) * (o.fill ? o.across / 100.0 : .5), y = (h - dh) * (o.fill ? o.down / 100.0 : .5);
        // Shrink by halves first, so fine detail is averaged and not skipped.
        BufferedImage s = src; while (s.getWidth() > dw * 2 && s.getHeight() > dh * 2) s = scaled(s, Math.max(1, s.getWidth() / 2), Math.max(1, s.getHeight() / 2));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); Graphics2D g = out.createGraphics(); g.setColor(Color.WHITE); g.fillRect(0, 0, w, h);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(s, (int) Math.round(x), (int) Math.round(y), (int) Math.round(dw), (int) Math.round(dh), null); g.dispose(); return out;
    }
    private static BufferedImage scaled(BufferedImage s, int w, int h) {
        BufferedImage o = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); Graphics2D g = o.createGraphics(); g.setColor(Color.WHITE); g.fillRect(0, 0, w, h);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(s, 0, 0, w, h, null); g.dispose(); return o;
    }
    /** How much ink each pixel wants, 0 to 1, after stretching the tones and applying the sliders. */
    private float[] darkness(BufferedImage im) {
        int w = im.getWidth(), h = im.getHeight(); float[] v = new float[w * h];
        for (int i = 0; i < v.length; i++) { int c = im.getRGB(i % w, i / w); v[i] = (.299f * (c >> 16 & 255) + .587f * (c >> 8 & 255) + .114f * (c & 255)) / 255f; }
        float[] sorted = v.clone(); Arrays.sort(sorted); float lo = sorted[(int) (sorted.length * .02)], hi = sorted[(int) (sorted.length * .98)];
        if (hi - lo > .04f) for (int i = 0; i < v.length; i++) v[i] = Math.max(0, Math.min(1, (v[i] - lo) / (hi - lo)));
        float[] soft = blur(blur(v, w, h, 4), w, h, 4); float sharp = Math.max(0, .9f + o.detail / 50f), gain = 1.35f * (float) Math.pow(2, o.contrast / 50.0); float lift = o.light / 200f;
        for (int i = 0; i < v.length; i++) { float x = v[i] + sharp * (v[i] - soft[i]); x = (x - .5f) * gain + .55f + lift; x = Math.max(0, Math.min(1, x)); v[i] = o.invert ? x : 1 - x; }
        return v;
    }
    private static float[] blur(float[] v, int w, int h, int r) {
        float[] a = new float[v.length], b = new float[v.length];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float s = 0; int n = 0; for (int k = Math.max(0, x - r); k <= Math.min(w - 1, x + r); k++, n++) s += v[y * w + k]; a[y * w + x] = s / n; }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float s = 0; int n = 0; for (int k = Math.max(0, y - r); k <= Math.min(h - 1, y + r); k++, n++) s += a[k * w + x]; b[y * w + x] = s / n; }
        return b;
    }

    // ---- the characters
    private List<Stamp> stamps() {
        List<Stamp> out = new ArrayList<>(); for (int cp : LETTERS.codePoints().toArray()) { String s = Character.toString(cp); int adv = Math.round(m.width(s)); if (adv >= 1) out.add(new Stamp(s, adv, ink(cp == ' ' ? null : signs.apply(cp), adv))); } return out;
    }
    /** Share of each pixel column and row a character covers, sampled at half pixels. */
    private static float[] ink(Sign g, int adv) {
        float[] px = new float[adv * LINE]; if (g == null || g.w == 0) return px;
        for (int y = 0; y < LINE * 2; y++) for (int x = 0; x < adv * 2; x++) { int gx = (int) Math.floor((x + .5) / 2 / g.scale), gy = (int) Math.floor(((y + .5) / 2 - g.dy) / g.scale); if (gx >= 0 && gx < g.w && gy >= 0 && gy < g.h && (g.argb[gy * g.w + gx] >>> 24) > 127) px[y / 2 * adv + x / 2] += .25f; }
        return px;
    }

    // ---- fitting
    private List<List<Stamp>> solve(float[] dark, int stride, int left, int rows, List<Stamp> stamps) {
        // The darkest character sets what "black" can look like, so shadows keep their shape and don't all fill in.
        double most = 0; for (Stamp s : stamps) { double t = 0; for (float f : s.ink) t += f; most = Math.max(most, t / s.ink.length); } final float full = (float) (most * .92);
        List<List<Stamp>> out = new ArrayList<>(); int cols = W / CW; float[] owed = new float[W];
        for (int r = 0; r < rows; r++) {
            float[] want = new float[W * LINE]; for (int y = 0; y < LINE; y++) for (int x = 0; x < W; x++) want[y * W + x] = Math.max(-.2f, Math.min(1.2f, dark[(r * LINE + y) * stride + left + x] * full + owed[x]));
            double[] best = new double[W + 1]; int[] from = new int[W + 1]; Stamp[] took = new Stamp[W + 1]; Arrays.fill(best, Double.MAX_VALUE); best[0] = 0; double[] skip = new double[W + 1];
            for (int x = 0; x < W; x++) { double t = 0; for (int y = 0; y < LINE; y++) t += Math.max(0, want[y * W + x]); skip[x + 1] = skip[x] + t * t / LINE; }
            for (int x = 0; x < W; x++) { if (best[x] == Double.MAX_VALUE) continue; for (Stamp s : stamps) { int e = x + s.advance; if (e > W) continue; double c = best[x] + cost(want, x, s); if (c < best[e]) { best[e] = c; from[e] = x; took[e] = s; } } }
            int end = 0; double low = Double.MAX_VALUE; for (int x = 0; x <= W; x++) if (best[x] < Double.MAX_VALUE) { double c = best[x] + skip[W] - skip[x]; if (c < low) { low = c; end = x; } }
            LinkedList<Stamp> line = new LinkedList<>(); float[] got = new float[W]; for (int x = end; x > 0; x = from[x]) { Stamp s = took[x]; line.addFirst(s); for (int k = 0; k < s.advance; k++) for (int y = 0; y < LINE; y++) got[from[x] + k] += s.ink[y * s.advance + k] / LINE; }
            while (!line.isEmpty() && line.getLast().text.equals(" ")) line.removeLast(); out.add(line);
            // Pass on what this line missed, spread a little sideways so it doesn't gather into stripes.
            float[] miss = new float[W]; for (int x = 0; x < W; x++) { float t = 0; for (int y = 0; y < LINE; y++) t += want[y * W + x] / LINE; miss[x] = t - got[x]; }
            for (int x = 0; x < W; x++) { float t = 0; int n = 0; for (int k = Math.max(0, x - 3); k <= Math.min(W - 1, x + 3); k++, n++) t += miss[k]; owed[x] = Math.max(-.25f, Math.min(.25f, t / n * .5f)); }
        }
        return out;
    }
    /** A character made of 2 by 4 cells: which are inked, and how far apart they stand. */
    private record Cells(Stamp stamp, int across, int mask) {}
    /** Fine and even thresholds, so greys become a regular texture instead of noise. */
    private static final int[][] SCREEN = {{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};
    /** Pictures from characters that are small grids themselves: solid ink blocks, or dots. */
    private List<List<Stamp>> cells(float[] dark, int stride, int left, int rows) {
        boolean ink = o.style.equals("ink"); double step = ink ? 2 : 1.5; List<Cells> set = new ArrayList<>(); set.add(new Cells(new Stamp(" ", Math.round(m.width(" ")), null), 0, 0));
        if (!ink) for (int k = 1; k < 256; k++) { int cp = 0x2800 + k; int[] bit = {0, 3, 1, 4, 2, 5, 6, 7}; int mask = 0; for (int i = 0; i < 8; i++) if ((k >> bit[i] & 1) != 0) mask |= 1 << i; set.add(new Cells(new Stamp(Character.toString(cp), Math.round(m.width(Character.toString(cp))), null), 2, mask)); }
        else { Set<Integer> have = new HashSet<>(); for (int[] range : new int[][]{{0x2580, 0x259f}, {0x1cd00, 0x1cde5}, {0x1fb82, 0x1fb8f}, {0x1cea0, 0x1cebf}}) for (int cp = range[0]; cp <= range[1]; cp++) { Cells c = block(cp); if (c != null && have.add(c.mask * 4 + c.across)) set.add(c); } }
        List<List<Stamp>> out = new ArrayList<>(); double pitch = LINE / 4.0;
        for (int r = 0; r < rows; r++) {
            double[] best = new double[W + 1]; int[] from = new int[W + 1]; Cells[] took = new Cells[W + 1]; Arrays.fill(best, Double.MAX_VALUE); best[0] = 0; double[][] sum = new double[4][W + 1];
            for (int k = 0; k < 4; k++) for (int x = 0; x < W; x++) { double t = 0; for (int q = 0; q < 4; q++) t += dark[Math.min(dark.length / stride - 1, (int) (r * LINE + (k + (q + .5) / 4) * pitch)) * stride + left + x]; sum[k][x + 1] = sum[k][x] + t / 4; }
            for (int x = 0; x < W; x++) if (best[x] < Double.MAX_VALUE) {
                double[] on = new double[8]; for (int k = 0; k < 4; k++) for (int q = 0; q < 2; q++) { double a = x + q * step, b = Math.min(W, a + step); if (a >= W) { on[k * 2 + q] = 1; continue; } on[k * 2 + q] = limit(r * 4 + k, (int) Math.round(a / step)) - (area(sum[k], b) - area(sum[k], a)) / (b - a); }
                for (Cells c : set) { int e = x + c.stamp.advance; if (e > W) continue; double t = best[x], used = c.across * step;
                    for (int i = 0; i < 8; i++) if (i % 2 < c.across) t += (c.mask >> i & 1) != 0 ? on[i] * step : -on[i] * step;
                    for (int k = 0; k < 4; k++) if (e > x + used) { double gap = area(sum[k], e) - area(sum[k], x + used); t += c.across == 0 ? (gap - .5 * (e - x)) : (gap - .5 * (e - x - used)) * .5; } // bare paper costs more where the picture is dark
                    if (t < best[e]) { best[e] = t; from[e] = x; took[e] = c; } }
            }
            int end = 0; double low = Double.MAX_VALUE; for (int x = 0; x <= W; x++) if (best[x] < Double.MAX_VALUE) { double t = best[x]; for (int k = 0; k < 4; k++) t += sum[k][W] - sum[k][x] - .5 * (W - x); /* the rest of the line is left as paper */ if (t < low) { low = t; end = x; } }
            LinkedList<Stamp> line = new LinkedList<>(); for (int x = end; x > 0; x = from[x]) line.addFirst(took[x].stamp); while (!line.isEmpty() && line.getLast().text.equals(" ")) line.removeLast(); out.add(line);
        }
        return out;
    }
    private static double limit(int y, int x) { return .5 + (SCREEN[y & 3][x & 3] - 7.5) / 16 * .62; }
    private static double area(double[] sum, double x) { int i = (int) x; return i >= W ? sum[W] : sum[i] + (sum[i + 1] - sum[i]) * (x - i); }
    /** Reads a block character's cells from its picture. Null if it isn't made of whole cells, or the game lacks it. */
    private Cells block(int cp) {
        int adv = Math.round(m.width(Character.toString(cp))), across = (adv - 1) / 2, mask = 0; if (adv != 3 && adv != 5) return null; float[] px = ink(signs.apply(cp), adv);
        for (int k = 0; k < 4; k++) for (int q = 0; q < across; q++) { float n = 0; for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++) n += px[(k * 2 + y) * adv + q * 2 + x]; if (n > 3.9f) mask |= 1 << k * 2 + q; else if (n > .1f) return null; }
        return new Cells(new Stamp(Character.toString(cp), adv, null), across, mask);
    }
    /** How badly a character standing at x matches the picture: tone over small cells first, then where the ink falls. */
    private static double cost(float[] want, int x, Stamp s) {
        int a = s.advance; double c = 0, all = 0;
        for (int cy = 0; cy < DOWN; cy++) for (int cx = 0; cx < a; cx += CW) { double d = 0; int n = 0; for (int y = cy * CH; y < cy * CH + CH; y++) for (int k = cx; k < Math.min(a, cx + CW); k++, n++) d += want[y * W + x + k] - s.ink[y * a + k]; c += d * d / n; all += d; }
        return c + 1.6 * all * all / (a * LINE);
    }

    // ---- text
    private static String plain(List<List<Stamp>> lines) { StringBuilder b = new StringBuilder(); for (int i = 0; i < lines.size(); i++) { if (i > 0) b.append('\n'); for (Stamp s : lines.get(i)) b.append(s.text); } return b.toString(); }
    /** The same, with a colour code wherever the ink changes. Changes are made dearer until the page fits its 1,024 characters. */
    private String coloured(List<List<Stamp>> lines, BufferedImage im, int left, int room) {
        for (double toll = 500; ; toll *= 1.6) { String t = colour(lines, im, left, toll); if (t.length() <= room - 2) return t; if (toll > 1e9) return plain(lines); }
    }
    private static String colour(List<List<Stamp>> lines, BufferedImage im, int left, double toll) {
        List<double[]> costs = new ArrayList<>(); List<String> text = new ArrayList<>(); int n = INKS.length;
        for (int r = 0; r < lines.size(); r++) {
            if (r > 0) { costs.add(null); text.add("\n"); } int x = left;
            for (Stamp s : lines.get(r)) { text.add(s.text); if (s.text.equals(" ")) costs.add(null); else { long R = 0, G = 0, B = 0; int c = 0; for (int y = r * LINE; y < (r + 1) * LINE; y++) for (int k = x; k < Math.min(x + s.advance, im.getWidth()); k++, c++) { int v = im.getRGB(k, y); R += v >> 16 & 255; G += v >> 8 & 255; B += v & 255; } costs.add(distance(R / c, G / c, B / c)); } x += s.advance; }
        }
        double[] at = new double[n]; Arrays.fill(at, toll); at[0] = 0; int[][] back = new int[costs.size()][];
        for (int i = 0; i < costs.size(); i++) { double[] c = costs.get(i); if (c == null) continue; int low = 0; for (int k = 1; k < n; k++) if (at[k] < at[low]) low = k; double[] next = new double[n]; back[i] = new int[n]; for (int k = 0; k < n; k++) { boolean stay = at[k] <= at[low] + toll; next[k] = (stay ? at[k] : at[low] + toll) + c[k]; back[i][k] = stay ? k : low; } at = next; }
        int k = 0; for (int j = 1; j < n; j++) if (at[j] < at[k]) k = j; int[] ink = new int[costs.size()]; for (int i = costs.size() - 1; i >= 0; i--) { ink[i] = k; if (back[i] != null) k = back[i][k]; }
        StringBuilder b = new StringBuilder(); int now = 0; for (int i = 0; i < text.size(); i++) { if (costs.get(i) != null && ink[i] != now) { now = ink[i]; b.append('\u00a7').append(CODES.charAt(now)); } b.append(text.get(i)); } if (now != 0) b.append("\u00a70"); return b.toString();
    }
    /** Mostly hue: how dark a spot looks is already settled by the characters. */
    private static double[] distance(double r, double g, double b) {
        double y = .299 * r + .587 * g + .114 * b, u = (b - y) * 1.5, v = (r - y) * 1.5; double[] d = new double[INKS.length];
        for (int i = 0; i < d.length; i++) { int c = INKS[i]; double cr = c >> 16 & 255, cg = c >> 8 & 255, cb = c & 255, cy = .299 * cr + .587 * cg + .114 * cb, du = cb - cy - u, dv = cr - cy - v, dy = cy - y * .6; d[i] = du * du + dv * dv + .12 * dy * dy; } return d;
    }
}
