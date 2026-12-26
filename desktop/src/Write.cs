using System.Windows.Controls.Primitives;
namespace Quill;

/// <summary>One page on the desk, drawn at a whole number of screen pixels per game pixel.</summary>
sealed class Leaf : FrameworkElement
{
    WriteableBitmap bmp; readonly DrawingVisual caret = new(); readonly VisualCollection kids; public int N = -1, S = 1; public bool Lit; double w, h;
    public Leaf() { kids = new(this) { caret }; RenderOptions.SetBitmapScalingMode(this, BitmapScalingMode.NearestNeighbor); SnapsToDevicePixels = true; Effect = null; }
    protected override int VisualChildrenCount => kids.Count; protected override Visual GetVisualChild(int i) => kids[i]; protected override Size MeasureOverride(Size a) => new(w, h);
    public void Paint(PageV v, int s, Ink.Look o, double? cx, int line)
    {
        S = s; N = v?.N ?? -1; bmp = Ink.Page(bmp, v, s, 96 * T.Dpi, o); double nw = bmp.PixelWidth / T.Dpi, nh = bmp.PixelHeight / T.Dpi; if (nw != w || nh != h) { w = nw; h = nh; InvalidateMeasure(); } InvalidateVisual();
        using var d = caret.RenderOpen(); if (cx is { } x && line <= 16) { double u = s / T.Dpi; d.DrawRectangle(Brushes.Black, null, new((Ink.TX + x) * u, (Ink.TY + line * 9 - 1) * u, u, 9 * u)); var a = new DoubleAnimationUsingKeyFrames { Duration = TimeSpan.FromMilliseconds(1060), RepeatBehavior = RepeatBehavior.Forever }; a.KeyFrames.Add(new DiscreteDoubleKeyFrame(1, KeyTime.FromPercent(0))); a.KeyFrames.Add(new DiscreteDoubleKeyFrame(0, KeyTime.FromPercent(.5))); Timeline.SetDesiredFrameRate(a, 8); if (mask == null) caret.OpacityMask = mask = new SolidColorBrush(Colors.Black); mask.BeginAnimation(Brush.OpacityProperty, a); }
    }
    // Visuals have no animatable opacity of their own, so the caret is masked by a brush that has.
    SolidColorBrush mask;
    protected override void OnRender(DrawingContext d) { if (bmp == null) return; for (int i = 5; i >= 1; i--) d.DrawRoundedRectangle(T.B(Colors.Black, .10), null, new(-i, i * 1.6, w + 2 * i, h + i), 5, 5); d.DrawImage(bmp, new(0, 0, w, h)); if (Lit) { double y = h + 7, c = w / 2; d.DrawRectangle(line, null, new(w * .14, y, w * .72, 1)); d.DrawGeometry(T.EmberB, null, Geometry.Parse(FormattableString.Invariant($"M{c},{y - 4} L{c + 4.5},{y + .5} L{c},{y + 5} L{c - 4.5},{y + .5} Z"))); } }
    static readonly Brush line = new LinearGradientBrush(new GradientStopCollection { new(Color.FromArgb(0, 180, 142, 80), 0), new(T.Brass, .5), new(Color.FromArgb(0, 180, 142, 80), 1) }, 0);
}

