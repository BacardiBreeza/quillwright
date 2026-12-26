namespace Quill;

/// <summary>Candlelight, sparks and the crest. Everything here rests when the window is not in front, or when motion is turned down.</summary>
static class Light
{
    public static string Motion = "full"; public static bool Still => Motion == "off"; public static bool Lively => Motion == "full";
    static readonly List<WeakReference<AnimationClock>> clocks = new(); static bool resting; static readonly Random rng = new();
    public static void Loop(IAnimatable who, DependencyProperty p, AnimationTimeline a, int fps = 30)
    {
        if (!Lively) return; a.RepeatBehavior = RepeatBehavior.Forever; Timeline.SetDesiredFrameRate(a, fps); var c = (AnimationClock)a.CreateClock(); who.ApplyAnimationClock(p, c); clocks.Add(new(c)); if (resting) c.Controller?.Pause();
    }
    public static void Rest(bool on) { if (resting == on) return; resting = on; clocks.RemoveAll(w => !w.TryGetTarget(out _)); foreach (var w in clocks) if (w.TryGetTarget(out var c)) { if (on) c.Controller?.Pause(); else c.Controller?.Resume(); } }
    /// <summary>An uneven wander around a value, the way a flame moves.</summary>
    static DoubleAnimationUsingKeyFrames Waver(double at, double by, double secs, int n = 9)
    {
        var a = new DoubleAnimationUsingKeyFrames { Duration = TimeSpan.FromSeconds(secs) }; double t = 0; for (int i = 0; i < n; i++) { a.KeyFrames.Add(new EasingDoubleKeyFrame(i is 0 ? at : at + (rng.NextDouble() * 2 - 1) * by, KeyTime.FromPercent(t), T.InOut)); t += (1 - t) / (n - i) * (.6 + .8 * rng.NextDouble()); } a.KeyFrames.Add(new EasingDoubleKeyFrame(at, KeyTime.FromPercent(1), T.InOut)); return a;
    }
    static Brush Radial(Color c, byte mid = 90) { var b = new RadialGradientBrush(new GradientStopCollection { new(c, 0), new(Color.FromArgb(mid, c.R, c.G, c.B), .35), new(Color.FromArgb(0, c.R, c.G, c.B), 1) }); b.Freeze(); return b; }

    /// <summary>Darkness over the room with a pool of light in it.</summary>
    public sealed class Pool : Grid
    {
        readonly RadialGradientBrush dark; readonly Rectangle warm; public double Reach, Depth;
        public Pool(double x, double y, double reach, double depth)
        {
            IsHitTestVisible = false; Reach = reach; Depth = depth; byte d = (byte)(depth * 255); dark = new RadialGradientBrush { MappingMode = BrushMappingMode.RelativeToBoundingBox, Center = new(x, y), GradientOrigin = new(x, y), RadiusX = reach, RadiusY = reach * 1.35 };
            dark.GradientStops.Add(new(Color.FromArgb(0, 6, 3, 2), .1)); dark.GradientStops.Add(new(Color.FromArgb((byte)(d * .55), 6, 3, 2), .55)); dark.GradientStops.Add(new(Color.FromArgb(d, 6, 3, 2), 1)); Children.Add(new Rectangle { Fill = dark });
            var w = new RadialGradientBrush { Center = new(x, y), GradientOrigin = new(x, y), RadiusX = reach * .62, RadiusY = reach * .9 }; w.GradientStops.Add(new(Color.FromArgb(58, 255, 160, 70), 0)); w.GradientStops.Add(new(Color.FromArgb(0, 255, 140, 50), 1)); w.Freeze(); Children.Add(warm = new Rectangle { Fill = w });
        }
        public void MoveTo(double x, double y) { dark.Center = dark.GradientOrigin = new(x, y); var w = ((RadialGradientBrush)warm.Fill).Clone(); w.Center = w.GradientOrigin = new(x, y); w.Freeze(); warm.Fill = w; }
        public void Burn() { dark.ApplyAnimationClock(RadialGradientBrush.RadiusXProperty, null); warm.ApplyAnimationClock(OpacityProperty, null); if (!Lively) return; Loop(dark, RadialGradientBrush.RadiusXProperty, Waver(Reach, Reach * .022, 5.1, 14), 20); Loop(warm, OpacityProperty, Waver(.9, .13, 4.3, 15), 20); }
        /// <summary>The candle being lit: the room comes up out of the dark.</summary>
        public void Kindle() { if (Still) return; var cover = new Rectangle { Fill = T.B(T.C("#050302")) }; Children.Add(cover); cover.Fade(0, 1100, () => Children.Remove(cover)); }
    }

