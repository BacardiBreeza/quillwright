using System.Windows.Controls.Primitives;
namespace Quill;

/// <summary>A book's look as the app knows it.</summary>
sealed record LayoutInfo(string Id, string Name, string About, string Group, string Author, bool Mine, bool Fixed, bool Raw)
{
    static List<LayoutInfo> all; public static async Task<List<LayoutInfo>> All(bool again = false) { if (all == null || again) all = (await Engine.Call("styles")).A("writers").Select(w => new LayoutInfo(w.S("id"), w.S("name"), w.S("about"), w.S("group"), w.S("author"), w.B("mine"), w.B("fixed"), w.B("raw"))).ToList(); return all; }
}

/// <summary>
/// The layouts, shown beside the open book. Picking one dresses the book in it straight away. Customising makes a copy that belongs to
/// the person, and every change shows on the real pages as it is made.
/// </summary>
sealed class LayoutPanel : StackPanel
{
    readonly Shell sh; readonly Func<string> current; readonly Action<string> use; readonly Action done; string group = "All"; List<LayoutInfo> all = new(); JsonElement parts; bool ready;
    static readonly Dictionary<string, (string key, PageV[] v)> drawn = new();
    readonly DispatcherTimer wait = new() { Interval = TimeSpan.FromMilliseconds(320) }; JsonObject j; bool changed; List<(string id, string name)> hands;

    /// <param name="use">Puts a layout on the open book. Also called when a layout in use has changed.</param>
    public LayoutPanel(Shell x, Func<string> current, Action<string> use, Action done) { sh = x; this.current = current; this.use = use; this.done = done; wait.Tick += async (_, _) => { wait.Stop(); await Save(); }; }

    double at; ScrollViewer Scroll { get { DependencyObject d = this; while (d != null && d is not ScrollViewer) d = LogicalTreeHelper.GetParent(d); return d as ScrollViewer; } }
    /// <summary>Back to the list, where it was left.</summary>
    async void Back() { await Show(); UpdateLayout(); Scroll?.ScrollToVerticalOffset(at); }
    public async void Gallery() => await Show();
    async Task Show()
    {
        await Save(); j = null; try
        {
            all = await LayoutInfo.All(true); if (!ready) { parts = await Engine.Call("layoutParts"); hands = (await Engine.Call("styles")).A("styles").Select(s => (s.S("id"), s.S("name"))).ToList(); ready = true; }
        }
        catch (ApiError e) { sh.Toast(e.Message); return; }
        Children.Clear(); Children.Add(T.Grid_("a", "*,a", T.Head("Layouts", 24), T.Btn("Done", done, "Main").At(0, 1)).With(g => g.Margin = new(0, 0, 6, 6)));
        Children.Add(T.Text("Click one to see your book in it. Customise makes a copy of your own to change.", 15, T.AshB).With(t => t.Margin = new(0, 0, 6, 8)));
        var groups = new[] { "All" }.Concat(all.Any(l => l.Mine) ? new[] { "Mine" } : Array.Empty<string>()).Concat(all.Where(l => !l.Mine).Select(l => l.Group).Distinct()).ToList(); if (!groups.Contains(group)) group = "All"; var tabs = new WrapPanel { Margin = new(-8, 0, 0, 6) };
        foreach (var g in groups) { var b = new ToggleButton { Style = (Style)T.R["Seg"], Content = g, IsChecked = g == group, FontSize = 14.5 }; b.Checked += (_, _) => { group = g; at = 0; Gallery(); }; b.Unchecked += (_, _) => b.IsChecked = true; tabs.Children.Add(b); } Children.Add(tabs);
        Children.Add(T.Btn("Bring in a layout file", Import, "Quiet").With(b => { b.HorizontalAlignment = HorizontalAlignment.Left; b.Margin = new(-8, 0, 0, 8); }));
        foreach (var l in all.Where(l => group == "All" || (group == "Mine" ? l.Mine : !l.Mine && l.Group == group))) Children.Add(Card(l));
    }