/// <summary>The two facing pages, and everything typed or clicked on them.</summary>
sealed class Spread : Grid
{
    readonly Session s; readonly Leaf a = new(), b = new(); readonly StackPanel box; bool drag; (int p, int o) from; int wheel; long wheelAt; string half; public Func<ContextMenu> Menu;
    public Spread(Session x) { s = x; Focusable = true; FocusVisualStyle = null; Background = Brushes.Transparent; box = T.Row(0, a, b); a.Margin = new(3, 0, 3, 0); box.HorizontalAlignment = HorizontalAlignment.Center; box.VerticalAlignment = VerticalAlignment.Center; b.Margin = new(3, 0, 3, 0); a.Cursor = b.Cursor = Cursors.IBeam; Children.Add(box); SizeChanged += (_, _) => Draw(); UseLayoutRounding = true; IsKeyboardFocusedChanged += (_, _) => Draw(); InputMethod.SetIsInputMethodEnabled(this, true); System.Windows.Automation.AutomationProperties.SetName(this, "Book pages"); }
    public int Fit() => (int)Math.Max(1, Math.Floor(Math.Min((ActualWidth - 16) * T.Dpi / 298, (ActualHeight - 18) * T.Dpi / 180)));
    public void Draw()
    {
        if (s.St == null || ActualWidth < 60 || Visibility != Visibility.Visible) return; int S = Fit(); var R = s.Range(); var v = s.St.View;
        for (int i = 0; i < 2; i++)
        {
            var l = i == 0 ? a : b; if (i >= v.Length) { l.Visibility = Visibility.Collapsed; continue; } var p = v[i]; l.Visibility = Visibility.Visible; int sa = 0, sb = 0; if (R is { } r && p.N >= r.a.p && p.N <= r.b.p) { sa = p.N == r.a.p ? r.a.o : 0; sb = p.N == r.b.p ? r.b.o : p.Text.Length + 1; }
            bool here = p.N == s.Cur.p; l.Lit = here; l.Paint(p, S, new() { Of = s.St.Pages.Length, SelA = sa, SelB = sb, Red = true }, here && IsKeyboardFocused ? p.CaretX(s.Cur.o) : null, here ? p.LineOf(s.Cur.o) : 0);
        }
        if (Ink.Missing) Ink.Fetch();
    }
    (int p, int o)? Hit(MouseEventArgs e) { foreach (var l in new[] { a, b }) { var q = e.GetPosition(l); if (l.Visibility != Visibility.Visible || l.N < 0) continue; double u = l.S / T.Dpi; if (l == a && b.Visibility == Visibility.Visible && q.X > l.ActualWidth + 3) continue; var v = s.V(l.N); if (v == null) continue; return (l.N, v.At((int)Math.Floor((q.Y / u - Ink.TY) / 9), q.X / u - Ink.TX)); } return null; }
    bool OnPage(MouseEventArgs e) => new[] { a, b }.Any(l => l.Visibility == Visibility.Visible && new Rect(0, 0, l.ActualWidth, l.ActualHeight).Contains(e.GetPosition(l)));
    protected override void OnMouseLeftButtonDown(MouseButtonEventArgs e)
    {
        Focus(); if (!OnPage(e) || Hit(e) is not { } p) return; e.Handled = true; if ((Keyboard.Modifiers & ModifierKeys.Shift) != 0) s.Anc ??= s.Cur; else s.Anc = null; s.WantX = null; s.Cur = p; var t = s.Txt(p.p);
        if (e.ClickCount == 2) { int x = p.o, y = p.o; while (x > 0 && !char.IsWhiteSpace(t[x - 1])) x--; while (y < t.Length && !char.IsWhiteSpace(t[y])) y++; s.Anc = (p.p, x); s.Cur = (p.p, y); } else if (e.ClickCount == 3) { var v = s.V(p.p); var l = v.Lines[v.LineOf(p.o)]; s.Anc = (p.p, l.S); s.Cur = (p.p, l.E); } else { drag = true; from = s.Anc ?? p; CaptureMouse(); } s.Redraw();
    }
    protected override void OnMouseRightButtonUp(MouseButtonEventArgs e) { if (!OnPage(e)) return; Focus(); if (s.Range() == null && Hit(e) is { } p) { s.Cur = p; s.Redraw(); } if (Menu?.Invoke() is { } m) { m.PlacementTarget = this; m.IsOpen = true; } }
    protected override void OnMouseMove(MouseEventArgs e) { if (!drag) return; if (Hit(e) is { } p && p != s.Cur) { s.Anc = from; s.Cur = p; s.Redraw(); } }
    protected override void OnMouseLeftButtonUp(MouseButtonEventArgs e) { if (drag) { drag = false; ReleaseMouseCapture(); } }
    protected override void OnMouseWheel(MouseWheelEventArgs e) { if (s.St == null) return; long n = Environment.TickCount64; if (n - wheelAt > 400) wheel = 0; wheelAt = n; wheel += e.Delta; if (Math.Abs(wheel) < 120) return; int d = wheel < 0 ? 1 : -1; wheel = 0; int p = s.Cur.p - s.Cur.p % 2 + 2 * d; if (p >= 0 && p < s.St.Pages.Length) s.Go(p, 0); }
    protected override void OnTextInput(TextCompositionEventArgs e)
    {
        var t = e.Text; if (s.St == null || string.IsNullOrEmpty(t)) return; if (half != null) { t = half + t; half = null; } if (char.IsHighSurrogate(t[^1])) { half = t[^1..]; t = t[..^1]; } t = new string(t.Where(c => c >= ' ' && c != 127).ToArray()); if (t != "") { s.WantX = null; s.Type(t); } e.Handled = true;
    }
    protected override void OnKeyDown(KeyEventArgs e)
    {
        if (s.St == null) return; bool c = (Keyboard.Modifiers & ModifierKeys.Control) != 0, sh = (Keyboard.Modifiers & ModifierKeys.Shift) != 0, alt = (Keyboard.Modifiers & ModifierKeys.Alt) != 0; if (alt) { var a = e.Key == Key.System ? e.SystemKey : e.Key; if (a is Key.Up or Key.Down && !c) { s.Para(a == Key.Up ? "up" : "down"); e.Handled = true; } return; } bool did = true; var k = e.Key; if (k is not (Key.Up or Key.Down)) { if (k is not (Key.LeftShift or Key.RightShift or Key.LeftCtrl or Key.RightCtrl)) s.WantX = null; }
        switch (k)
        {
            case Key.Left: s.Side(-1, sh, c); break; case Key.Right: s.Side(1, sh, c); break; case Key.Up: s.Row(-1, sh); break; case Key.Down: s.Row(1, sh); break; case Key.Home: s.Edge(false, c, sh); break; case Key.End: s.Edge(true, c, sh); break;
            case Key.PageUp: s.Go(s.Cur.p - 1, 0); break; case Key.PageDown: s.Go(s.Cur.p + 1, 0); break; case Key.Back: s.Erase(true, c); break; case Key.Delete: s.Erase(false, c); break;
            case Key.Enter: if (c) s.Op("split", new() { ["offset"] = s.Cur.o }); else s.Type("\n"); break; case Key.Tab: did = false; break;
            default:
                if (!c) { did = false; break; }
                switch (k) { case Key.Z: s.Op(sh ? "redo" : "undo"); break; case Key.Y: s.Op("redo"); break; case Key.A: s.All(); break; case Key.B: s.Style("l"); break; case Key.I: s.Style("o"); break; case Key.U: s.Style("n"); break; case Key.C: Copy(false); break; case Key.X: Copy(true); break; case Key.V: Paste(); break; case Key.S: s.Say("Your book saves by itself"); break; default: did = false; break; } break;
        }
        if (did) e.Handled = true;
    }
    public void Copy(bool cut) => s.Run(async () => { var t = await s.Picked(); if (t == "") return; if (await T.Copy(t)) { if (cut) s.Type(""); } else s.Say("Another program is holding the clipboard. Try again."); });
    public void Paste() { string t = null; try { t = Clipboard.GetText(); } catch { } if (string.IsNullOrEmpty(t)) return; int n = s.St.Pages.Length; s.Type(t.Replace("\r\n", "\n").Replace('\r', '\n')); s.Run(() => { int k = s.St.Pages.Length - n; if (k > 0) s.Say($"Pasted, adding {T.N(k, "page")}"); return Task.CompletedTask; }); }
}

