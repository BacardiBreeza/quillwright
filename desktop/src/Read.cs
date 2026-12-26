using System.Windows.Documents;
namespace Quill;

/// <summary>Reading by candlelight, exactly as the game draws it, with pages that turn.</summary>
sealed class ReadView : Grid
{
    readonly Shell sh; readonly Session s; readonly Canvas table = new() { Focusable = true, Background = Brushes.Transparent, FocusVisualStyle = null }; readonly Light.Pool pool = new(.5, .36, .78, .8); readonly Light.Sparks sparks = new(20); PageV[] v = Array.Empty<PageV>(); public int P; bool two = Desk.B("two", true), turning; int want; readonly TextBox num; readonly TextBlock of, note; readonly Button first, back, next; long wheelAt; readonly QFrame bar; readonly Dictionary<int, PageV> near = new(); string nearKey;
    public ReadView(Shell x)
    {
        sh = x; s = x.S; Background = new ImageBrush(T.Img("desk.jpg")) { Stretch = Stretch.UniformToFill }; num = T.Box("1"); num.Width = 58; num.TextAlignment = TextAlignment.Center; num.KeyDown += (_, e) => { if (e.Key == Key.Enter && int.TryParse(num.Text, out int n)) { e.Handled = true; At(n - 1); table.Focus(); } }; num.LostKeyboardFocus += (_, _) => { if (int.TryParse(num.Text, out int n) && n - 1 != P) At(n - 1); }; of = T.Text("", 15.5, T.AshB); note = T.Text("", 15, T.WarnB); note.HorizontalAlignment = HorizontalAlignment.Center; note.Margin = new(0, 0, 0, 4); foreach (var t in new[] { of }) t.VerticalAlignment = VerticalAlignment.Center;
        first = T.Btn("First page", () => At(0), "Quiet"); back = T.Btn("Back", () => Turn(-1), "Quiet"); next = T.Btn("Next", () => Turn(1), "Quiet"); var twoC = T.Check("Two pages", two, b => { two = b; Desk.Set("two", b); At(P); }); twoC.VerticalAlignment = VerticalAlignment.Center; var pg = T.Text("Page", 15.5, T.AshB); pg.VerticalAlignment = VerticalAlignment.Center;
        bar = new QFrame { Fill = T.B(T.C("#17100C"), .88), Line = T.LineB, Cut = 7, Padding = new(10, 4, 14, 4), Margin = new(0, 4, 0, 14), HorizontalAlignment = HorizontalAlignment.Center, Child = T.Row(8, first, back, pg, num, of, next, twoC, T.Btn("Edit this page", () => { int p = P; sh.View("write"); s.Go(p, 0); }, "Quiet")) };
        RowDefinitions.Add(new()); RowDefinitions.Add(new() { Height = GridLength.Auto }); RowDefinitions.Add(new() { Height = GridLength.Auto }); Children.Add(pool.At(0, 0, 1, 3)); Children.Add(sparks.At(0, 0, 1, 3)); Children.Add(table); Children.Add(note.At(1)); Children.Add(bar.At(2)); table.SizeChanged += (_, _) => Paint(); Ink.Arrived += () => { if (IsVisible) Paint(); };
        table.MouseLeftButtonDown += (_, e) => { table.Focus(); Turn(e.GetPosition(table).X < table.ActualWidth / 2 ? -1 : 1); }; table.KeyDown += (_, e) => { if (e.Key is Key.Right or Key.PageDown or Key.Space or Key.Down) { Turn(1); e.Handled = true; } else if (e.Key is Key.Left or Key.PageUp or Key.Up or Key.Back) { Turn(-1); e.Handled = true; } else if (e.Key == Key.Home) { At(0); e.Handled = true; } else if (e.Key == Key.End) { At(s.St.Pages.Length - 1); e.Handled = true; } }; MouseWheel += (_, e) => { long n = Environment.TickCount64; if (n - wheelAt < 200) return; wheelAt = n; Turn(e.Delta < 0 ? 1 : -1); };
    }
    public void Wake() { pool.Burn(); sparks.Strew(); }
    public void Quiet(bool on) { bar.Visibility = on ? Visibility.Collapsed : Visibility.Visible; }
    public void Enter(int p) { near.Clear(); At(p); Dispatcher.BeginInvoke(DispatcherPriority.Input, () => table.Focus()); }
    int Step => two ? 2 : 1;
    async Task<PageV[]> Pages(int p) { var key = s.St.Id + s.St.Changed + Engine.Font; if (key != nearKey) { near.Clear(); nearKey = key; } int n = Math.Min(Step, s.St.Pages.Length - p); var got = Enumerable.Range(p, Math.Max(0, n)); if (got.All(near.ContainsKey)) return got.Select(i => near[i]).ToArray(); var r = PageV.Read(await Engine.Call("read", new() { ["id"] = s.St.Id, ["page"] = p, ["count"] = n })); await Ink.Know(r); foreach (var x in r) near[x.N] = x; return r; }
    public void At(int p) { if (s.St == null) return; p = Math.Clamp(p, 0, s.St.Pages.Length - 1); if (two) p -= p % 2; want = p; s.Run(async () => { if (want != p) return; v = await Pages(p); P = p; Desk.SetPage(s.St.Id, p); Paint(); Ahead(); }); }
    void Ahead() => s.Run(async () => { if (P + Step < s.St.Pages.Length) await Pages(P + Step); if (P - Step >= 0) await Pages(P - Step); });
    int Scale() => (int)Math.Max(1, Math.Floor(Math.Min((table.ActualWidth - 60) * T.Dpi / (146 * Step), (table.ActualHeight - 24) * T.Dpi / 180)));
    Image Make(PageV p, int S, bool isFirst, bool last) { var i = new Image { SnapsToDevicePixels = true }; RenderOptions.SetBitmapScalingMode(i, BitmapScalingMode.NearestNeighbor); int n = s.St.Pages.Length; var b = Ink.Page(null, p, S, 96 * T.Dpi, new() { Of = n, Prev = p != null && isFirst && p.N > 0, Next = p != null && last && p.N + 1 < n }); i.Source = b; i.Width = b.PixelWidth / T.Dpi; i.Height = b.PixelHeight / T.Dpi; return i; }
    Image[] Set(PageV[] x, int S) => Enumerable.Range(0, Step).Select(i => i < x.Length ? Make(x[i], S, i == 0, i == Step - 1 || i == x.Length - 1) : null).ToArray();
    (double x, double y, double w, double h) Spot(int S) { double w = 146 * S / T.Dpi, h = 180 * S / T.Dpi; return (Math.Round((table.ActualWidth - w * Step) / 2 * T.Dpi) / T.Dpi, Math.Round((table.ActualHeight - h) / 2 * T.Dpi) / T.Dpi, w, h); }
    void Put(UIElement e, double x, double y, int z = 0) { Canvas.SetLeft(e, x); Canvas.SetTop(e, y); Panel.SetZIndex(e, z); table.Children.Add(e); }
    void Paint()
    {
        if (s.St == null || table.ActualWidth < 60 || turning) return; int S = Scale(); var (x, y, w, h) = Spot(S); table.Children.Clear(); var im = Set(v, S); Shadow(x, y, w, h, im.Count(i => i != null)); for (int i = 0; i < im.Length; i++) if (im[i] != null) Put(im[i], x + i * w, y); Chrome(); if (Ink.Missing) Ink.Fetch();
    }
    void Shadow(double x, double y, double w, double h, int n) { for (int i = 6; i >= 1; i--) Put(new Rectangle { Width = w * n + 4 * i, Height = h + 2 * i, RadiusX = 8, RadiusY = 8, Fill = T.B(Colors.Black, .11), IsHitTestVisible = false }, x - 2 * i, y + 3 * i, -5); }
    void Chrome() { int n = s.St.Pages.Length; of.Text = "of " + n; if (!num.IsKeyboardFocused) num.Text = (P + 1).ToString(); first.IsEnabled = back.IsEnabled = P > 0; next.IsEnabled = P + Step < n; var cut = v.Where(p => p.Hidden > 0).ToList(); note.Text = string.Join(" ", cut.Select(p => $"Page {p.N + 1}: the last {(p.Hidden == 1 ? "line is" : p.Hidden + " lines are")} cut off for readers.")); note.Visibility = cut.Count > 0 ? Visibility.Visible : Visibility.Collapsed; }
    public void Turn(int d)
    {
        if (s.St == null) return; int p = (turning ? want : P) + d * Step; if (p < 0) p = 0; if (p >= s.St.Pages.Length || p == P && !turning) return; want = p; if (turning) return;
        s.Run(async () => { int to = want; if (to == P) return; var n = await Pages(to); if (Light.Still || Math.Abs(to - P) > Step) { v = n; P = to; Paint(); } else await Flip(n, to > P ? 1 : -1, to); Desk.SetPage(s.St.Id, P); if (want != P && want >= 0 && want < s.St.Pages.Length) { int w = want; At(w); } else Ahead(); });
    }
    /// <summary>The old leaf narrows to the fold and the new one opens from it, with the shade that travels along a real page.</summary>
    async Task Flip(PageV[] n, int d, int to)
    {
        turning = true; var done = new TaskCompletionSource(); try
        {
            int S = Scale(); var (x, y, w, h) = Spot(S); var old = Set(v, S); var nu = Set(n, S); if (Ink.Missing) Ink.Fetch(); table.Children.Clear(); Shadow(x, y, w, h, Math.Max(old.Count(i => i != null), nu.Count(i => i != null))); int a = Step - 1; // a: the leaf on the right of the fold
            Image liftOff, comeIn; double fold = two ? x + w : x; if (two) { var under = d > 0 ? nu[1] : old[1]; var stay = d > 0 ? old[0] : nu[0]; if (under != null) Put(under, x + w, y, 0); if (stay != null) Put(stay, x, y, 0); liftOff = d > 0 ? old[1] : old[0]; comeIn = d > 0 ? nu[0] : nu[1]; } else { Put(d > 0 ? nu[0] : old[0], x, y, 0); liftOff = d > 0 ? old[0] : null; comeIn = d > 0 ? null : nu[0]; }
            const int half = 165; void leaf(Image im, bool right, double from, double tov, int delay, Action end)
            {
                if (im == null) { var t0 = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(delay + half) }; t0.Tick += (_, _) => { t0.Stop(); end?.Invoke(); }; t0.Start(); return; }
                var g = new Grid { Width = w, Height = h, RenderTransformOrigin = new(right ? 0 : 1, .5) }; g.Children.Add(im); var sh2 = new Rectangle { Fill = right ? shadeR : shadeL, Opacity = from == 1 ? 0 : 1, IsHitTestVisible = false }; g.Children.Add(sh2); var sc = new ScaleTransform(from, 1); var sk = new SkewTransform(0, 0); var tg = new TransformGroup { Children = { sk, sc } }; g.RenderTransform = tg; Put(g, right ? fold : fold - w, y, 3);
                if (from == 0) g.Visibility = Visibility.Hidden; var e = from == 1 ? (IEasingFunction)new SineEase { EasingMode = EasingMode.EaseIn } : new SineEase { EasingMode = EasingMode.EaseOut }; var an = new DoubleAnimation(from, tov, TimeSpan.FromMilliseconds(half)) { BeginTime = TimeSpan.FromMilliseconds(delay), EasingFunction = e }; an.CurrentStateInvalidated += (_, _) => g.Visibility = Visibility.Visible; an.Completed += (_, _) => { if (tov == 0) g.Visibility = Visibility.Hidden; end?.Invoke(); }; sc.BeginAnimation(ScaleTransform.ScaleXProperty, an);
                sk.BeginAnimation(SkewTransform.AngleYProperty, new DoubleAnimation(from == 1 ? 0 : right ? -7 : 7, from == 1 ? right ? -7 : 7 : 0, TimeSpan.FromMilliseconds(half)) { BeginTime = TimeSpan.FromMilliseconds(delay), EasingFunction = e }); sh2.BeginAnimation(OpacityProperty, new DoubleAnimation(from == 1 ? 0 : 1, from == 1 ? 1 : 0, TimeSpan.FromMilliseconds(half)) { BeginTime = TimeSpan.FromMilliseconds(delay) });
            }
            if (two) { leaf(liftOff, d > 0, 1, 0, 0, null); leaf(comeIn, d < 0, 0, 1, half, () => done.TrySetResult()); } else if (d > 0) leaf(liftOff, true, 1, 0, 0, () => done.TrySetResult()); else leaf(comeIn, true, 0, 1, 0, () => done.TrySetResult()); _ = a;
            await Task.WhenAny(done.Task, Task.Delay(1500));
        }
        finally { turning = false; v = n; P = to; Paint(); }
    }
    static readonly Brush shadeR = new LinearGradientBrush(Color.FromArgb(150, 20, 8, 2), Color.FromArgb(40, 20, 8, 2), 0), shadeL = new LinearGradientBrush(Color.FromArgb(40, 20, 8, 2), Color.FromArgb(150, 20, 8, 2), 0);
}

