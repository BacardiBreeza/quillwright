using System.Windows.Controls.Primitives; using System.Windows.Markup;
namespace Quill;

/// <summary>A panel with cut corners and a fine metal line, used for everything that is a surface or a button.</summary>
public sealed class QFrame : Decorator
{
    static DependencyProperty P<T>(string n, T d) => DependencyProperty.Register(n, typeof(T), typeof(QFrame), new FrameworkPropertyMetadata(d, FrameworkPropertyMetadataOptions.AffectsRender));
    public static readonly DependencyProperty FillProperty = P<Brush>("Fill", null), LineProperty = P<Brush>("Line", null), CutProperty = P("Cut", 6.0), DoubleProperty = P("Double", false), ThickProperty = P("Thick", 1.0), PaddingProperty = DependencyProperty.Register("Padding", typeof(Thickness), typeof(QFrame), new FrameworkPropertyMetadata(new Thickness(), FrameworkPropertyMetadataOptions.AffectsMeasure));
    public Brush Fill { get => (Brush)GetValue(FillProperty); set => SetValue(FillProperty, value); }
    public Brush Line { get => (Brush)GetValue(LineProperty); set => SetValue(LineProperty, value); }
    public double Cut { get => (double)GetValue(CutProperty); set => SetValue(CutProperty, value); }
    public double Thick { get => (double)GetValue(ThickProperty); set => SetValue(ThickProperty, value); }
    public bool Double { get => (bool)GetValue(DoubleProperty); set => SetValue(DoubleProperty, value); }
    public Thickness Padding { get => (Thickness)GetValue(PaddingProperty); set => SetValue(PaddingProperty, value); }
    protected override Size MeasureOverride(Size a) { var p = Padding; if (Child == null) return new(p.Left + p.Right, p.Top + p.Bottom); Child.Measure(new(Math.Max(0, a.Width - p.Left - p.Right), Math.Max(0, a.Height - p.Top - p.Bottom))); return new(Child.DesiredSize.Width + p.Left + p.Right, Child.DesiredSize.Height + p.Top + p.Bottom); }
    protected override Size ArrangeOverride(Size f) { var p = Padding; Child?.Arrange(new(p.Left, p.Top, Math.Max(0, f.Width - p.Left - p.Right), Math.Max(0, f.Height - p.Top - p.Bottom))); return f; }
    public static Geometry Shape(Rect r, double c)
    {
        c = Math.Max(0, Math.Min(c, Math.Min(r.Width, r.Height) / 2)); var g = new StreamGeometry(); using (var x = g.Open()) { x.BeginFigure(new(r.Left + c, r.Top), true, true); x.PolyLineTo(new Point[] { new(r.Right - c, r.Top), new(r.Right, r.Top + c), new(r.Right, r.Bottom - c), new(r.Right - c, r.Bottom), new(r.Left + c, r.Bottom), new(r.Left, r.Bottom - c), new(r.Left, r.Top + c) }, true, false); } g.Freeze(); return g;
    }
    protected override void OnRender(DrawingContext d)
    {
        if (ActualWidth < 2 || ActualHeight < 2) return; double t = Thick / 2; var r = new Rect(t, t, ActualWidth - Thick, ActualHeight - Thick); d.DrawGeometry(Fill, Line == null ? null : new Pen(Line, Thick), Shape(r, Cut));
        if (Double && Line != null && r.Width > 14 && r.Height > 14) { r.Inflate(-4, -4); d.PushOpacity(.38); d.DrawGeometry(null, new Pen(Line, 1), Shape(r, Cut)); d.Pop(); }
    }
}