/// <summary>Every page of the book as a row of small leaves. Drag one to move it.</summary>
sealed class Ribbon : FrameworkElement
{
    readonly Session s; public ScrollViewer Host; const double W = 34, H = 50; int over = -1, held = -1, drop = -1; Point down; HashSet<int> marks = new(); string seen = ""; readonly ToolTip tip = new();
    public Ribbon(Session x) { s = x; Height = H + 10; HorizontalAlignment = HorizontalAlignment.Left; Cursor = Cursors.Hand; tip.PlacementTarget = this; tip.Placement = PlacementMode.Top; }
    public void Update() { if (s.St == null) return; var k = s.St.Id + s.Cur.p + string.Join(",", s.St.Pages) + s.St.Suggestions.Length; if (k == seen) return; seen = k; marks = s.St.Suggestions.Select(g => g.Page).ToHashSet(); Width = s.St.Pages.Length * W + 8; InvalidateVisual(); if (Host != null) { double x = s.Cur.p * W; if (x < Host.HorizontalOffset + W) Host.ScrollToHorizontalOffset(Math.Max(0, x - W)); else if (x + W * 2 > Host.HorizontalOffset + Host.ViewportWidth) Host.ScrollToHorizontalOffset(x + W * 2 - Host.ViewportWidth); } }
    static readonly Brush leaf = new LinearGradientBrush(T.C("#EADBB8"), T.C("#C9B283"), 70), bad = T.B(T.C("#E39A86")), ink = T.B(T.C("#5B4C36"), .75), wax = T.B(T.C("#A8331F"));
    protected override void OnRender(DrawingContext d)
    {
        d.DrawRectangle(Brushes.Transparent, null, new(0, 0, ActualWidth, ActualHeight)); if (s.St == null) return; var P = s.St.Pages; double from = Host?.HorizontalOffset ?? 0, to = from + (Host?.ViewportWidth ?? 3000) + 200; if (to < from + 400) to = from + 4000; from -= 200;
        for (int i = 0; i < P.Length; i++)
        {
            double x = 4 + i * W; if (x + W < from || x > to) continue; bool cur = i == s.Cur.p; double y = cur ? 1 : i == over ? 3 : 6; if (i == held && drop >= 0) d.PushOpacity(.35); var r = new Rect(x + 3, y, W - 6, 34); d.DrawRectangle(T.B(Colors.Black, .4), null, new(r.X + 1.5, r.Y + 2, r.Width, r.Height)); d.DrawRectangle((P[i].flags & 4) != 0 ? bad : leaf, null, r); for (int l = 0; l < Math.Min(14, P[i].lines); l++) d.DrawRectangle(ink, null, new(r.X + 4, r.Y + 4 + l * 2, l % 5 == 4 ? r.Width - 13 : r.Width - 8, .9));
            if ((P[i].flags & 1) != 0) d.DrawEllipse(wax, new Pen(T.B(T.C("#5A140C")), 1), new(r.Right - 5, r.Bottom - 5), 4, 4); if ((P[i].flags & 2) != 0) d.DrawRectangle(T.BrassB, null, new(x - 3, r.Y + 16, 7, 2.5)); if (marks.Contains(i)) d.DrawGeometry(T.B(T.Steel), null, Geometry.Parse(FormattableString.Invariant($"M{r.Right - 9},{r.Y} L{r.Right - 3},{r.Y} L{r.Right - 3},{r.Y + 13} L{r.Right - 6},{r.Y + 9} L{r.Right - 9},{r.Y + 13} Z")));
            if (cur) d.DrawRectangle(null, new Pen(T.EmberB, 1.6), r); var t = new FormattedText((i + 1).ToString(), System.Globalization.CultureInfo.InvariantCulture, FlowDirection.LeftToRight, new Typeface(T.Body, FontStyles.Normal, cur ? FontWeights.Bold : FontWeights.Normal, FontStretches.Normal), 13, cur ? T.TallowB : T.AshB, T.Dpi); d.DrawText(t, new(r.X + r.Width / 2 - t.Width / 2, 42)); if (i == held && drop >= 0) d.Pop();
        }
        if (drop >= 0) d.DrawRectangle(T.EmberB, null, new(4 + drop * W - 1.5, 2, 3, 42));
    }
    int At(Point p) => s.St == null ? -1 : (int)Math.Floor((p.X - 4) / W) is var i && i >= 0 && i < s.St.Pages.Length ? i : -1;
    protected override void OnMouseDown(MouseButtonEventArgs e) { if (e.ChangedButton != MouseButton.Left) return; held = At(down = e.GetPosition(this)); drop = -1; CaptureMouse(); }
    protected override void OnMouseMove(MouseEventArgs e)
    {
        var p = e.GetPosition(this); if (IsMouseCaptured && held >= 0 && Math.Abs(p.X - down.X) > 7) { tip.IsOpen = false; int n = Math.Clamp((int)Math.Round((p.X - 4) / W), 0, s.St.Pages.Length); if (n != drop) { drop = n; InvalidateVisual(); } return; }
        int i = At(p); if (i == over) return; over = i; InvalidateVisual(); if (i < 0) { tip.IsOpen = false; return; } var (l, _, f) = s.St.Pages[i]; tip.Content = $"Page {i + 1}: {T.N(l, "line")}{((f & 1) != 0 ? ", locked" : "")}{((f & 2) != 0 ? ", linked to the page before" : "")}{((f & 4) != 0 ? ", runs over" : "")}. Drag to move."; tip.IsOpen = false; tip.HorizontalOffset = 0; tip.PlacementRectangle = new(4 + i * W, 0, W, H); tip.IsOpen = true;
    }
    protected override void OnMouseUp(MouseButtonEventArgs e) { if (!IsMouseCaptured) return; ReleaseMouseCapture(); int h = held, t = drop; held = drop = -1; InvalidateVisual(); if (h < 0) return; if (t < 0) { s.Go(h, 0); return; } if (t > h) t--; if (t != h) s.Op("move", new() { ["page"] = h, ["to"] = t }); }
    protected override void OnMouseLeave(MouseEventArgs e) { over = -1; tip.IsOpen = false; InvalidateVisual(); }
}

