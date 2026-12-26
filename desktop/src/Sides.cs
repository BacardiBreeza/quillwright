namespace Quill;

/// <summary>The panel beside the page: lettering, Claude's suggestions, checks, find, details and earlier versions.</summary>
sealed class Sides : Grid
{
    readonly Shell sh; readonly Session s; readonly WrapPanel tabs = new() { Margin = new(8, 8, 8, 0) }; readonly ScrollViewer body = new() { VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Padding = new(14, 8, 10, 14), Focusable = false }; string tab = "Paragraphs", built = "", tabsBuilt = ""; string scope = "page"; bool keep = true; JsonElement? sty; string sgBook; int sgN; static readonly string[] Names = { "Paragraphs", "Lettering", "Suggestions", "Checks", "Find", "Details", "Versions" }; int askN;
    public TextBox FindBox;
    public Sides(Shell x) { sh = x; s = x.S; RowDefinitions.Add(new() { Height = GridLength.Auto }); RowDefinitions.Add(new() { Height = GridLength.Auto }); RowDefinitions.Add(new()); Children.Add(tabs); Children.Add(new Rectangle { Height = 1, Fill = T.LineB, Margin = new(14, 4, 14, 0) }.At(1)); Children.Add(body.At(2)); Ink.Arrived += () => { if (tab == "Lettering" && IsVisible) { built = ""; Refresh(); } }; IsVisibleChanged += (_, _) => { if (IsVisible) Refresh(); }; }
    public void Open(string t) { tab = t; built = tabsBuilt = ""; Refresh(); }
    void Body(params UIElement[] k) { body.Content = T.Col(0, k); }
    public void Fonts() { sty = null; built = ""; }
    public void Refresh()
    {
        if (s.St == null || !IsVisible && sgBook == s.St.Id && s.St.Suggestions.Length <= sgN) return; var st = s.St; int sc = st.Suggestions.Length; if (sgBook == st.Id && sc > sgN) { tab = "Suggestions"; if (!IsVisible && !sh.W.Focused) sh.W.ShowSide(true); } sgBook = st.Id; sgN = sc;
        var tk = $"{tab}|{sc}|{st.Problems.Length}"; if (tk != tabsBuilt) { tabsBuilt = tk; tabs.Children.Clear(); foreach (var n in Names) { int c = n == "Suggestions" ? sc : n == "Checks" ? st.Problems.Length : 0; var b = new System.Windows.Controls.Primitives.ToggleButton { Style = (Style)T.R["Seg"], Content = c > 0 ? $"{n} ({c})" : n, IsChecked = n == tab }; b.Click += (_, _) => Open(n); tabs.Children.Add(b); } }
        string sig = tab + "|" + st.Id + "|" + (tab switch { "Paragraphs" => st.Pages.Length + "," + st.Pages.Count(p => (p.flags & 2) != 0), "Lettering" => scope + (sty != null) + Engine.Font, "Suggestions" => string.Join(",", st.Suggestions.Select(g => g.Id + g.Page)), "Checks" => string.Join(",", st.Problems) + (st.Pages.Length > 100), "Details" => string.Join(",", st.Tags) + st.Author + st.SignTitle + st.SignsAs + st.Pages.Length, _ => "" }); if (sig == built) return; if (body.IsKeyboardFocusWithin && Keyboard.FocusedElement is TextBox && built.StartsWith(tab + "|" + st.Id + "|")) return; bool fresh = !built.StartsWith(tab + "|"); built = sig;
        switch (tab) { case "Paragraphs": Paragraphs(); break; case "Lettering": Lettering(); break; case "Suggestions": Suggestions(); break; case "Checks": Checks(); break; case "Find": Find(); break; case "Details": Details(); break; case "Versions": Versions(); break; } if (fresh) { body.ScrollToTop(); if (body.Content is FrameworkElement f) { f.Opacity = 0; f.Fade(1, 160); } }
    }
    static Image Strip(double[] g, double sc = 2) { var b = Ink.Strip(g, sc, 96 * T.Dpi); var i = new Image { Source = b, Width = b.PixelWidth / T.Dpi, Height = b.PixelHeight / T.Dpi, HorizontalAlignment = HorizontalAlignment.Left, SnapsToDevicePixels = true }; RenderOptions.SetBitmapScalingMode(i, BitmapScalingMode.NearestNeighbor); return i; }
    async void Lettering()
    {
        if (sty == null) { Body(T.Text("Drawing the alphabets", 15.5, T.AshB)); try { sty = await Engine.Call("styles"); } catch (ApiError e) { sh.Toast(e.Message); return; } built = ""; Refresh(); return; }
        var y = sty.Value; var k = new List<UIElement> { T.Choice(new[] { ("selection", "Selection", (string)null), ("page", "This page", null), ("book", "Whole book", null) }, scope, v => scope = v).With(c => c.Margin = new(-8, 0, 0, 8)), T.Check("Leave headings in other lettering alone", keep, v => keep = v).With(c => c.Margin = new(0, 0, 0, 12)) };
        foreach (var e in y.A("styles")) { var id = e.S("id"); var b = T.Btn(T.Col(1, Strip(e.GetProperty("g").D()), T.Text(id == "plain" ? e.S("name") : $"{e.S("name")}, page holds {e.I("holds")}%", 14, T.AshB)), () => Letter(id), "ListRow"); System.Windows.Automation.AutomationProperties.SetName(b, e.S("name")); k.Add(b); }
        k.Add(T.Head("Dividers and symbols", 20).With(h => h.Margin = new(0, 14, 0, 8))); var w = new WrapPanel(); foreach (var o in y.A("ornaments")) { var t = o.S("text"); var b = T.Btn(Strip(o.GetProperty("g").D()), () => { s.Type(t); sh.W.Pages.Focus(); }, "ListRow", "Insert at the cursor"); b.Padding = new(7, 5, 7, 5); b.Margin = new(0, 0, 5, 5); b.HorizontalContentAlignment = HorizontalAlignment.Center; w.Children.Add(b); } k.Add(w); Body(k.ToArray()); Ink.Fetch();
    }
    void Letter(string id) => s.Run(async () => { if (scope == "selection") { if (s.Range() is not { } r) { sh.Toast("Select some text first, or choose This page"); return; } if (r.a.p != r.b.p) { sh.Toast("Select within one page"); return; } await s.Book("letter", new() { ["scope"] = scope, ["style"] = id, ["page"] = r.a.p, ["start"] = r.a.o, ["end"] = r.b.o }); } else await s.Book("letter", new() { ["scope"] = scope, ["style"] = id, ["keep"] = keep }); sh.W.Pages.Focus(); });
    FrameworkElement flowCard; string flowOf = ""; int flowAsk;
    /// <summary>Buttons for the paragraph the cursor is in, and joining up a book whose pages were never linked.</summary>
    void Paragraphs()
    {
        Button b(string t, string what, string tip) => T.Btn(t, () => { s.Para(what); sh.W.Pages.Focus(); }, tip: tip); TextBlock head(string t) => T.Text(t, 15, T.AshB).With(x => x.Margin = new(0, 8, 0, 6)); var id = s.St.Id; if (flowOf != id) { flowOf = id; flowCard = new Border(); }
        if (flowCard.Parent is Panel old) old.Children.Remove(flowCard);
        Body(T.Text("These change the paragraph the cursor is in, even if it runs over several pages.", 15.5, T.AshB), head("Arrange"), T.Wrap(6, b("Move up", "up", "Alt+Up"), b("Move down", "down", "Alt+Down"), b("Join with above", "join", "Make this and the paragraph above into one"), b("Split here", "split", "Start a new paragraph at the cursor"), b("Delete", "remove", "Ctrl+Z brings it back")),
            head("Style"), T.Wrap(6, b("Heading", "heading", "Centred, in this book's heading lettering"), b("Body", "body", "This book's usual lettering"), b("Quote", "quote", "Slanted lettering")), head("Position"), T.Wrap(6, b("Left", "left", "Against the left edge"), b("Centre", "centre", "In the middle of the page"), b("Right", "right", "Against the right edge"), b("Indent", "indent", "On or off")), flowCard);
        Flow(id);
    }
    async void Flow(string id)
    {
        int n = ++flowAsk; try
        {
            var r = await Engine.Call("flow", new() { ["id"] = id }); if (n != flowAsk || flowOf != id || flowCard is not Border to) return; int sure = r.I("sure"), maybe = r.I("maybe"), linked = r.I("linked"); void go(bool all) { s.Op("flow", new() { ["apply"] = true, ["all"] = all }, true); sh.W.Pages.Focus(); }
            if (sure + maybe == 0) { to.Child = linked == 0 ? null : T.Text($"Text flows across {T.N(linked, "page join")} in this book.", 15, T.AshB).With(t => t.Margin = new(0, 16, 0, 0)); return; }
            to.Child = Card(T.Text("Let text flow between pages", 16.5, bold: true).With(t => t.Margin = new(0, 0, 0, 5)), T.Text((sure > 0 ? $"{T.N(sure, "page carries", "pages carry")} on from the page before, but {(sure == 1 ? "isn't" : "aren't")} joined to it. Join them and new text moves along instead of making a nearly empty page." : "The pages in this book aren't joined, so new text makes a nearly empty page.") + " Nothing moves until you next type.", 15, T.AshB).With(t => t.Margin = new(0, 0, 0, 8)), maybe > 0 ? T.Text($"{T.N(maybe, "other page")} might carry on too, but there's no heading or unfinished sentence to be certain.", 15, T.AshB).With(t => t.Margin = new(0, 0, 0, 8)) : null,
                T.Wrap(6, sure > 0 ? T.Btn("Join " + T.N(sure, "page"), () => go(false), "Main") : null, maybe > 0 ? T.Btn(sure > 0 ? "Join all " + (sure + maybe) : "Join " + T.N(maybe, "page"), () => go(true)) : null)).With(c => c.Margin = new(0, 18, 0, 0));
        }
        catch (ApiError) { }
    }
    static QFrame Card(params UIElement[] k) => new() { Fill = T.B(T.C("#0E0A08"), .62), Line = T.LineB, Cut = 6, Padding = new(12, 9, 12, 10), Margin = new(0, 0, 0, 10), Child = T.Col(0, k) };
    static UIElement Quote(string t, Brush edge) => new Border { BorderBrush = edge, BorderThickness = new(2.5, 0, 0, 0), Padding = new(9, 3, 4, 4), Margin = new(0, 0, 0, 8), MaxHeight = 210, Child = new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Focusable = false, Content = T.Text(Entry.Clean(t), 15) } };
    void Suggestions()
    {
        if (s.St.Suggestions.Length == 0) { Body(T.Text("When Claude suggests a change it appears here. Nothing in your book changes until you accept it.", 15.5, T.AshB)); return; } var k = new List<UIElement>();
        foreach (var g in s.St.Suggestions) k.Add(Card(T.Text(g.Kind == "insert" ? $"New {(g.Pages == 1 ? "page" : g.Pages + " pages")} before page {g.Page + 1}" : g.Count > 1 ? $"Pages {g.Page + 1} to {g.Page + g.Count}" : $"Page {g.Page + 1}", 16.5, bold: true).With(t => t.Margin = new(0, 0, 0, 5)), g.Note == "" ? null : T.Text(g.Note, 15, T.AshB).With(t => t.Margin = new(0, 0, 0, 7)), string.IsNullOrEmpty(g.Before) ? null : Quote(g.Before, T.B(T.C("#A8331F"))), Quote(g.After, T.B(T.C("#7F9A62"))), T.Wrap(6, T.Btn("Accept", () => s.Op("answer", new() { ["suggestion"] = JsonNode.Parse(JsonSerializer.Serialize(g.Id)), ["accept"] = true }), "Main"), T.Btn("Reject", () => s.Op("answer", new() { ["suggestion"] = g.Id, ["accept"] = false }, true)), T.Btn("Show page", () => s.Go(g.Page, 0), "Quiet")))); Body(k.ToArray());
    }
    void Checks()
    {
        var k = new List<UIElement>(); if (s.St.Problems.Length == 0) k.Add(T.Text("Every page fits and will read correctly in the game.", 15.5, T.AshB)); foreach (var (p, t) in s.St.Problems) k.Add(T.Btn(T.Text(t, 15), () => s.Go(p, 0), "ListRow")); if (s.St.Pages.Length > 100) k.Add(T.Btn("Split into volumes", sh.Volumes, "Main").With(b => b.Margin = new(0, 10, 0, 0))); Body(k.ToArray());
    }
    string lastFind = "", lastWith = "";
    void Find()
    {
        FindBox = T.Box(lastFind); var w = T.Box(lastWith); bool mc = false, ww = false; var res = new StackPanel(); async void look() { lastFind = FindBox.Text; int n = ++askN; if (FindBox.Text == "") { res.Children.Clear(); return; } try { var r = await Engine.Call("find", new() { ["id"] = s.St.Id, ["find"] = FindBox.Text }); if (n != askN) return; res.Children.Clear(); var hits = r.A("hits").ToList(); res.Children.Add(T.Text(T.N(hits.Count, "match", "matches"), 15, T.AshB).With(t => t.Margin = new(0, 8, 0, 6))); foreach (var h in hits.Take(200)) { int p = h.I("page"), a = h.I("start"), b = h.I("end"); res.Children.Add(T.Btn(T.Text($"Page {p + 1}: {h.S("near")}", 15), () => s.Run(async () => { await s.Load(p); s.Anc = (p, a); s.Cur = (p, b); s.Redraw(); }), "ListRow")); } } catch (ApiError e) { sh.Toast(e.Message); } }
        FindBox.TextChanged += (_, _) => look(); w.TextChanged += (_, _) => lastWith = w.Text; FindBox.KeyDown += (_, e) => { if (e.Key == Key.Escape) sh.W.Pages.Focus(); }; Body(T.Field("Find in this book", FindBox), T.Field("Replace with", w), T.Check("Match capitals", mc, v => mc = v).With(c => c.Margin = new(0, 0, 0, 5)), T.Check("Whole words only", ww, v => ww = v).With(c => c.Margin = new(0, 0, 0, 10)), T.Btn("Replace all", () => s.Run(async () => { if (FindBox.Text == "") return; await s.Book("replaceAll", new() { ["find"] = FindBox.Text, ["with"] = w.Text, ["matchCase"] = mc, ["wholeWord"] = ww }); look(); }), "Main").With(b => b.HorizontalAlignment = HorizontalAlignment.Left), res); if (lastFind != "") look();
    }
    public void FocusFind() { Open("Find"); Dispatcher.BeginInvoke(DispatcherPriority.Input, () => { FindBox?.Focus(); FindBox?.SelectAll(); }); }
    void Details()
    {
        var st = s.St; void commit(TextBox t, Action<string> f) { string was = t.Text; t.LostKeyboardFocus += (_, _) => { if (t.Text != was) { was = t.Text; f(t.Text); } }; t.KeyDown += (_, e) => { if (e.Key == Key.Enter) { e.Handled = true; sh.W.Pages.Focus(); } }; }
        var sign = T.Box(st.SignTitle, st.SignsAs); sign.MaxLength = 15; var cnt = T.Text($"{st.SignTitle.Length} of 15 characters." + (st.SignTitle == "" ? " Leave empty to use the name shown." : ""), 14, T.AshB); sign.TextChanged += (_, _) => cnt.Text = $"{sign.Text.Length} of 15 characters."; commit(sign, v => s.Op("settings", new() { ["signTitle"] = v }, true)); var au = T.Box(st.Author); commit(au, v => s.Op("settings", new() { ["author"] = v }, true));
        UIElement tag(string n) { var t = T.Box(st.Tags.GetValueOrDefault(n, "")); commit(t, v => { var o = new JsonObject(); foreach (var (a, b) in s.St.Tags) o[a] = b; o[n] = v; s.Op("settings", new() { ["tags"] = o }, true); }); return T.Field(n, t); } var stats = T.Text(" ", 15, T.AshB); var id = st.Id; _ = Count(id, stats);
        Body(stats.With(t => t.Margin = new(0, 0, 0, 14)), T.Field("Title when signed in the game", sign, cnt), T.Field("Author", au), tag("Character"), tag("In-game date"), tag("Kind"), tag("Notes"), st.Tags.GetValueOrDefault("Damaged text", "") is { Length: > 0 } dmg ? Card(new UIElement[] { T.Text("Characters already lost", 16, bold: true) }.Concat(dmg.Split(" | ").Select(x => (UIElement)T.Text(x, 14.5, T.AshB))).ToArray()) : null,
            T.Wrap(7, st.Styled ? T.Btn("Edit in boxes", () => sh.View("build"), tip: "Chapters and paragraphs as boxes, beside the finished pages") : null, T.Btn("Save as text file", () => sh.SaveText(id)), T.Btn("Make a copy", () => sh.Duplicate(id)), T.Btn("Show in folder", () => sh.Reveal(id)), T.Btn("Delete book", () => sh.Delete(id, st.Title))));
    }
    async Task Count(string id, TextBlock t) { try { var x = Entry.Clean((await Engine.Call("exportText", new() { ["id"] = id })).S("text")); int w = x.Split((char[])null, StringSplitOptions.RemoveEmptyEntries).Count(q => q.Any(char.IsLetterOrDigit)); t.Text = $"{T.N(w, "word")} on {T.N(s.St?.Pages.Length ?? 0, "page")}, about {T.N(Math.Max(1, (int)Math.Round(w / 200.0)), "minute")} to read."; } catch (ApiError) { } }
    async void Versions()
    {
        var id = s.St.Id; var list = new StackPanel(); Body(T.Text("A copy is kept each time you open a book and change it. Restoring can be undone.", 15.5, T.AshB).With(t => t.Margin = new(0, 0, 0, 10)), T.Btn("Save a version now", () => s.Run(async () => { sh.Toast((await Engine.Call("snapshot", new() { ["id"] = id })).S("message")); built = ""; Refresh(); }), "Main").With(b => { b.HorizontalAlignment = HorizontalAlignment.Left; b.Margin = new(0, 0, 0, 12); }), list);
        try { foreach (var b in (await Engine.Call("history", new() { ["id"] = id })).A("backups").Select(b => b.GetString())) { var name = System.Text.RegularExpressions.Regex.Replace(b, @" (\d\d)-(\d\d)-(\d\d)$", ", $1:$2"); list.Children.Add(new QFrame { Fill = T.B(T.C("#0E0A08"), .5), Cut = 5, Padding = new(11, 5, 6, 5), Margin = new(0, 0, 0, 5), Child = T.Grid_("a", "*,a", T.Text(name, 15).With(t => t.VerticalAlignment = VerticalAlignment.Center), T.Btn("Restore", () => s.Op("restore", new() { ["backup"] = b }), "Quiet").At(0, 1)) }); } } catch (ApiError e) { sh.Toast(e.Message); }
    }
}