    FrameworkElement Card(LayoutInfo l)
    {
        bool on = l.Id == current(); var pics = T.Row(5); pics.MinHeight = 155; pics.IsHitTestVisible = false; Draw(l, pics);
        var tools = T.Wrap(2, Small("Customise", () => Customise(l.Id)), Small("Save as a file", () => Export(l)), l.Mine ? Small("Delete", () => Delete(l)) : null); if (l.Fixed) tools.Visibility = Visibility.Collapsed;
        var face = T.Btn(T.Col(4, T.Text(l.Name, 17, bold: true), T.Text(l.About, 14, T.AshB), pics), () => { use(l.Id); Gallery(); }, "ListRow", "Use this layout"); face.HorizontalContentAlignment = HorizontalAlignment.Stretch; face.Padding = new(10, 6, 10, 8); face.Margin = new(0);
        return new QFrame { Fill = T.B(T.C("#0E0A08"), .62), Line = on ? T.EmberB : T.LineB, Cut = 6, Padding = new(3, 3, 3, 4), Margin = new(0, 0, 6, 9), Child = T.Col(0, face, tools.With(t => t.Margin = new(6, 2, 0, 0))) };
    }
    static Button Small(string t, Action f) => T.Btn(t, f, "Quiet").With(b => { b.FontSize = 14; b.Padding = new(7, 2, 7, 3); });

    /// <summary>The cover, contents and first page of a made-up book. Kept, so the list opens at once the next time.</summary>
    static async void Draw(LayoutInfo l, StackPanel to)
    {
        try
        {
            var key = l.Id + l.About + l.Name + Engine.Font; if (!drawn.TryGetValue(l.Id, out var d) || d.key != key || l.Mine) { var v = PageV.Read(await Engine.Call("layoutPreview", new() { ["id"] = l.Id })); await Ink.Know(v); drawn[l.Id] = d = (key, v); }
            to.Children.Clear(); foreach (var p in d.v) { var b = Ink.Page(null, p, 2, 96, new() { Of = 8 }); var i = new Image { Source = b, Width = 126, Height = 126.0 * b.PixelHeight / b.PixelWidth, Margin = new(0, 0, 5, 0) }; RenderOptions.SetBitmapScalingMode(i, BitmapScalingMode.HighQuality); to.Children.Add(i); }
        }
        catch (ApiError e) { to.Children.Clear(); to.Children.Add(T.Text(e.Message, 14, T.WarnB)); }
        catch (Exception e) { Program.Log(e); }
    }

    // ---- making one your own
    async void Customise(string id)
    {
        try
        {
            var o = JsonNode.Parse((await Engine.Call("layoutGet", new() { ["id"] = id })).GetProperty("layout").GetRawText()).AsObject(); var from = all.FirstOrDefault(l => l.Id == id);
            if (from?.Mine != true) { o["id"] = ""; o["name"] = "My " + (string)o["name"]; o.Remove("about"); o = JsonNode.Parse((await Engine.Call("layoutSave", new() { ["layout"] = o })).GetProperty("layout").GetRawText()).AsObject(); all = await LayoutInfo.All(true); }
            j = o; changed = false; use((string)j["id"]); at = Scroll?.VerticalOffset ?? 0; Editor(); Scroll?.ScrollToTop();
        }
        catch (ApiError e) { sh.Toast(e.Message); }
    }
    string S(string k, string d = "") => j[k] is JsonValue v && v.TryGetValue(out string s) ? s : d;
    bool B(string k) => j[k] is JsonValue v && v.TryGetValue(out bool b) && b;
    void Set(string k, JsonNode v) { j[k] = v; changed = true; wait.Stop(); wait.Start(); }
    /// <summary>Keeps the layout and shows it on the book. Called shortly after the last change, and before leaving.</summary>
    public async Task Save()
    {
        wait.Stop(); if (j == null || !changed) return; changed = false; try { var id = (string)j["id"]; await Engine.Call("layoutSave", new() { ["layout"] = j.DeepClone() }); drawn.Remove(id); if (current() == id) use(id); } catch (ApiError e) { sh.Toast(e.Message); }
    }

