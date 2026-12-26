package quillwright.engine;
import com.google.gson.*;
import com.mojang.datafixers.util.Pair;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.*;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.resource.*;
import net.minecraft.text.*;
import net.minecraft.util.Identifier;
import quillwright.core.Measurer;
/**
 * Runs Minecraft's own font loader (FontManager), glyph lookup (FontStorage) and line breaker (TextHandler)
 * without starting the game. The only part replaced is the step that uploads glyph pictures to the graphics card.
 */
public final class McEngine implements Measurer {
    public final String fontName;
    private final TextRenderer renderer; private final Map<Identifier, List<Font.FontFilterPair>> fonts = new HashMap<>();
    private final Map<Identifier, FontStorage> stores = new HashMap<>(); private final FontStorage missing;
    private final Set<FontFilterType> filters; private final Map<Integer, GlyphImage> images = new ConcurrentHashMap<>();
    private final byte[] bookPng, nextPng, backPng;

    private static final class NoUpload extends GlyphBaker {
        NoUpload(Identifier id) { super(null, id); }
        @Override public void clear() {} @Override public void close() {}
        @Override public BakedGlyphImpl bake(GlyphMetrics m, UploadableGlyph g) { return new BakedGlyphImpl(m, null, null, 0, 0, 0, 0, g.getXMin(), g.getXMax(), g.getYMin(), g.getYMax()); }
    }
    /** @param assets the launcher's assets folder; @param index the asset index json; @param pack a resource pack, or null for the plain game */
    public McEngine(Path clientJar, Path assets, Path index, Path pack) throws Exception { this(clientJar, assets, index, pack, false); }
    /** @param small the "Force Unicode Font" setting: much narrower letters, which many old books were written in */
    public McEngine(Path clientJar, Path assets, Path index, Path pack, boolean small) throws Exception { this(packs(clientJar, assets, index, pack), pack == null ? "Minecraft" : pack.getFileName().toString().replaceAll("\\.zip$", "").replaceAll("\u00a7.", ""), true, small); }
    private static List<ResourcePack> packs(Path clientJar, Path assets, Path index, Path pack) throws IOException {
        FilePack base = new FilePack("vanilla").zip(clientJar);
        JsonObject objs = JsonParser.parseString(Files.readString(index)).getAsJsonObject().getAsJsonObject("objects");
        for (var e : objs.entrySet()) if (e.getKey().contains("/font/")) {
            String h = e.getValue().getAsJsonObject().get("hash").getAsString(); Path f = assets.resolve("objects").resolve(h.substring(0, 2)).resolve(h);
            if (Files.exists(f)) base.put(e.getKey(), () -> Files.newInputStream(f));
        }
        List<ResourcePack> packs = new ArrayList<>(List.of(base));
        if (pack != null) packs.add(Files.isDirectory(pack) ? new FilePack("pack").folder(pack) : new FilePack("pack").zip(pack));
        return packs;
    }
    public McEngine(List<ResourcePack> packs, String name, boolean closePacks, boolean small) throws Exception {
        fontName = name; filters = small ? Set.of(FontFilterType.field_49112) : Set.of(); LifecycledResourceManagerImpl rm = new LifecycledResourceManagerImpl(ResourceType.field_14188, packs);
        try {
            loadFonts(rm);
            bookPng = texture(rm, "gui/book"); nextPng = texture(rm, "gui/sprites/widget/page_forward"); backPng = texture(rm, "gui/sprites/widget/page_backward");
        } finally { if (closePacks) rm.close(); }
        missing = store(Identifier.ofVanilla("missing"), List.of(new Font.FontFilterPair(new BlankFont(), FontFilterType.FilterMap.NO_FILTER)));
        // Same order the game uses: FontManager hands each list over reversed.
        fonts.forEach((id, l) -> { List<Font.FontFilterPair> r = new ArrayList<>(l); Collections.reverse(r); fonts.put(id, r); stores.put(id, store(id, r)); });
        renderer = new TextRenderer(new TextRenderer.GlyphsProvider() {
            public GlyphProvider getGlyphs(StyleSpriteSource s) { return (s instanceof StyleSpriteSource.Font f ? stores.getOrDefault(f.comp_4590(), missing) : missing).getGlyphs(false); }
            public EffectGlyph getRectangleGlyph() { return missing.getRectangleBakedGlyph(); }
        });
    }
    private FontStorage store(Identifier id, List<Font.FontFilterPair> l) { FontStorage s = new FontStorage(new NoUpload(id)); s.setFonts(l, filters); return s; }
    /** Calls the game's private FontManager.loadIndex: found by its types, since names differ between builds. */
    @SuppressWarnings("unchecked") private void loadFonts(ResourceManager rm) throws Exception {
        Field uf = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe"); uf.setAccessible(true); Object u = uf.get(null);
        Object fm = u.getClass().getMethod("allocateInstance", Class.class).invoke(u, FontManager.class);
        for (Method m : FontManager.class.getDeclaredMethods()) if (m.getReturnType() == CompletableFuture.class && Arrays.equals(m.getParameterTypes(), new Class<?>[]{ResourceManager.class, Executor.class})) {
            m.setAccessible(true); Object idx = ((CompletableFuture<?>) m.invoke(fm, rm, ForkJoinPool.commonPool())).join();
            for (Field f : idx.getClass().getDeclaredFields()) if (f.getType() == Map.class) { f.setAccessible(true); ((Map<Identifier, List<Font.FontFilterPair>>) f.get(idx)).forEach((k, v) -> fonts.put(k, v)); }
        }
        if (!fonts.containsKey(Identifier.ofVanilla("default"))) throw new IllegalStateException("Minecraft's default font did not load");
    }