    /// <summary>A few sparks rising through the light.</summary>
    public sealed class Sparks : Canvas
    {
        readonly int count; readonly DispatcherTimer later; static readonly Brush[] dots = { Radial(T.C("#FFD08A")), Radial(T.C("#FF9A48")), Radial(T.C("#E8602A")) };
        public Sparks(int n) { count = n; IsHitTestVisible = false; ClipToBounds = true; later = new() { Interval = TimeSpan.FromMilliseconds(300) }; later.Tick += (_, _) => { later.Stop(); Strew(); }; SizeChanged += (_, _) => { later.Stop(); later.Start(); }; }
        public void Strew()
        {
            Children.Clear(); if (!Lively || ActualWidth < 50) return;
            for (int i = 0; i < count; i++)
            {
                double s = 3 + rng.NextDouble() * rng.NextDouble() * 9, secs = 9 + rng.NextDouble() * 11, x = rng.NextDouble() * ActualWidth, y = ActualHeight * (.45 + .6 * rng.NextDouble()); var m = new TranslateTransform(); var e = new Ellipse { Width = s, Height = s, Fill = dots[rng.Next(3)], RenderTransform = m, Opacity = 0 }; SetLeft(e, x); SetTop(e, y); Children.Add(e);
                var start = TimeSpan.FromSeconds(-rng.NextDouble() * secs); Loop(m, TranslateTransform.YProperty, new DoubleAnimation(0, -ActualHeight * (.35 + .5 * rng.NextDouble()), TimeSpan.FromSeconds(secs)) { BeginTime = start }); var sway = Waver(0, 26 + 40 * rng.NextDouble(), secs, 6); sway.BeginTime = start; Loop(m, TranslateTransform.XProperty, sway);
                var o = new DoubleAnimationUsingKeyFrames { Duration = TimeSpan.FromSeconds(secs), BeginTime = start }; double top = .35 + .5 * rng.NextDouble(); foreach (var (v, k) in new[] { (0d, 0d), (top, .15), (top * .5, .4), (top, .55), (top * .3, .8), (0, 1) }) o.KeyFrames.Add(new LinearDoubleKeyFrame(v, KeyTime.FromPercent(k))); Loop(e, OpacityProperty, o);
            }
        }
    }