    void Editor()
    {
        Children.Clear(); Children.Add(T.Grid_("a", "*,a", T.Head("Your layout", 24), T.Btn("Back to layouts", Back, "Main").At(0, 1)).With(g => g.Margin = new(0, 0, 6, 6))); Children.Add(T.Text("Every change shows on your pages and is kept as you go.", 15, T.AshB).With(t => t.Margin = new(0, 0, 6, 8)));
        FrameworkElement text(string label, string k, string hint = "", bool lines = false) { var t = T.Box(k == "closing" ? Closing() : S(k), hint, lines); if (lines) t.MinHeight = 64; t.TextChanged += (_, _) => Set(k, t.Text.Replace("\r\n", "\n")); return T.Field(label, t); }
        FrameworkElement pick(string label, string k, (string v, string t)[] o, string d = "") { int at = Math.Max(0, Array.FindIndex(o, x => x.v == S(k, d))); return T.Field(label, T.Pick(o.Select(x => x.t), at, i => { Set(k, o[i].v); if ((k is "line" or "centre" or "ends") && S("rule") != "") { Set("rule", ""); Later(Editor); } })); }
        FrameworkElement hand(string label, string k, string d, string none = null) { var o = hands.Select(h => (h.id, h.name)).ToList(); if (none != null) o.Insert(0, ("", none)); return pick(label, k, o.ToArray(), d); }
        FrameworkElement tick(string label, string k) => T.Check(label, B(k), v => Set(k, v)).With(c => c.Margin = new(0, 0, 0, 7));
        FrameworkElement ink(string label, string k) { var o = new List<(string, string)> { ("", "Black") }; foreach (int i in new[] { 1, 2, 3, 4, 5, 6, 8, 9, 12 }) o.Add((i.ToString("x"), Ink.ColNames[i])); return pick(label, k, o.ToArray()); }
        FrameworkElement two(FrameworkElement a, FrameworkElement b) => T.Grid_("a", "*,12,*", a, b.At(0, 2)); (string, string)[] pairs(string k) => parts.A(k).Select(p => (p[1].GetString(), p[0].GetString())).ToArray(); (string, string)[] signs(string k) => parts.A(k).Select(p => (p.GetString(), p.GetString() == "" ? "None" : p.GetString().Replace("{", "").Replace("}", ""))).ToArray();
        void card(string head, params UIElement[] k) => Children.Add(new QFrame { Fill = T.B(T.C("#0E0A08"), .62), Line = T.LineB, Cut = 6, Padding = new(12, 8, 12, 2), Margin = new(0, 0, 6, 10), Child = T.Col(0, new UIElement[] { T.Head(head, 19).With(h => h.Margin = new(0, 0, 0, 6)) }.Concat(k).ToArray()) });
        string body = S("body", "plain"), heading = S("heading", "bold"), cover = S("cover", heading);

        card("Name", text("What this layout is called", "name"));
        var frames = parts.A("frames").ToList(); int f = frames.FindIndex(x => x.S("top") == S("frame_top") && x.S("middle") == S("frame_middle") && x.S("bottom") == S("frame_bottom")); var frame = T.Pick(frames.Select(x => x.S("name")).Append("My own"), f < 0 ? frames.Count : f, i => { if (i >= frames.Count) return; Set("frame_top", frames[i].S("top")); Set("frame_middle", frames[i].S("middle")); Set("frame_bottom", frames[i].S("bottom")); Later(Editor); });
        card("Cover", T.Field("Frame", frame), T.Text("Or type your own. {-} repeats to fill the line, so {-} * {-} reaches both edges.", 14, T.AshB).With(t => t.Margin = new(0, 0, 0, 6)), text("Top", "frame_top"), text("Middle", "frame_middle"), text("Bottom", "frame_bottom"), two(hand("Lettering", "cover", heading), ink("Title colour", "cover_colour")), text("Words above the author", "byline", "Written by"));
        card("Headings", two(hand("Lettering", "heading", "bold"), ink("Colour", "heading_colour")), two(pick("Position", "heading_side", new[] { ("centre", "Centre"), ("left", "Left"), ("right", "Right") }, "centre"), pick("Numbers", "numbering", new[] { ("none", "None"), ("1", "1. 2. 3."), ("I", "I. II. III."), ("chapter 1", "Chapter 1"), ("chapter I", "Chapter I") }, "none")));
        card("Divider", two(pick("Line", "line", pairs("lines")), pick("Ornament", "centre", signs("centres"))), two(pick("Ends", "ends", pairs("ends")), ink("Colour", "rule_colour")), pick("Where", "rule_where", new[] { ("below", "Under each heading"), ("above", "Over each heading"), ("both", "Over and under"), ("none", "Nowhere") }, "below"), tick("Repeat it at the top of every page", "rule_every_page"), text("Or type your own divider", "rule", "{-} * {-}"));
        card("Writing", two(hand("Lettering", "body", "plain"), hand("Quotes", "quote", "", "Chosen for you")), two(pick("Paragraphs", "paragraphs", new[] { ("gap", "Empty line between"), ("indent", "Indented") }, "gap"), hand("First letter of a chapter", "initial", "", "Like the rest")), pick("At the end of a chapter", "end_mark", signs("marks")), tick("End pages on a finished sentence where possible", "whole"), tick("Put dashes where a sentence runs over the page", "carry"));
        card("Directory", two(text("Title", "directory", "Contents"), hand("Title lettering", "directory_lettering", cover)), two(hand("Chapter names", "entry", body), hand("Numbers", "number", "plain")), pick("Between name and number", "leader", pairs("leaders")), tick("Show first and last page of each chapter", "ranges"), tick("Comma after each name", "comma"));
        card("Last page", text("Closing words", "closing", "Printed by, thanks to, and so on. Leave empty for none.", true));
    }
    string Closing() => j["closing"] is JsonArray a ? string.Join("\n", a.Select(x => ((string)x).TrimStart('^'))) : S("closing");
    void Later(Action f) => Dispatcher.BeginInvoke(DispatcherPriority.Background, f);

