namespace Quill;

/// <summary>Makes a page of game text out of a photograph, with a live preview drawn exactly as the game would.</summary>
sealed class PhotoArt
{
    static readonly string[] Kinds = { ".jpg", ".jpeg", ".png", ".bmp", ".gif", ".tif", ".tiff", ".webp", ".heic" };
    public static bool Is(string file) => Kinds.Contains(Path.GetExtension(file).ToLowerInvariant());

    readonly Shell sh; readonly byte[] png; readonly string key = Guid.NewGuid().ToString("N");
    string style = "ink"; int rows = 14, wide = 1; bool colour, invert, fill = true; readonly Slider light, contrast, detail, place; readonly TextBox caption;
    readonly Image left = Pic(), right = Pic(); readonly TextBlock note = T.Text("", 14.5, T.AshB); string[] texts; int asked; Action<string[]> use;

    /// <summary>Asks for a photograph, then opens the picture maker.</summary>
    public static void Choose(Shell sh, Action<string[]> to = null)
    {
        if (sh.S.St == null) { sh.Toast("Open a book first"); return; }
        var d = new Microsoft.Win32.OpenFileDialog { Title = "Choose a photo", Filter = "Pictures|" + string.Join(";", Kinds.Select(k => "*" + k)) + "|Every file|*.*" };
        if (d.ShowDialog(sh) == true) Open(sh, d.FileName, to);
    }

    public static void Open(Shell sh, string file, Action<string[]> to = null)
    {
        if (sh.S.St == null) { sh.Toast("Open a book first, then drop the photo on it"); return; }
        byte[] data;
        try { data = Load(file); }
        catch (Exception e) { Program.Log(e); sh.Toast("Windows couldn't open that picture. Try saving it as a JPG or PNG."); return; }
        new PhotoArt(sh, data) { use = to }.Show();
    }

    /// <summary>Reads any picture Windows can, turns it the right way up and shrinks it. The original file is never changed.</summary>
    static byte[] Load(string file)
    {
        BitmapSource b; int turn = 1;
        using (var s = File.OpenRead(file))
        {
            var f = BitmapFrame.Create(s, BitmapCreateOptions.None, BitmapCacheOption.OnLoad); b = f;
            // Phones store photographs sideways with a note saying which way is up.
            try { if (f.Metadata is BitmapMetadata m && m.GetQuery("/app1/ifd/{ushort=274}") is ushort o) turn = o; } catch { }
        }
        double k = Math.Min(1, 1000.0 / Math.Max(b.PixelWidth, b.PixelHeight));
        var t = new TransformGroup(); t.Children.Add(new ScaleTransform(k, k));
        double angle = turn switch { 3 => 180, 6 => 90, 8 => 270, _ => 0 }; if (angle != 0) t.Children.Add(new RotateTransform(angle));
        var e = new PngBitmapEncoder(); e.Frames.Add(BitmapFrame.Create(new TransformedBitmap(b, t)));
        using var to = new MemoryStream(); e.Save(to); return to.ToArray();
    }

    static Image Pic() { var i = new Image { SnapsToDevicePixels = true, Margin = new(2, 0, 2, 0) }; RenderOptions.SetBitmapScalingMode(i, BitmapScalingMode.NearestNeighbor); return i; }

    PhotoArt(Shell x, byte[] data)
    {
        sh = x; png = data; light = Slide(); contrast = Slide(); detail = Slide(); place = Slide(); place.Minimum = 0; place.Value = 50; caption = T.Box("", "Leave empty for none"); caption.TextChanged += (_, _) => Draw();
    }
    Slider Slide() { var s = new Slider { Minimum = -100, Maximum = 100, Value = 0, SmallChange = 5, LargeChange = 20, IsMoveToPointEnabled = true }; s.ValueChanged += (_, _) => Draw(); return s; }