    // ---- measuring
    public List<int[]> lines(String t) { List<int[]> out = new ArrayList<>(); for (Line l : wrap(t)) out.add(new int[]{l.start, l.end}); return out; }
    private record Line(int start, int end, Style style) {}
    private List<Line> wrap(String t) { // EditBox.rewrap
        List<Line> out = new ArrayList<>(); if (t.isEmpty()) { out.add(new Line(0, 0, Style.EMPTY)); return out; }
        renderer.getTextHandler().wrapLines(t, WIDTH, Style.EMPTY, false, (s, a, b) -> out.add(new Line(a, b, s)));
        if (t.endsWith("\n")) out.add(new Line(t.length(), t.length(), Style.EMPTY)); return out;
    }
    public int editorLines(String t) { return renderer.getTextHandler().wrapLines(t, WIDTH, Style.EMPTY).size() + (t.endsWith("\n") ? 1 : 0); }
    public int readerLines(String t) { return renderer.getTextHandler().wrapLines(StringVisitable.plain(t), WIDTH, Style.EMPTY).size(); }
    public int lineCount(String t) { return Math.max(editorLines(t), readerLines(t)); }
    public float width(String t) { return renderer.getTextHandler().getWidth(t); }

    // ---- drawing
    public record Glyph(int cp, float x, float advance, int color, boolean bold, boolean italic, boolean underline, boolean strike, boolean shadow) {}
    /** xs[i] is the caret position before character start+i; its last entry is the end of the line. */
    public record DrawLine(int start, int end, float[] xs, List<Glyph> glyphs, Style style) {}
    public static int lineOf(List<DrawLine> ls, int offset) { int k = 0; for (int i = 0; i < ls.size(); i++) if (ls.get(i).start <= offset) k = i; return k; }
    public static float caretX(List<DrawLine> ls, int offset) { DrawLine l = ls.get(lineOf(ls, offset)); return l.xs[Math.max(0, Math.min(l.xs.length - 1, offset - l.start))]; }
    public static int offsetAt(List<DrawLine> ls, int line, float x) {
        if (line < 0) return 0; if (line >= ls.size()) return ls.get(ls.size() - 1).end; DrawLine l = ls.get(line);
        for (int i = 0; i + 1 < l.xs.length; i++) if (x < (l.xs[i] + l.xs[i + 1]) / 2) return l.start + i; return l.end;
    }
    public List<DrawLine> draw(String t) {
        List<DrawLine> out = new ArrayList<>();
        for (Line l : wrap(t)) {
            String s = t.substring(l.start, l.end); float[] xs = new float[s.length() + 1]; Arrays.fill(xs, -1); List<Glyph> gs = new ArrayList<>(); float[] x = {0};
            TextVisitFactory.visitFormatted(s, 0, l.style, l.style, (i, st, cp) -> {
                float adv = renderer.getTextHandler().getWidth(OrderedText.styled(cp, st)); xs[i] = x[0];
                gs.add(new Glyph(cp, x[0], adv, st.getColor() == null ? 0 : st.getColor().getRgb(), st.isBold(), st.isItalic(), st.isUnderlined(), st.isStrikethrough(), false)); x[0] += adv; return true;
            });
            xs[s.length()] = x[0]; for (int i = s.length() - 1; i >= 0; i--) if (xs[i] < 0) xs[i] = xs[i + 1];
            out.add(new DrawLine(l.start, l.end, xs, gs, l.style));
        }
        return out;
    }
    /** A page as the game's reading screen lays it out (BookScreen). Lines after the 14th are never shown to a reader. */
    private static final Style READING = Style.EMPTY.withoutShadow().withColor(-16777216); // BookScreen.STYLE
    public List<DrawLine> drawReader(String t) {
        List<DrawLine> out = new ArrayList<>();
        for (StringVisitable l : renderer.wrapLinesWithoutLanguage(StringVisitable.styled(t, READING), WIDTH)) {
            float[] x = {0}; List<Glyph> gs = new ArrayList<>();
            TextVisitFactory.visitFormatted(l, Style.EMPTY, (i, st, cp) -> { float adv = renderer.getTextHandler().getWidth(OrderedText.styled(cp, st)); gs.add(new Glyph(cp, x[0], adv, st.getColor() == null ? 0xFFFFFF : st.getColor().getRgb() & 0xFFFFFF, st.isBold(), st.isItalic(), st.isUnderlined(), st.isStrikethrough(), st.getShadowColor() == null)); x[0] += adv; return true; });
            out.add(new DrawLine(0, 0, new float[]{0}, gs, Style.EMPTY));
        }
        return out;
    }
    /** Alpha pixels of a glyph. Drawn at (dx, dy) from the line's top left, each pixel `scale` game pixels wide. */
    public record GlyphImage(int w, int h, float dy, float scale, float bold, int[] argb) {}
    public GlyphImage glyph(int cp) { return images.computeIfAbsent(cp, this::loadGlyph); }
    private GlyphImage loadGlyph(int cp) {
        for (Font.FontFilterPair p : fonts.get(Identifier.ofVanilla("default"))) {
            if (!p.comp_2349().isAllowed(filters)) continue;
            net.minecraft.client.font.Glyph g = p.comp_2348().getGlyph(cp); if (g == null) continue;
            try { return read(g); } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
        }
        int[] box = new int[40]; for (int y = 0; y < 8; y++) for (int x = 0; x < 5; x++) if (x == 0 || x == 4 || y == 0 || y == 7) box[y * 5 + x] = -1;
        return new GlyphImage(5, 8, 0, 1, 1, box);
    }
    private static GlyphImage read(net.minecraft.client.font.Glyph g) throws ReflectiveOperationException {
        float bold = g.getMetrics().getBoldOffset();
        if (!g.getClass().isRecord()) return new GlyphImage(0, 0, 0, 1, bold, new int[0]); // spaces
        RecordComponent[] rc = g.getClass().getRecordComponents(); Object[] v = new Object[rc.length];
        for (int i = 0; i < rc.length; i++) { Method a = rc[i].getAccessor(); a.setAccessible(true); v[i] = a.invoke(g); }
        if (v.length == 8 && v[1] instanceof NativeImage img) {
            int x0 = (int) v[2], y0 = (int) v[3], w = (int) v[4], h = (int) v[5]; int[] px = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) px[y * w + x] = img.getColorArgb(x0 + x, y0 + y);
            return new GlyphImage(w, h, 7 - (int) v[7], (float) v[0], bold, px);
        }
        if (v.length == 3 && v[0] instanceof UnihexFont.BitmapGlyph b) {
            int left = (int) v[1], w = (int) v[2] - left + 1; if (w <= 0) return new GlyphImage(0, 0, 0, .5f, bold, new int[0]); int[] px = new int[w * 16];
            for (int y = 0; y < 16; y++) { int row = b.getPixels(y); for (int x = 0; x < w; x++) if ((row >>> (31 - left - x) & 1) != 0) px[y * w + x] = -1; }
            return new GlyphImage(w, 16, 0, .5f, bold, px);
        }
        return new GlyphImage(0, 0, 0, 1, bold, new int[0]);
    }
    /** False when the game has no picture for this character and would show an empty box. */
    public boolean hasGlyph(int cp) { for (Font.FontFilterPair p : fonts.get(Identifier.ofVanilla("default"))) if (!(p.comp_2348() instanceof BlankFont) && p.comp_2348().getGlyph(cp) != null) return true; return false; }
    private static byte[] texture(ResourceManager rm, String n) throws IOException { try (InputStream in = rm.getResource(Identifier.ofVanilla("textures/" + n + ".png")).orElseThrow().getInputStream()) { return in.readAllBytes(); } }
    public byte[] bookPng() { return bookPng; }
    public byte[] arrowPng(boolean forward) { return forward ? nextPng : backPng; }
}