sealed class WriteView : Grid
{
    readonly Shell sh; readonly Session s; public readonly Spread Pages; readonly Ribbon ribbon; readonly TextBlock stat = T.Text("", 15, T.AshB); readonly Button undo, redo, link, lockb, push; readonly StackPanel flow; readonly ComboBox over; public readonly Sides Side; readonly QFrame tools, sidebox; readonly Border acts; readonly Grid foot; readonly Light.Pool pool; readonly Light.Sparks sparks = new(12); bool quiet, setting; public bool Focused => quiet;
    public WriteView(Shell x)
    {
        sh = x; s = x.S; Background = new ImageBrush(T.Img("desk.jpg")) { Stretch = Stretch.UniformToFill }; pool = new(.42, .4, .8, .74); Pages = new(s) { Margin = new(6, 4, 6, 0), Menu = Popup }; ribbon = new(s); Side = new(sh);
        undo = T.Icon(T.Undo, () => Then(() => s.Op("undo")), "Undo (Ctrl+Z)"); redo = T.Icon(T.Redo, () => Then(() => s.Op("redo")), "Redo (Ctrl+Y)");
        Button f(string t, string code, string tip, Action<TextBlock> l) { var k = T.Text(t, 17); l(k); var b = T.Btn(k, () => Then(() => s.Style(code)), "Quiet", tip); b.MinWidth = 32; b.Padding = new(6, 4, 6, 5); return b; }
        var cols = new UniformGrid { Rows = 2, Columns = 8, VerticalAlignment = VerticalAlignment.Center, Margin = new(6, 0, 6, 0) }; for (int i = 0; i < 16; i++) { int n = i; var c = Ink.Cols[i]; var b = T.Btn("", () => Then(() => s.Style(n.ToString("x"))), "Quiet", Ink.ColNames[i]); b.Padding = default; b.Width = 21; b.Height = 17; b.Content = new Rectangle { Width = 15, Height = 11, Fill = T.B(Color.FromRgb((byte)(c >> 16), (byte)(c >> 8), (byte)c)), Stroke = T.B(T.Tallow, .3) }; System.Windows.Automation.AutomationProperties.SetName(b, Ink.ColNames[i]); cols.Children.Add(b); }
        flow = T.Choice(new[] { ("AUTO", "Automatic", "Text moves between pages as you type"), ("BUTTON", "On button", "Pages can run over until you press Push extra text"), ("VANILLA", "Off", "Text that doesn't fit is refused, like the normal game") }, "AUTO", v => Then(() => s.Op("settings", new() { ["mode"] = v }, true))); over = T.Pick(new[] { "gets a new page", "goes on the next page" }, 0, i => { if (!setting) Then(() => s.Op("settings", new() { ["overflow"] = i == 0 ? "NEW_PAGE" : "NEXT_PAGE" }, true)); }); over.VerticalAlignment = VerticalAlignment.Center;
        FrameworkElement gap() => new Rectangle { Width = 1, Fill = T.LineB, Margin = new(7, 6, 7, 6) }; TextBlock lab(string t) => T.Text(t, 15, T.AshB).With(b => { b.VerticalAlignment = VerticalAlignment.Center; b.Margin = new(4, 0, 4, 1); });
        Button more = null; more = T.Btn("Whole book", () => { var m = Whole(); m.PlacementTarget = more; m.Placement = PlacementMode.Bottom; m.IsOpen = true; }, "Quiet", "Tidy, repair, copy or take a picture");
        Button para = null; para = T.Btn("Paragraph", () => { var m = Paragraph(); m.PlacementTarget = para; m.Placement = PlacementMode.Bottom; m.IsOpen = true; }, "Quiet", "Move, join, split or restyle the paragraph the cursor is in"); var photo = T.Btn("Photo", () => PhotoArt.Choose(sh), "Quiet", "Turn a photo into a page the game can show");
        var bar = new WrapPanel { VerticalAlignment = VerticalAlignment.Center }; foreach (var e in new FrameworkElement[] { undo, redo, gap(), f("B", "l", "Bold (Ctrl+B)", t => t.FontWeight = FontWeights.Bold), f("I", "o", "Italic (Ctrl+I)", t => t.FontStyle = FontStyles.Italic), f("U", "n", "Underline (Ctrl+U)", t => t.TextDecorations = TextDecorations.Underline), f("S", "m", "Strikethrough", t => t.TextDecorations = TextDecorations.Strikethrough), cols, T.Btn("Clear style", () => Then(() => s.Style("r")), "Quiet"), gap(), para, photo, gap(), more, gap(), lab("Flow"), flow, gap(), lab("Extra text"), over }) bar.Children.Add(e);
        tools = new QFrame { Fill = T.B(T.C("#17100C"), .88), Line = T.LineB, Cut = 7, Padding = new(8, 3, 8, 3), Margin = new(16, 10, 10, 4), Child = bar };
        link = T.Btn("Link to last page", () => Then(() => s.Op("link")), "Quiet", "Join this page to the one before, so text flows across"); lockb = T.Btn("Lock page", () => Then(() => s.Op("lock", new() { ["locked"] = (s.St.Pages[s.Cur.p].flags & 1) == 0 })), "Quiet", "A locked page keeps its text and its place"); push = T.Btn("Push extra text", () => Then(() => s.Op("push", new() { ["offset"] = s.Cur.o })), "Quiet", "Move what runs over onto the next page");
        var row = new WrapPanel { HorizontalAlignment = HorizontalAlignment.Center }; foreach (var b in new[] { T.Btn("Insert before", () => Then(() => s.Op("insert", new() { ["count"] = 1 })), "Quiet", "Insert a page before this one"), T.Btn("Insert after", () => Then(() => s.Op("insert", new() { ["page"] = s.Cur.p + 1, ["count"] = 1 })), "Quiet", "Insert a page after this one"), T.Btn("Insert several", Several, "Quiet"), T.Btn("Break page here", () => Then(() => s.Op("split", new() { ["offset"] = s.Cur.o })), "Quiet", "Everything after the cursor starts a new page (Ctrl+Enter)"), link, lockb, push, T.Btn("Delete page", () => Then(() => s.Op("remove", new() { ["count"] = 1 }, say: "Page deleted. Ctrl+Z brings it back.")), "Quiet") }) { b.FontSize = 15; row.Children.Add(b); }
        stat.HorizontalAlignment = HorizontalAlignment.Center; stat.Margin = new(10, 0, 10, 5); acts = new Border { Child = T.Col(0, row.With(r => r.Margin = new(0, 2, 0, 1)), stat) };
        var strip = new ScrollViewer { Content = ribbon, HorizontalScrollBarVisibility = ScrollBarVisibility.Auto, VerticalScrollBarVisibility = ScrollBarVisibility.Disabled, Focusable = false, Padding = new(10, 5, 10, 0) }; ribbon.Host = strip; strip.ScrollChanged += (_, _) => ribbon.InvalidateVisual(); strip.PreviewMouseWheel += (_, e) => { strip.ScrollToHorizontalOffset(strip.HorizontalOffset - e.Delta); e.Handled = true; }; foot = new Grid { Background = T.B(T.C("#120C09"), .86) }; foot.Children.Add(strip); foot.Children.Add(new Rectangle { Height = 1, Fill = T.LineB, VerticalAlignment = VerticalAlignment.Top });
        var prev = T.Icon(T.Left, () => Then(() => s.Turn(-1)), "Earlier pages", 17); var next = T.Icon(T.Right, () => Then(() => s.Turn(1)), "Later pages. At the end, this adds one.", 17); prev.VerticalAlignment = next.VerticalAlignment = VerticalAlignment.Center; prev.Padding = next.Padding = new(9, 26, 9, 26);
        var stage = T.Grid_("*", "a,*,a", prev, Pages.At(0, 1), next.At(0, 2)); sidebox = new QFrame { Fill = T.B(T.C("#17100C"), .9), Line = T.LineB, Cut = 9, Margin = new(0, 10, 16, 10), Width = 332, Child = Side };
        RowDefinitions.Add(new() { Height = GridLength.Auto }); RowDefinitions.Add(new()); RowDefinitions.Add(new() { Height = GridLength.Auto }); RowDefinitions.Add(new() { Height = GridLength.Auto }); ColumnDefinitions.Add(new()); ColumnDefinitions.Add(new() { Width = GridLength.Auto });
        Children.Add(pool.At(0, 0, 2, 4)); Children.Add(sparks.At(0, 0, 2, 4)); Children.Add(tools); Children.Add(stage.At(1)); Children.Add(acts.At(2)); Children.Add(foot.At(3, 0, 2)); Children.Add(sidebox.At(0, 1, 1, 3)); ShowSide(Desk.B("side", true));
        s.Changed += () => { if (IsVisible) Show(); }; Ink.Arrived += () => { if (IsVisible) { Pages.Draw(); } };
    }
    public void Wake() { pool.Burn(); sparks.Strew(); }
    void Then(Action f) { if (s.St == null) return; f(); Pages.Focus(); }
    public void ShowSide(bool on) { sidebox.Visibility = on && !quiet ? Visibility.Visible : Visibility.Collapsed; if (!quiet && !tight) Desk.Set("side", on); }
    bool tight;
    /// <summary>In a small window the side panel steps aside until it is asked for, so the pages stay large.</summary>
    public void Tight(bool on) { if (on == tight) return; tight = on; if (!quiet) sidebox.Visibility = !on && Desk.B("side", true) ? Visibility.Visible : Visibility.Collapsed; }
    public bool SideOn => sidebox.Visibility == Visibility.Visible;
    /// <summary>Only the book, the desk and the candlelight.</summary>
    public void Quiet(bool on) { quiet = on; tools.Visibility = acts.Visibility = foot.Visibility = on ? Visibility.Collapsed : Visibility.Visible; sidebox.Visibility = !on && !tight && Desk.B("side", true) ? Visibility.Visible : Visibility.Collapsed; Pages.Margin = on ? new(20) : new(6, 4, 6, 0); Pages.Focus(); }
    public void Show()
    {
        if (s.St == null) return; Pages.Draw(); var st = s.St; var p = s.Cur.p < st.Pages.Length ? st.Pages[s.Cur.p] : default; bool bad = (p.flags & 4) != 0; stat.Foreground = bad ? T.WarnB : T.AshB; stat.Text = $"Page {s.Cur.p + 1} of {st.Pages.Length}. Line {Math.Max(1, p.lines)} of 14, {p.chars:N0} of 1,024 characters.{((p.flags & 1) != 0 ? " Locked." : "")}{((p.flags & 2) != 0 ? " Continues from the page before." : "")}{(bad ? " This page runs over." : "")}";
        undo.IsEnabled = st.CanUndo; redo.IsEnabled = st.CanRedo; lockb.Content = (p.flags & 1) != 0 ? "Unlock page" : "Lock page"; link.Content = (p.flags & 2) != 0 ? "Unlink from last page" : "Link to last page"; link.IsEnabled = s.Cur.p > 0; push.IsEnabled = st.Pages.Any(q => (q.flags & 4) != 0); setting = true; T.SetChoice(flow, st.Mode); over.SelectedIndex = st.Overflow == "NEXT_PAGE" ? 1 : 0; setting = false; ribbon.Update(); Side.Refresh();
    }
    void Several() { int n = s.St.Pages.Length; var many = T.Box("2"); var at = T.Box((s.Cur.p + 1).ToString()); sh.Ask("Insert several pages", T.Col(0, T.Field("How many", many), T.Field("Starting at page", at), T.Text("Everything from that page on moves along, unchanged.", 15, T.AshB)), "Insert pages", () => { if (int.TryParse(many.Text, out int c) && int.TryParse(at.Text, out int w)) s.Op("insert", new() { ["page"] = Math.Clamp(w - 1, 0, n), ["count"] = Math.Clamp(c, 1, 100) }); }); }
    static MenuItem It(string t, Action f, string key = "", bool on = true) { var i = new MenuItem { Header = t, InputGestureText = key, IsEnabled = on }; i.Click += (_, _) => f(); return i; }
    ContextMenu Paragraph()
    {
        var m = new ContextMenu(); MenuItem p(string t, string what, string key = "") => It(t, () => { s.Para(what); Pages.Focus(); }, key);
        foreach (var i in new Control[] { p("Move up", "up", "Alt+Up"), p("Move down", "down", "Alt+Down"), p("Join with the one above", "join"), p("Split here", "split"), p("Delete paragraph", "remove"), new Separator(), p("Heading", "heading"), p("Body text", "body"), p("Quote", "quote"), new Separator(), p("Left", "left"), p("Centre", "centre"), p("Right", "right"), p("Indent, on or off", "indent") }) m.Items.Add(i); return m;
    }
    ContextMenu Whole() { var m = new ContextMenu(); foreach (var i in new[] { It("Tidy characters", () => s.Op("tidy")), It("Repair an old book", () => sh.Repair()), It("Copy the whole book", () => sh.CopyBook(s.St.Id)), It("Save this page as a picture", () => sh.Picture()), It("Split into volumes", () => sh.Volumes(), "", s.St.Pages.Length > 100) }) m.Items.Add(i); return m; }
    ContextMenu Popup() { bool sel = s.Range() != null; var m = new ContextMenu(); foreach (var i in new[] { It("Cut", () => Pages.Copy(true), "Ctrl+X", sel), It("Copy", () => Pages.Copy(false), "Ctrl+C", sel), It("Paste", Pages.Paste, "Ctrl+V"), It("Move paragraph up", () => s.Para("up"), "Alt+Up"), It("Move paragraph down", () => s.Para("down"), "Alt+Down"), It("Join with paragraph above", () => s.Para("join")), It("Break page here", () => s.Op("split", new() { ["offset"] = s.Cur.o }), "Ctrl+Enter"), It("Insert a page before", () => s.Op("insert", new() { ["count"] = 1 })), It("Insert a page after", () => s.Op("insert", new() { ["page"] = s.Cur.p + 1, ["count"] = 1 })), It("Copy this page's text", async () => { if (await T.Copy(s.Txt(s.Cur.p))) sh.Toast($"Copied page {s.Cur.p + 1}"); }), It("Delete this page", () => s.Op("remove", new() { ["count"] = 1 }, say: "Page deleted. Ctrl+Z brings it back.")) }) m.Items.Add(i); return m; }
}