    /// <summary>A tallow candle, 70 by 190, standing on its base line.</summary>
    public static FrameworkElement Candle(double tall = 108)
    {
        var c = new Canvas { Width = 70, Height = tall + 82, IsHitTestVisible = false }; double top = 78, b = tall + 78;
        var halo = new Ellipse { Width = 250, Height = 250, Fill = Radial(Color.FromArgb(120, 255, 168, 80), 40) }; Canvas.SetLeft(halo, -90); Canvas.SetTop(halo, -74); c.Children.Add(halo); Loop(halo, UIElement.OpacityProperty, Waver(.85, .15, 3.7, 12), 24);
        void add(string d, Brush f, Brush s = null, double w = 1) => c.Children.Add(new System.Windows.Shapes.Path { Data = Geometry.Parse(d), Fill = f, Stroke = s, StrokeThickness = w });
        var wax = new LinearGradientBrush(new GradientStopCollection { new(T.C("#6F5232"), 0), new(T.C("#D8B47C"), .3), new(T.C("#F0D6A2"), .46), new(T.C("#B98F58"), .72), new(T.C("#523A23"), 1) }, new(0, 0), new(1, 0)); var lit = new LinearGradientBrush(new GradientStopCollection { new(Color.FromArgb(210, 255, 205, 120), 0), new(Color.FromArgb(0, 120, 60, 20), .55), new(Color.FromArgb(150, 20, 8, 4), 1) }, new(0, 0), new(0, 1)); wax.Freeze(); lit.Freeze();
        string body = $"M17,{top + 5} C19,{top - 2} 30,{top + 4} 36,{top + 1} C44,{top - 3} 52,{top} 53,{top + 6} L53,{b - 7} C46,{b - 2} 24,{b - 2} 17,{b - 7} Z", drip = $"M48,{top + 3} C55,{top + 4} 57,{top + 12} 56,{top + 34} C56,{top + 43} 50,{top + 43} 50,{top + 34} L50,{top + 14} Z M21,{top + 4} C15,{top + 6} 14,{top + 14} 14,{top + 20} C14,{top + 27} 20,{top + 27} 20,{top + 20} Z";
        add($"M4,{b - 7} C4,{b + 5} 66,{b + 5} 66,{b - 7} C66,{b - 14} 4,{b - 14} 4,{b - 7} Z", new LinearGradientBrush(T.C("#8A6A3B"), T.C("#33220F"), 60), T.B(T.C("#1B1008"))); add(body, wax); add(body, lit); add(drip, wax); add(drip, lit); add($"M35,{top + 2} C34,{top - 4} 36,{top - 7} 35,{top - 12}", null, T.B(T.C("#1A0E08")), 2.2);
        FrameworkElement flame(string d, Color a, Color z, double sway, double secs) { var g = new TransformGroup(); var sc = new ScaleTransform(); var sk = new SkewTransform(); g.Children.Add(sc); g.Children.Add(sk); var p = new System.Windows.Shapes.Path { Data = Geometry.Parse(d), Fill = new LinearGradientBrush(a, z, 90), RenderTransform = g, RenderTransformOrigin = new(.5, 1), Width = 26, Height = 52, Stretch = Stretch.None }; Canvas.SetLeft(p, 22); Canvas.SetTop(p, top - 58); c.Children.Add(p); Loop(sc, ScaleTransform.ScaleYProperty, Waver(1, .1, secs, 13), 30); Loop(sc, ScaleTransform.ScaleXProperty, Waver(1, .07, secs * 1.1, 11), 30); Loop(sk, SkewTransform.AngleXProperty, Waver(0, sway, secs * 1.3, 11), 30); return p; }
        flame("M13,0 C16,14 25,24 25,36 C25,46 19,52 13,52 C7,52 1,46 1,36 C1,24 10,14 13,0 Z", Color.FromArgb(190, 255, 190, 90), Color.FromArgb(230, 235, 92, 22), 5, 2.9); flame("M13,14 C15,24 20,30 20,39 C20,47 17,51 13,51 C9,51 6,47 6,39 C6,30 11,24 13,14 Z", Color.FromArgb(250, 255, 244, 205), Color.FromArgb(255, 255, 178, 66), 4, 2.3); return c;
    }

    static DrawingImage crest;
    /// <summary>Quillwright's own mark: a dark feather pen across a broken ring, with the first drop of ink still wet.</summary>
    public static ImageSource Crest
    {
        get
        {
            if (crest != null) return crest; var g = new DrawingGroup(); using (var d = g.Open())
            {
                d.DrawRectangle(Brushes.Transparent, null, new(0, 0, 100, 100)); var ring = new Pen(new LinearGradientBrush(T.C("#E8C98E"), T.C("#7A5727"), 60), 4.5) { StartLineCap = PenLineCap.Triangle, EndLineCap = PenLineCap.Triangle }; d.DrawGeometry(null, ring, Geometry.Parse("M14,66 A40,40 0 1 1 34,87")); d.DrawGeometry(null, new Pen(T.B(T.C("#B48E50"), .55), 1.2), Geometry.Parse("M21,64 A33,33 0 1 1 37,80"));
                d.DrawGeometry(new LinearGradientBrush(T.C("#F1E4CB"), T.C("#A78D66"), 80), new Pen(T.B(T.C("#1A110C")), 1.6), Geometry.Parse("M27,74 C22,49 41,19 86,6 C87,20 82,31 76,38 L68,39 L73,43 C69,49 64,54 59,57 L51,57 L55,61 C46,69 36,75 27,74 Z")); d.DrawGeometry(null, new Pen(T.B(T.C("#4A3524")), 2) { StartLineCap = PenLineCap.Round }, Geometry.Parse("M27,74 C40,52 56,32 80,12")); d.DrawGeometry(T.B(T.C("#E8C98E")), new Pen(T.B(T.C("#1A110C")), 1), Geometry.Parse("M27,72 L31,76 L15,92 Z"));
                d.DrawGeometry(T.B(T.C("#A8331F")), null, Geometry.Parse("M10,88 C14,93 15,95 15,97 A4.6,4.6 0 0 1 5.6,97 C5.6,95 7,93 10,88 Z"));
            }
            g.Freeze(); crest = new DrawingImage(g); crest.Freeze(); return crest;
        }
    }
    public static Image Mark(double s) => new() { Source = Crest, Width = s, Height = s, IsHitTestVisible = false };
}
