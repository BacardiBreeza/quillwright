namespace Quill;

/// <summary>Draws book pages pixel for pixel from the game's own pictures.</summary>
static class Ink
{
    sealed class Glyph { public int W, H; public double Dy, S, B; public byte[] Px; public int Adv; }
    static readonly Dictionary<string, Dictionary<int, Glyph>> all = new(); static readonly HashSet<int> asking = new(); static bool fetching;
    public static event Action Arrived;
    public const int PW = 146, PH = 180, TX = 16, TY = 29;
    public static readonly int[] Cols = { 0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA, 0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF };
    public static readonly string[] ColNames = { "Black", "Dark blue", "Dark green", "Dark aqua", "Dark red", "Purple", "Gold", "Grey", "Dark grey", "Blue", "Green", "Aqua", "Red", "Pink", "Yellow", "White" };
    static Pic book, next, back; static readonly Dictionary<int, int[]> papers = new();
    sealed class Pic
    {
        public int W, H; public int[] P; public double K;
        public Pic(byte[] d, double unit) { var f = new FormatConvertedBitmap(BitmapFrame.Create(new MemoryStream(d), BitmapCreateOptions.None, BitmapCacheOption.OnLoad), PixelFormats.Bgra32, null, 0); W = f.PixelWidth; H = f.PixelHeight; P = new int[W * H]; f.CopyPixels(P, W * 4, 0); K = W / unit; }
    }
    static string Keep(string n) => Path.Combine(Engine.App, "cache", n);
    /// <summary>The paper comes from the installed game. A copy is kept beside the game's own cached file so the next start is instant.</summary>
    public static async Task LoadPaper()
    {
        async Task<Pic> one(string n, double unit) { try { return new Pic(File.ReadAllBytes(Keep("paper-" + n)), unit); } catch { } if (!Engine.Ready) return null; var b = await Engine.Get("/" + n); try { File.WriteAllBytes(Keep("paper-" + n), b); } catch { } return new Pic(b, unit); }
        if (book != null) return; var bk = await one("book.png", 256); next = await one("next.png", 23); back = await one("back.png", 23); book = bk; papers.Clear(); Arrived?.Invoke();
    }
    static Glyph Find(int cp) { if (!all.TryGetValue(Engine.Font, out var f)) all[Engine.Font] = f = new(); if (f.TryGetValue(cp, out var g)) return g; asking.Add(cp); return null; }
    /// <summary>Asks for any letters that were needed and not yet known, then has every page redrawn once.</summary>
    public static void Fetch() { if (asking.Count > 0 && Engine.Ready) _ = Learn(); }
    static Task learning = Task.CompletedTask;
    static async Task Learn()
    {
        if (fetching) { await learning; if (asking.Count == 0 || fetching) return; } fetching = true; var done = new TaskCompletionSource(); learning = done.Task;
        try
        {
            while (asking.Count > 0)
            {
                var ask = asking.ToArray(); asking.Clear(); var font = Engine.Font; var r = await Engine.Call("glyphs", new() { ["cps"] = new JsonArray(ask.Select(x => (JsonNode)x).ToArray()), ["font"] = font }); if (!all.TryGetValue(font, out var f)) all[font] = f = new();
                foreach (var p in r.GetProperty("glyphs").EnumerateObject()) { var v = p.Value; var g = new Glyph { W = v.I("w"), H = v.I("h"), Dy = v.GetProperty("dy").GetDouble(), S = v.GetProperty("s").GetDouble(), B = v.GetProperty("b").GetDouble(), Px = v.GetProperty("d").GetBytesFromBase64() }; int far = 0; for (int y = 0; y < g.H; y++) for (int x = 0; x < g.W; x++) if (g.Px[(y * g.W + x) * 4 + 3] != 0) far = Math.Max(far, x + 1); g.Adv = (int)Math.Floor(.5 + far * g.S) + 1; f[int.Parse(p.Name)] = g; }
                foreach (var c in ask) f.TryAdd(c, new Glyph { Px = Array.Empty<byte>() });
                Arrived?.Invoke();
            }
        }
        catch { } finally { fetching = false; done.TrySetResult(); }
    }
    /// <summary>Makes sure every letter on these pages is known before they are shown.</summary>
    public static async Task Know(IEnumerable<PageV> pages) { foreach (var c in "Page of 0123456789") if (c != ' ') Find(c); foreach (var v in pages) foreach (var l in v.Lines) for (int i = 0; i + 4 < l.G.Length; i += 5) Find((int)l.G[i]); if (asking.Count > 0) await Learn(); }
    public static bool Missing => asking.Count > 0;
    static int[] Paper(int s)
    {
        if (papers.TryGetValue(s, out var p)) return p; int W = PW * s, H = PH * s; p = new int[W * H]; if (book == null) return p;
        for (int y = 0; y < H; y++) { int sy = Math.Min(book.H - 1, (int)((1 + (y + .5) / s) * book.K)); for (int x = 0; x < W; x++) { int v = book.P[sy * book.W + Math.Min(book.W - 1, (int)((20 + (x + .5) / s) * book.K))]; p[y * W + x] = (v >>> 24) > 127 ? v | unchecked((int)0xFF000000) : 0; } }
        if (papers.Count > 6) papers.Clear(); return papers[s] = p;
    }
    static void Put(int[] buf, int W, int H, double x, double y, Glyph m, double S, int c, bool it)
    {
        double u = m.S * S; int cr = c >> 16 & 255, cg = c >> 8 & 255, cb = c & 255; int y0 = Math.Max(0, (int)Math.Ceiling(y - .5)), y1 = Math.Min(H, (int)Math.Ceiling(y + m.H * u - .5));
        for (int py = y0; py < y1; py++)
        {
            int sy = (int)((py + .5 - y) / u); if (sy >= m.H) sy = m.H - 1; double rx = it ? x - .25 * (py + .5 - y) + (1 - .25 * m.Dy) * S : x; int x0 = Math.Max(0, (int)Math.Ceiling(rx - .5)), x1 = Math.Min(W, (int)Math.Ceiling(rx + m.W * u - .5));
            for (int px = x0; px < x1; px++)
            {
                int k = (sy * m.W + Math.Min(m.W - 1, (int)((px + .5 - rx) / u))) * 4, a = m.Px[k + 3]; if (a == 0) continue; int r = m.Px[k] * cr / 255, g = m.Px[k + 1] * cg / 255, b = m.Px[k + 2] * cb / 255; ref int d = ref buf[py * W + px];
                if (a == 255) d = unchecked((int)0xFF000000) | r << 16 | g << 8 | b; else { int n = 255 - a, da = d >>> 24; d = (a + da * n / 255) << 24 | (r * a + (d >> 16 & 255) * n) / 255 << 16 | (g * a + (d >> 8 & 255) * n) / 255 << 8 | (b * a + (d & 255) * n) / 255; }
            }
        }
    }
    static void Rect(int[] buf, int W, int H, double x, double y, double w, double h, int rgb, int a = 255)
    {
        int x0 = Math.Max(0, (int)Math.Round(x)), x1 = Math.Min(W, (int)Math.Round(x + w)), y0 = Math.Max(0, (int)Math.Round(y)), y1 = Math.Min(H, (int)Math.Round(y + h)), n = 255 - a;
        for (int py = y0; py < y1; py++) for (int px = x0; px < x1; px++) { ref int d = ref buf[py * W + px]; int da = d >>> 24; d = Math.Min(255, a + da * n / 255) << 24 | ((rgb >> 16 & 255) * a + (d >> 16 & 255) * n) / 255 << 16 | ((rgb >> 8 & 255) * a + (d >> 8 & 255) * n) / 255 << 8 | ((rgb & 255) * a + (d & 255) * n) / 255; }
    }
    /// <summary>One line of glyph runs: letter, position, width, colour, style. force replaces the colour.</summary>
    public static void Run(int[] buf, int W, int H, double[] g, double ox, double oy, double S, int force = -1)
    {
        for (int i = 0; i + 4 < g.Length; i += 5)
        {
            int f = (int)g[i + 4], c = force >= 0 ? force : (int)g[i + 3]; double gx = g[i + 1], adv = g[i + 2]; var m = Find((int)g[i]); bool it = (f & 2) != 0, bold = (f & 1) != 0;
            if (m != null && m.W > 0)
            {
                if ((f & 16) != 0) { double sh = m.S == .5 ? .5 : 1; int k = (c & 0xFCFCFC) >> 2; Put(buf, W, H, (ox + gx + sh) * S, (oy + m.Dy + sh) * S, m, S, k, it); if (bold) Put(buf, W, H, (ox + gx + sh + m.B) * S, (oy + m.Dy + sh) * S, m, S, k, it); }
                Put(buf, W, H, (ox + gx) * S, (oy + m.Dy) * S, m, S, c, it); if (bold) Put(buf, W, H, (ox + gx + m.B) * S, (oy + m.Dy) * S, m, S, c, it);
            }
            if ((f & 4) != 0) Rect(buf, W, H, (ox + gx - 1) * S, (oy + 8) * S, (adv + 1) * S, S, c); if ((f & 8) != 0) Rect(buf, W, H, (ox + gx - 1) * S, (oy + 3.5) * S, (adv + 1) * S, S, c);
        }
    }
    static void Label(int[] buf, int W, int H, string t, int S)
    {
        double w = 0; var ws = new int[t.Length]; bool ok = true; for (int i = 0; i < t.Length; i++) { if (t[i] == ' ') ws[i] = 4; else { var m = Find(t[i]); if (m == null) ok = false; else ws[i] = m.Adv; } w += ws[i]; }
        if (!ok) return; double x = 128 - w; for (int i = 0; i < t.Length; i++) { if (t[i] != ' ') Run(buf, W, H, new double[] { t[i], 0, ws[i], 0, 0 }, x, 15, S); x += ws[i]; }
    }
    public struct Look { public int Of; public int SelA, SelB; public bool Red, Prev, Next; }
    static int[] scratch = Array.Empty<int>();
    /// <summary>Paints a page into a bitmap, making a new one only when the size changed.</summary>
    public static WriteableBitmap Page(WriteableBitmap bmp, PageV v, int S, double dpi, Look o)
    {
        int W = PW * S, H = PH * S; if (scratch.Length != W * H) scratch = new int[W * H]; var buf = scratch; Array.Copy(Paper(S), buf, buf.Length);
        if (v != null)
        {
            Label(buf, W, H, $"Page {v.N + 1} of {o.Of}", S);
            for (int n = 0; n < v.Lines.Length && n <= 16; n++)
            {
                var l = v.Lines[n]; double y = TY + n * 9; if (o.SelB > o.SelA && l.X != null) { int s = Math.Max(o.SelA, l.S), e = Math.Min(o.SelB, l.E); if (s <= e && o.SelB > l.S && o.SelA <= l.E) Rect(buf, W, H, (TX + l.X[s - l.S]) * S, (y - 1) * S, (l.X[e - l.S] - l.X[s - l.S] + (o.SelB > l.E ? 3 : 0)) * S, 9 * S, 0x7A2A1C, 84); }
                Run(buf, W, H, l.G, TX, y, S, o.Red && n >= 14 ? 0xB3261E : -1);
            }
            if (o.Prev) Arrow(buf, W, H, back, 23, S); if (o.Next) Arrow(buf, W, H, next, 96, S);
        }
        return Finish(bmp, buf, W, H, dpi);
    }
    static void Arrow(int[] buf, int W, int H, Pic p, int ax, int S) { if (p == null) return; for (int y = 0; y < 13 * S; y++) for (int x = 0; x < 23 * S; x++) { int v = p.P[Math.Min(p.H - 1, (int)((y + .5) / S * p.H / 13)) * p.W + Math.Min(p.W - 1, (int)((x + .5) / S * p.K))]; if ((v >>> 24) > 127) { int i = (156 * S + y) * W + ax * S + x; if (i < buf.Length) buf[i] = v; } } }
    public static WriteableBitmap Finish(WriteableBitmap bmp, int[] buf, int W, int H, double dpi) { if (bmp == null || bmp.PixelWidth != W || bmp.PixelHeight != H || Math.Abs(bmp.DpiX - dpi) > .5) bmp = new WriteableBitmap(W, H, dpi, dpi, PixelFormats.Pbgra32, null); bmp.WritePixels(new Int32Rect(0, 0, W, H), buf, W * 4, 0); return bmp; }
    /// <summary>A strip of game lettering for buttons and lists.</summary>
    public static WriteableBitmap Strip(double[] g, double scale, double dpi, int force = 0xE4D6BC, int max = 124)
    {
        double w = 8; for (int i = 0; i + 4 < g.Length; i += 5) w = Math.Max(w, g[i + 1] + g[i + 2]); double S = Math.Max(1, Math.Round(scale * dpi / 96)); int W = (int)((Math.Min(Math.Ceiling(w) + 2, max)) * S), H = (int)(12 * S); var buf = new int[W * H]; Run(buf, W, H, g, 1, 2, S, force); return Finish(null, buf, W, H, dpi);
    }
}