    void Show()
    {
        var kind = T.Choice(new[] { ("ink", "Ink", "Solid blocks. The clearest."), ("dots", "Dots", "Fine and pale"), ("letters", "Letters", "Classic text art. Best with simple, bold pictures.") }, style, v => { style = v; Draw(); });
        var size = T.Choice(new[] { ("14", "Whole page", (string)null), ("7", "Half page", null), ("28", "Two pages", "One picture across two facing pages") }, "14", v => { wide = v == "28" ? 2 : 1; rows = v == "7" ? 7 : 14; Draw(); });
        kind.Margin = size.Margin = new(-8, 0, 0, 0);
        var set = T.Col(0,
            T.Field("Made of", kind), T.Field("Size", size), T.Field("Brightness", light), T.Field("Contrast", contrast), T.Field("Sharpness", detail),
            T.Check("Crop to fill the page", fill, v => { fill = v; Draw(); }).With(c => c.Margin = new(0, 0, 0, 6)), T.Field("Which part to keep", place),
            T.Check("Colour", colour, v => { colour = v; Draw(); }).With(c => c.Margin = new(0, 0, 0, 5)), T.Check("Swap light and dark", invert, v => { invert = v; Draw(); }).With(c => c.Margin = new(0, 0, 0, 12)),
            T.Field("Caption", caption), note);
        set.Width = 285;
        var pages = T.Row(0, left, right); pages.HorizontalAlignment = HorizontalAlignment.Center; pages.VerticalAlignment = VerticalAlignment.Top; pages.Margin = new(0, 0, 22, 0);
        sh.Ask("Photo to page", T.Grid_("a", "*,a", pages, set.At(0, 1)), "Add to book", Add, true, 940); Draw();
    }

    JsonObject Ask(bool photo)
    {
        var b = new JsonObject { ["key"] = key, ["style"] = style, ["rows"] = rows, ["wide"] = wide, ["light"] = (int)light.Value, ["contrast"] = (int)contrast.Value, ["detail"] = (int)detail.Value, ["invert"] = invert, ["colour"] = colour, ["fill"] = fill, ["across"] = (int)place.Value, ["down"] = (int)place.Value, ["caption"] = caption.Text };
        if (photo) b["image"] = Convert.ToBase64String(png); return b;
    }

    /// <summary>Redraws the preview. While a slider is moving only the latest position is drawn.</summary>
    async void Draw()
    {
        int n = ++asked; await Task.Delay(70); if (n != asked) return;
        try
        {
            var r = await Engine.Call("art", Ask(false)); if (r.B("send")) r = await Engine.Call("art", Ask(true)); if (n != asked) return;
            var v = PageV.Read(r); await Ink.Know(v); if (n != asked) return; texts = r.A("texts").Select(t => t.GetString()).ToArray();
            int s = (int)Math.Max(1, Math.Round(2 * T.Dpi)); Paint(left, v[0], s, v.Length); right.Visibility = v.Length > 1 ? Visibility.Visible : Visibility.Collapsed; if (v.Length > 1) Paint(right, v[1], s, v.Length);
            note.Foreground = T.AshB; note.Text = $"{string.Join(" and ", texts.Select(t => t.Length.ToString("N0")))} of 1,024 characters. {(use != null ? "It becomes a page of its own in this chapter." : "It goes in as a locked page after the one you're on.")}";
        }
        catch (ApiError e) { if (n != asked) return; texts = null; note.Foreground = T.WarnB; note.Text = e.Message; }
        catch (Exception e) { Program.Log(e); if (n != asked) return; texts = null; note.Foreground = T.WarnB; note.Text = "The preview couldn't be drawn."; }
    }
    static void Paint(Image to, PageV p, int s, int of) { var b = Ink.Page(null, p, s, 96 * T.Dpi, new() { Of = of }); to.Source = b; to.Width = b.PixelWidth / T.Dpi; to.Height = b.PixelHeight / T.Dpi; }

    void Add()
    {
        asked++; if (texts == null) { sh.Toast("There was no picture to add"); return; }
        if (use != null) { use(texts); return; }
        var t = new JsonArray(); foreach (var x in texts) t.Add((JsonNode)x);
        if (!sh.W.IsVisible) sh.View("write"); sh.S.Op("artInsert", new() { ["page"] = sh.S.Cur.p + 1, ["texts"] = t }, say: "Picture added. Ctrl+Z takes it out.");
    }
}