/// <summary>The same book as ordinary flowing text on a sheet of vellum.</summary>
sealed class DocView : Grid
{
    readonly Shell sh; readonly Session s; readonly RichTextBox box; string shown; bool marks = Desk.B("marks", true); readonly Light.Pool pool = new(.5, .3, .9, .7); static readonly double[] sizes = { 16, 19, 23 };
    public DocView(Shell x)
    {
        sh = x; s = x.S; Background = new ImageBrush(T.Img("desk.jpg")) { Stretch = Stretch.UniformToFill }; box = new() { IsReadOnly = true, IsReadOnlyCaretVisible = false, Background = null, BorderThickness = new(0), IsDocumentEnabled = true, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, FontFamily = T.Body, Foreground = T.B(T.C("#2A2017")), SelectionBrush = T.B(T.C("#B4632A")), Margin = new(24, 34, 14, 34), FocusVisualStyle = null };
        var paper = new Grid { MaxWidth = 860, Margin = new(20, 4, 20, 18) }; paper.Children.Add(new Rectangle { Fill = new ImageBrush(T.Img("paper.jpg")) { Stretch = Stretch.Fill }, Stroke = T.B(T.C("#1A0F07"), .6) }); paper.Children.Add(box); int z = (int)Desk.N("docsize", 1); var size = T.Pick(new[] { "Small", "Medium", "Large" }, z, i => { Desk.Set("docsize", i); if (box.Document != null) box.Document.FontSize = sizes[i]; }); var lab = T.Text("Text size", 15.5, T.AshB); lab.VerticalAlignment = VerticalAlignment.Center; var mk = T.Check("Page numbers", marks, b => { marks = b; Desk.Set("marks", b); shown = null; Show(); }); mk.VerticalAlignment = VerticalAlignment.Center;
        var bar = new QFrame { Fill = T.B(T.C("#17100C"), .88), Line = T.LineB, Cut = 7, Padding = new(14, 4, 10, 4), Margin = new(0, 12, 0, 8), HorizontalAlignment = HorizontalAlignment.Center, Child = T.Row(10, mk, lab, size, T.Btn("Save as text file", () => sh.SaveText(s.St.Id), "Quiet"), T.Btn("Print or save as PDF", Print, "Quiet"), T.Btn("Show file in folder", () => sh.Reveal(s.St.Id), "Quiet")) }; RowDefinitions.Add(new() { Height = GridLength.Auto }); RowDefinitions.Add(new()); Children.Add(pool.At(0, 0, 1, 2)); Children.Add(bar); Children.Add(paper.At(1));
    }
    public void Wake() => pool.Burn();
    static Brush Pen(int c) { double r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255; while (.3 * r + .59 * g + .11 * b > 112) { r *= .85; g *= .85; b *= .85; } return T.B(Color.FromRgb((byte)r, (byte)g, (byte)b)); }
    static void Styled(string t, Dictionary<char, char> st, InlineCollection to)
    {
        var b = new StringBuilder(); bool bs = false, isl = false; void flush() { if (b.Length == 0) return; var r = new Run(b.ToString()); if (st.TryGetValue('c', out var c) && c != '0') r.Foreground = Pen(Ink.Cols[Convert.ToInt32(c.ToString(), 16)]); if (bs || st.ContainsKey('l')) r.FontWeight = FontWeights.Bold; if (isl || st.ContainsKey('o')) r.FontStyle = FontStyles.Italic; if (st.ContainsKey('n')) r.TextDecorations = TextDecorations.Underline; else if (st.ContainsKey('m')) r.TextDecorations = TextDecorations.Strikethrough; to.Add(r); b.Clear(); }
        void look(bool x, bool y) { if (x == bs && y == isl) return; flush(); bs = x; isl = y; }
        for (int i = 0; i < t.Length; i++) { if (char.IsHighSurrogate(t[i]) && i + 1 < t.Length && Letters.Plain(char.ConvertToUtf32(t[i], t[i + 1])) is { } q) { look(q.b, q.i); b.Append(q.s); i++; continue; } if (!char.IsWhiteSpace(t[i])) look(false, false); if (t[i] == '§' && i + 1 < t.Length) { flush(); char k = char.ToLowerInvariant(t[++i]); if (Uri.IsHexDigit(k)) { st.Clear(); st['c'] = k; } else if (k == 'r') st.Clear(); else st[k] = '1'; } else if (t[i] == '\n') { flush(); to.Add(new LineBreak()); } else b.Append(t[i]); } flush();
    }
    FlowDocument Build(JsonElement r, bool print)
    {
        var d = new FlowDocument { FontFamily = T.Body, FontSize = print ? 14.5 : sizes[Math.Clamp((int)Desk.N("docsize", 1), 0, 2)], Foreground = print ? Brushes.Black : T.B(T.C("#2A2017")), PagePadding = print ? new(72) : new(46, 14, 46, 30), TextAlignment = TextAlignment.Left, LineHeight = double.NaN, IsOptimalParagraphEnabled = true };
        d.Blocks.Add(new Paragraph(new Run(new Entry { Id = s.St.Id, Title = s.St.Title }.Name)) { FontFamily = T.Title, FontWeight = FontWeights.Bold, FontSize = print ? 30 : 40, Margin = new(0, 0, 0, 2), LineHeight = print ? 32 : 42 }); var by = string.Join(", ", new[] { Entry.Clean(s.St.Author) is { Length: > 0 } a ? "By " + a : "", s.St.Tags.GetValueOrDefault("In-game date", "") }.Where(q => q != "")); if (by != "") d.Blocks.Add(new Paragraph(new Run(by)) { Foreground = T.B(T.C("#6A4B2C")), Margin = new(0, 0, 0, 24) });
        Paragraph p = null; var st = new Dictionary<char, char>(); int i = 0; foreach (var g in r.A("pages")) { int n = i++; if (!g.B("cont") || p == null) { p = new Paragraph { Margin = new(0, 0, 0, 20) }; st.Clear(); d.Blocks.Add(p); } else p.Inlines.Add(new Run(g.S("joint"))); if (marks && !print) { var h = new Hyperlink(new Run((n + 1).ToString())) { FontSize = 13, Foreground = T.B(T.C("#8A5A2E")), TextDecorations = null, BaselineAlignment = BaselineAlignment.Superscript, ToolTip = $"Edit page {n + 1}", Cursor = Cursors.Hand }; h.Click += (_, _) => { sh.View("write"); s.Go(n, 0); }; p.Inlines.Add(h); p.Inlines.Add(new Run(" ")); } Styled(g.S("text"), st, p.Inlines); } return d;
    }
    public async void Show() { if (s.St == null) return; var k = s.St.Id + s.St.Changed + marks; if (k == shown) return; bool same = shown != null && shown.StartsWith(s.St.Id); double at = box.VerticalOffset; try { var r = await Engine.Call("document", new() { ["id"] = s.St.Id }); shown = k; box.Document = Build(r, false); if (same) box.ScrollToVerticalOffset(at); else box.ScrollToHome(); } catch (ApiError e) { sh.Toast(e.Message); } }
    async void Print() { try { var r = await Engine.Call("document", new() { ["id"] = s.St.Id }); var pd = new PrintDialog(); if (pd.ShowDialog() != true) return; var d = Build(r, true); d.PageWidth = pd.PrintableAreaWidth; d.PageHeight = pd.PrintableAreaHeight; d.ColumnWidth = double.PositiveInfinity; pd.PrintDocument(((IDocumentPaginatorSource)d).DocumentPaginator, s.St.Title); } catch (ApiError e) { sh.Toast(e.Message); } catch (Exception e) { Program.Log(e); sh.Toast("Printing didn't work. " + e.Message); } }
}

/// <summary>The mathematical alphabets used for lettering in the game, as the ordinary letters they stand for.</summary>
static class Letters
{
    // Thirteen alphabets of 52 letters each, in the order Unicode keeps them.
    static readonly (bool b, bool i)[] styles = { (true, false), (false, true), (true, true), (false, true), (true, true), (false, false), (false, false), (true, false), (false, false), (true, false), (false, true), (true, true), (false, false) };
    public static (string s, bool b, bool i)? Plain(int cp)
    {
        if (cp is < 0x1D400 or > 0x1D7FF) return null; var s = char.ConvertFromUtf32(cp).Normalize(NormalizationForm.FormKC); if (cp < 0x1D6A4) { var (b, i) = styles[(cp - 0x1D400) / 52]; return (s, b, i); } return (s, cp >= 0x1D7CE && ((cp - 0x1D7CE) / 10 is 0 or 3), false);
    }
}