static class T
{
    public static readonly Color Soot = C("#120E0C"), Oak = C("#241A14"), Leather = C("#33241B"), Tallow = C("#E9DCC3"), Ash = C("#A89A84"), Brass = C("#B48E50"), Blood = C("#7E2318"), Ember = C("#F0A04B"), Steel = C("#8D9BA3");
    public static Color C(string s) => (Color)ColorConverter.ConvertFromString(s);
    public static SolidColorBrush B(Color c, double a = 1) { var b = new SolidColorBrush(Color.FromArgb((byte)(a * 255), c.R, c.G, c.B)); b.Freeze(); return b; }
    public static readonly Brush TallowB = B(Tallow), AshB = B(Ash), BrassB = B(Brass), EmberB = B(Ember), SootB = B(Soot), LineB = B(Brass, .36), WarnB = B(C("#F09A7E"));
    public static FontFamily Body, Title; public static double Dpi = 1; public static ResourceDictionary R;
    public static BitmapImage Img(string n) { var b = new BitmapImage(); b.BeginInit(); b.CacheOption = BitmapCacheOption.OnLoad; b.UriSource = new Uri(Path.Combine(AppContext.BaseDirectory, "assets", n)); b.EndInit(); b.Freeze(); return b; }
    public static void Load()
    {
        var u = new Uri(Path.Combine(AppContext.BaseDirectory, "assets", "fonts") + Path.DirectorySeparatorChar); Body = new FontFamily(u, "./#Grenze, Segoe UI, Segoe UI Symbol, Cambria Math, Segoe UI Historic, Consolas, MS Gothic, DejaVu Sans"); Title = new FontFamily(u, "./#Grenze Gotisch, ./#Grenze, Segoe UI, Segoe UI Symbol");
        R = (ResourceDictionary)XamlReader.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "assets", "look.xaml"))); R["Body"] = Body; R["Title"] = Title; Application.Current.Resources = R;
    }
    // ---- small builders, so the screens read as layouts
    public static X With<X>(this X e, Action<X> f) { f(e); return e; }
    public static TextBlock Text(string s, double size = 16, Brush b = null, bool bold = false, bool wrap = true) => new() { Text = s, FontSize = size, Foreground = b ?? TallowB, FontWeight = bold ? FontWeights.Bold : FontWeights.Normal, TextWrapping = wrap ? TextWrapping.Wrap : TextWrapping.NoWrap, TextTrimming = wrap ? TextTrimming.None : TextTrimming.CharacterEllipsis };
    public static TextBlock Head(string s, double size = 26) => new() { Text = s, FontSize = size, FontFamily = Title, FontWeight = FontWeights.Bold, Foreground = TallowB, TextWrapping = TextWrapping.Wrap, LineHeight = size * 1.02, LineStackingStrategy = LineStackingStrategy.BlockLineHeight };
    public static Button Btn(object c, Action f, string style = "Plain", string tip = null) { var b = new Button { Content = c, Style = (Style)R[style] }; if (tip != null) b.ToolTip = tip; b.Click += (_, _) => f?.Invoke(); System.Windows.Automation.AutomationProperties.SetName(b, c as string ?? tip ?? ""); return b; }
    public static Button Icon(string path, Action f, string tip, double size = 15) => Btn(new System.Windows.Shapes.Path { Data = Geometry.Parse(path), Stroke = TallowB, StrokeThickness = 1.5, StrokeLineJoin = PenLineJoin.Round, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round, Width = size, Height = size, Stretch = Stretch.Uniform }, f, "Quiet", tip);
    public static StackPanel Row(double gap, params UIElement[] k) { var s = new StackPanel { Orientation = Orientation.Horizontal }; Fill(s, k, new(0, 0, gap, 0)); return s; }
    public static StackPanel Col(double gap, params UIElement[] k) { var s = new StackPanel(); Fill(s, k, new(0, 0, 0, gap)); return s; }
    public static WrapPanel Wrap(double gap, params UIElement[] k) { var s = new WrapPanel(); Fill(s, k, new(0, 0, gap, gap)); return s; }
    static void Fill(Panel p, UIElement[] k, Thickness m) { foreach (var e in k) { if (e == null) continue; if (e is FrameworkElement f && f.Margin == default) f.Margin = m; p.Children.Add(e); } }
    public static X At<X>(this X e, int row, int col = 0, int cs = 1, int rs = 1) where X : UIElement { Grid.SetRow(e, row); Grid.SetColumn(e, col); Grid.SetColumnSpan(e, cs); Grid.SetRowSpan(e, rs); return e; }
    public static Grid Grid_(string rows, string cols, params UIElement[] k) { var g = new Grid(); foreach (var r in rows.Split(',')) g.RowDefinitions.Add(new() { Height = Len(r) }); foreach (var c in cols.Split(',')) g.ColumnDefinitions.Add(new() { Width = Len(c) }); foreach (var e in k) if (e != null) g.Children.Add(e); return g; }
    static GridLength Len(string s) => s == "a" ? GridLength.Auto : s.EndsWith('*') ? new(s.Length == 1 ? 1 : double.Parse(s[..^1], System.Globalization.CultureInfo.InvariantCulture), GridUnitType.Star) : new(double.Parse(s, System.Globalization.CultureInfo.InvariantCulture));
    public static TextBox Box(string v = "", string hint = "", bool lines = false) { var t = new TextBox { Text = v, Tag = hint, Style = (Style)R[typeof(TextBox)] }; if (lines) { t.AcceptsReturn = true; t.TextWrapping = TextWrapping.Wrap; t.VerticalScrollBarVisibility = ScrollBarVisibility.Auto; t.VerticalContentAlignment = VerticalAlignment.Top; } return t; }
    public static CheckBox Check(string s, bool on, Action<bool> f) { var c = new CheckBox { Content = s, IsChecked = on }; c.Click += (_, _) => f(c.IsChecked == true); return c; }
    public static ComboBox Pick(IEnumerable<string> items, int at, Action<int> f) { var c = new ComboBox(); foreach (var i in items) c.Items.Add(i); c.SelectedIndex = at; c.SelectionChanged += (_, _) => { if (c.SelectedIndex >= 0) f(c.SelectedIndex); }; return c; }
    public static FrameworkElement Field(string label, UIElement c, UIElement note = null) => Col(0, Text(label, 15, AshB).With(t => t.Margin = new(0, 0, 0, 3)), c, note).With(s => s.Margin = new(0, 0, 0, 12));
    /// <summary>A choice of a few things in one strip. The chosen one is lit.</summary>
    public static StackPanel Choice((string v, string t, string tip)[] o, string at, Action<string> f)
    {
        var s = new StackPanel { Orientation = Orientation.Horizontal }; foreach (var (v, t, tip) in o) { var b = new ToggleButton { Content = t, IsChecked = v == at, Tag = v, Style = (Style)R["Seg"], ToolTip = tip }; b.Click += (_, _) => { foreach (ToggleButton x in s.Children) x.IsChecked = x == b; f(v); }; s.Children.Add(b); } return s;
    }
    public static void SetChoice(StackPanel s, string v) { foreach (ToggleButton x in s.Children) x.IsChecked = (string)x.Tag == v; }
    public static QFrame Panel_(UIElement c, double pad = 18, bool dbl = false, double fill = .9) => new() { Fill = B(C("#1A1310"), fill), Line = LineB, Cut = 9, Double = dbl, Padding = new(pad), Child = c };
    public static readonly IEasingFunction Out = new CubicEase { EasingMode = EasingMode.EaseOut }, InOut = new CubicEase { EasingMode = EasingMode.EaseInOut };
    public static DoubleAnimation To(double v, int ms, IEasingFunction e = null) => new(v, new Duration(TimeSpan.FromMilliseconds(Light.Still ? 0 : ms))) { EasingFunction = e ?? Out };
    public static void Fade(this UIElement e, double v, int ms = 180, Action done = null) { var a = To(v, ms); if (done != null) a.Completed += (_, _) => done(); e.BeginAnimation(UIElement.OpacityProperty, a); }
    public static void Pop(this FrameworkElement e, double dy = 14, int ms = 220) { var t = new TranslateTransform(0, Light.Still ? 0 : dy); e.RenderTransform = t; e.Opacity = 0; t.BeginAnimation(TranslateTransform.YProperty, To(0, ms)); e.Fade(1, ms); }
    public static string When(long ms) { var d = DateTimeOffset.FromUnixTimeMilliseconds(ms).LocalDateTime; var n = (DateTime.Today - d.Date).Days; return n == 0 ? "today at " + d.ToString("HH:mm") : n == 1 ? "yesterday at " + d.ToString("HH:mm") : n is > 1 and < 7 ? "on " + d.ToString("dddd") : d.ToString("d MMMM yyyy"); }
    public static string N(int n, string one, string many = null) => n.ToString("N0") + " " + (n == 1 ? one : many ?? one + "s");
    public static async Task<bool> Copy(string s) { for (int i = 0; i < 6; i++) { try { Clipboard.SetDataObject(new DataObject(DataFormats.UnicodeText, s), true); return true; } catch { await Task.Delay(40); } } return false; }
    public const string Undo = "M5,2 L1,6 L5,10 M1,6 L10,6 C14,6 14,13 9,13", Redo = "M9,2 L13,6 L9,10 M13,6 L4,6 C0,6 0,13 5,13", Gear = "M8,5 A3,3 0 1 0 8,11 A3,3 0 1 0 8,5 M8,0 L8,2.5 M8,13.5 L8,16 M0,8 L2.5,8 M13.5,8 L16,8 M2.3,2.3 L4.1,4.1 M11.9,11.9 L13.7,13.7 M13.7,2.3 L11.9,4.1 M4.1,11.9 L2.3,13.7", Find = "M6.5,1 A5.5,5.5 0 1 0 6.5,12 A5.5,5.5 0 1 0 6.5,1 M10.5,10.5 L15,15", Close = "M1,1 L11,11 M11,1 L1,11", Max = "M1,1 L11,1 L11,11 L1,11 Z", Min = "M1,6 L11,6", Left = "M8,1 L2,9 L8,17", Right = "M2,1 L8,9 L2,17", Side = "M1,1 L15,1 L15,13 L1,13 Z M10,1 L10,13", Flask = "M5,1 L11,1 M6,1 L6,6 L1.6,13 C1,14.4 1.6,15 3,15 L13,15 C14.4,15 15,14.4 14.4,13 L10,6 L10,1 M4,10 L12,10", Eye = "M1,1 L5,1 M1,1 L1,5 M15,1 L11,1 M15,1 L15,5 M1,15 L1,11 M1,15 L5,15 M15,15 L15,11 M15,15 L11,15";
}