    void Delete(LayoutInfo l) => sh.Ask("Delete this layout?", T.Text($"\"{l.Name}\" is taken off the list. Books already made with it keep their look.", 17), "Delete layout", async () => { try { await Engine.Call("layoutDelete", new() { ["id"] = l.Id }); Gallery(); } catch (ApiError e) { sh.Toast(e.Message); } });
    async void Export(LayoutInfo l)
    {
        var d = new Microsoft.Win32.SaveFileDialog { FileName = l.Name + ".json", Filter = "Quillwright layout|*.json", Title = "Save this layout as a file" }; if (d.ShowDialog(sh) != true) return;
        try { var o = JsonNode.Parse((await Engine.Call("layoutGet", new() { ["id"] = l.Id })).GetProperty("layout").GetRawText()).AsObject(); o["kind"] = "quillwright-layout"; File.WriteAllText(d.FileName, o.ToJsonString(new JsonSerializerOptions { WriteIndented = true, Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping })); sh.Toast("Saved " + Path.GetFileName(d.FileName)); } catch (Exception e) { sh.Toast("That file couldn't be saved. " + e.Message); }
    }
    async void Import()
    {
        var d = new Microsoft.Win32.OpenFileDialog { Filter = "Quillwright layout|*.json", Title = "Bring in a layout" }; if (d.ShowDialog(sh) != true) return;
        try { var o = JsonNode.Parse(File.ReadAllText(d.FileName)).AsObject(); if (!o.ContainsKey("heading") && !o.ContainsKey("body")) { sh.Toast("That file isn't a Quillwright layout"); return; } o["id"] = ""; o.Remove("engine"); o.Remove("kind"); await Engine.Call("layoutSave", new() { ["layout"] = o }); group = "Mine"; Gallery(); sh.Toast("Layout added"); }
        catch (ApiError e) { sh.Toast(e.Message); } catch (Exception) { sh.Toast("That file couldn't be read"); }
    }
}
