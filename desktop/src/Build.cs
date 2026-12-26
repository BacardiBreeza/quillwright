using System.Windows.Controls.Primitives;
namespace Quill;

/// <summary>
/// A styled book as boxes: settings, then chapters, then paragraphs. The pages beside them are the real ones. Typing in a box lays
/// the book out again, directory and all; typing on a page brings the change back into its box.
/// </summary>
sealed class BuildView : Grid
{
    sealed class Par { public string Kind = "text", Text = ""; }
    sealed class Sec { public string Title, Lead = ""; public List<Par> Pars = new(); public TextBlock Where; public int From = -1, To = -1; }

    readonly Shell sh; readonly Session s; public readonly Spread Pages;
    readonly StackPanel boxes = new(); readonly ScrollViewer scroll; readonly Light.Pool pool = new(.62, .4, .7, .74); readonly TextBlock pageNo = T.Text("", 15, T.AshB);
    readonly DispatcherTimer wait = new() { Interval = TimeSpan.FromMilliseconds(260) }, back = new() { Interval = TimeSpan.FromMilliseconds(700) };
    List<LayoutInfo> writers; bool raw; string look = ""; LayoutPanel layouts; readonly StackPanel column = new(); readonly List<Sec> secs = new(); Sec open;
    string id, mine = "", writer = "", cover = "", author = "", date = "", top = "", note = ""; bool dirty, stale, none, loading; string failed; Sec atSec; Par atPar; int atChar;

    public BuildView(Shell x)
    {
        sh = x; s = x.S; Background = new ImageBrush(T.Img("desk.jpg")) { Stretch = Stretch.UniformToFill }; Pages = new(s) { Margin = new(6, 12, 6, 0) };
        column.Children.Add(boxes); scroll = new() { Content = column, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Focusable = false }; var panel = T.Panel_(scroll, 14, false, .92); panel.Margin = new(16, 12, 6, 16);
        // A box, or the style list, would otherwise swallow the mouse wheel and stop the panel scrolling.
        scroll.PreviewMouseWheel += (_, e) =>
        {
            for (var d = e.OriginalSource as DependencyObject; d != null && d != scroll; d = d is Visual ? VisualTreeHelper.GetParent(d) : LogicalTreeHelper.GetParent(d)) if (d is ScrollViewer v && v.ScrollableHeight > 0 && (e.Delta < 0 ? v.VerticalOffset < v.ScrollableHeight : v.VerticalOffset > 0)) return;
            scroll.ScrollToVerticalOffset(scroll.VerticalOffset - e.Delta * .6); e.Handled = true;
        };
        var prev = T.Icon(T.Left, () => { s.Turn(-1); Pages.Focus(); }, "Earlier pages", 17); var next = T.Icon(T.Right, () => { if (s.St != null && s.Cur.p - s.Cur.p % 2 + 2 < s.St.Pages.Length) s.Turn(1); Pages.Focus(); }, "Later pages", 17); prev.VerticalAlignment = next.VerticalAlignment = pageNo.VerticalAlignment = VerticalAlignment.Center;
        var foot = T.Row(12, prev, pageNo, next); foot.HorizontalAlignment = HorizontalAlignment.Center; foot.Margin = new(0, 2, 0, 12); var right = T.Grid_("*,a", "*", Pages, foot.At(1));
        ColumnDefinitions.Add(new() { Width = new(1, GridUnitType.Star), MinWidth = 400, MaxWidth = 660 }); ColumnDefinitions.Add(new() { Width = new(1.25, GridUnitType.Star) }); Children.Add(pool.At(0, 0, 2)); Children.Add(panel); Children.Add(right.At(0, 1));
        wait.Tick += (_, _) => { wait.Stop(); Flush(); }; back.Tick += (_, _) => { back.Stop(); if (IsVisible && !dirty) Load(); };
        s.Changed += () => { if (!IsVisible || s.St == null) return; Pages.Draw(); pageNo.Text = $"Page {s.Cur.p + 1} of {s.St.Pages.Length}"; if (loading || failed != null) return; if (s.St.Id != id) Load(); else if (s.St.Changed != mine && !dirty) { back.Stop(); back.Start(); } }; // something was changed on the page itself
        Ink.Arrived += () => { if (IsVisible) Pages.Draw(); };
    }

    public void Wake() => pool.Burn();
    /// <summary>Called when the screen is shown.</summary>
    public void Open() { _ = Boxes(); Pages.Draw(); if (s.St != null) pageNo.Text = $"Page {s.Cur.p + 1} of {s.St.Pages.Length}"; Load(); }

    // ---- to and from the engine
    void Load()
    {
        if (loading) return; loading = true; s.Run(async () =>
        {
            try
            {
                failed = null; if (s.St == null) return; writers = await LayoutInfo.All();
                var book = s.St.Id; var r = await Engine.Call("composeOpen", new() { ["id"] = book }); string keep = book == id && open != null ? open.Title : null; int at = book == id && open != null ? secs.IndexOf(open) : -1; bool same = book == id; if (!same) _ = Boxes();
                id = book; mine = s.St.Changed; dirty = false; none = r.B("none"); secs.Clear(); open = null; atSec = null; atPar = null;
                if (!none) { writer = r.S("writer"); raw = r.B("raw"); look = r.S("layoutName"); cover = r.S("title"); author = r.S("author"); date = r.S("date"); note = r.S("note"); stale = r.B("stale"); Parse(r.S("text")); Places(r); open = secs.FirstOrDefault(q => keep != null && q.Title == keep) ?? (at >= 0 && at < secs.Count ? secs[at] : secs.FirstOrDefault()); }
                double y0 = scroll.VerticalOffset; Fill(); if (same) scroll.ScrollToVerticalOffset(y0); else scroll.ScrollToTop();
            }
            catch (Exception e) { failed = e.Message; id = null; if (e is not ApiError) Program.Log(e); boxes.Children.Clear(); boxes.Children.Add(Card(T.Col(8, T.Text("The boxes couldn't be opened", 16.5, bold: true), T.Text(e.Message, 15, T.WarnB), T.Text("Your book is safe. You can still use the Write tab.", 15, T.AshB), T.Btn("Try again", Load, "Main").With(b => b.HorizontalAlignment = HorizontalAlignment.Left)), true)); }
            finally { loading = false; }
        });
    }
    void Touch(Sec c = null, Par p = null, int ch = 0) { if (stale || none) return; if (c != null) { atSec = c; atPar = p; atChar = ch; } dirty = true; s.Mark(); wait.Stop(); wait.Start(); }
    /// <summary>Sends what has been typed now, for when the screen is about to change.</summary>
    public void Flush()
    {
        wait.Stop(); if (!dirty || id == null) return; dirty = false; var book = id; var list = Real(); var b = new JsonObject { ["writer"] = writer, ["title"] = cover, ["author"] = author, ["date"] = date, ["text"] = Write(list) }; int n = atSec == null ? -1 : list.IndexOf(atSec); if (n >= 0) { b["section"] = n; b["letter"] = Letters(atSec, atPar, atChar); }
        s.Run(async () => { if (s.St?.Id != book) return; loading = true; try { var r = await s.Book("composeSave", b); mine = s.St.Changed; if (id == book) Places(r, list); } finally { loading = false; } });
    }
    void Places(JsonElement r, List<Sec> list = null) { list ??= Real(); var at = r.A("sections").Select(q => q.D()).ToList(); for (int i = 0; i < list.Count; i++) { (list[i].From, list[i].To) = i < at.Count ? ((int)at[i][0], (int)at[i][1]) : (-1, -1); if (list[i].Where != null) list[i].Where.Text = Span(list[i]); } }
    static string Span(Sec c) => c.From < 0 ? "" : c.From == c.To ? $"Page {c.From + 1}" : $"Pages {c.From + 1} to {c.To + 1}";
    void Show(Sec c, Par p, int ch) { if (dirty || stale || c.From < 0 || s.St == null) return; var span = new JsonArray(c.From, c.To); int n = Letters(c, p, ch); s.Run(async () => { if (s.St?.Id != id) return; var r = await Engine.Call("composeAt", new() { ["id"] = id, ["writer"] = writer, ["span"] = span, ["letter"] = n }); int to = r.I("page"); if (to - to % 2 != s.Cur.p - s.Cur.p % 2) s.Go(to, 0); }); }
    static int Letters(Sec c, Par p, int ch) { int n = 0; foreach (var q in c.Pars) { bool here = q == p; if (q.Kind is "text" or "quote") n += (here ? q.Text[..Math.Min(ch, q.Text.Length)] : p == null ? "" : q.Text).EnumerateRunes().Count(Rune.IsLetterOrDigit); if (here) break; } return n; }

    // ---- the writing behind the boxes: # for a chapter, > for a quote, --- for a new page
    /// <summary>The chapters that count: one with no name is left out while it is empty.</summary>
    List<Sec> Real() => secs.Where(c => !string.IsNullOrWhiteSpace(c.Title) || raw && c.Lead != "" || c.Pars.Any(p => p.Kind is "break" or "page" || p.Text.Trim() != "")).ToList();
    string Write(List<Sec> list)
    {
        var b = new StringBuilder(raw ? top : ""); foreach (var c in list)
        {
            if (b.Length > 0) b.Append('\n'); if (raw && c.Lead != "") b.Append(c.Lead).Append('\n'); if (c.Title != null) b.Append("# ").Append(c.Title.Trim() == "" ? "Untitled" : c.Title.Trim()).Append("\n\n");
            foreach (var p in c.Pars) { if (p.Kind == "break") b.Append("---\n\n"); else if (p.Kind == "page") b.Append("<<<page\n").Append(p.Text).Append("\n>>>\n\n"); else if (p.Text.Trim() != "") { foreach (var l in p.Text.Trim('\n').Split('\n')) b.Append(p.Kind == "quote" ? "> " : l.StartsWith('#') || l.StartsWith('>') || l.StartsWith("---") ? " " : "").Append(l).Append('\n'); b.Append('\n'); } }
        }
        return b.ToString().Trim('\n');
    }
    void Parse(string text)
    {
        top = ""; var c = new Sec(); secs.Add(c); var run = new List<string>(); StringBuilder page = null; string lead = ""; bool started = false;
        void end() { while (run.Count > 0 && run[^1].Trim() == "") run.RemoveAt(run.Count - 1); if (run.Count == 0) return; bool q = run.All(l => l.StartsWith('>')); c.Pars.Add(new() { Kind = q ? "quote" : "text", Text = string.Join("\n", run.Select(l => q ? l[1..].TrimStart() : l)) }); run.Clear(); }
        foreach (var l in text.Split('\n'))
        {
            if (page != null) { if (l == ">>>") { c.Pars.Add(new() { Kind = "page", Text = page.Length > 0 ? page.ToString(0, page.Length - 1) : "" }); page = null; } else page.Append(l).Append('\n'); continue; }
            if (l == "<<<page") { end(); page = new(); started = true; continue; }
            if (!started && l.StartsWith('@') && !l.StartsWith("@mono")) { top += l + "\n"; continue; }
            if (l.StartsWith("==") && raw) { end(); lead += (lead == "" ? "" : "\n") + l; continue; }
            var m = System.Text.RegularExpressions.Regex.Match(l, raw ? @"^#\s+(\S.*)$" : @"^#+\s+(\S.*)$");
            if (m.Success) { end(); c = new() { Title = m.Groups[1].Value.Trim(), Lead = lead }; lead = ""; secs.Add(c); started = true; continue; }
            if (System.Text.RegularExpressions.Regex.IsMatch(l, @"^-{3,} *$")) { end(); c.Pars.Add(new() { Kind = "break" }); started = true; continue; }
            if (l.Trim() == "") { end(); continue; } if (lead != "") { run.Add(lead); lead = ""; } if (run.Count > 0 && run[^1].StartsWith('>') != l.StartsWith('>')) end(); run.Add(l); started = true;
        }
        end(); if (secs[0].Pars.Count == 0) { secs.RemoveAt(0); if (secs.Count == 0) secs.Add(new() { Title = "", Pars = { new() } }); } // a new book starts with a chapter ready to fill in
    }

    // ---- the boxes
    static QFrame Card(UIElement c, bool lit = false) => new() { Fill = T.B(T.C("#0E0A08"), .62), Line = lit ? T.BrassB : T.LineB, Cut = 6, Padding = new(12, 8, 10, 10), Margin = new(0, 0, 6, 10), Child = c };
    static Button Small(string t, Action f, string tip) => T.Btn(t, f, "Quiet", tip).With(b => { b.FontSize = 14; b.Padding = new(7, 2, 7, 3); b.Focusable = false; });
    static readonly string Up = "M1,8 L7,2 L13,8", Down = "M1,2 L7,8 L13,2";
    static Button Tiny(string icon, Action f, string tip) => T.Icon(icon, f, tip, 10).With(b => { b.Padding = new(6, 5, 6, 5); b.Focusable = false; b.VerticalAlignment = VerticalAlignment.Center; });
    static void Swap<X>(List<X> l, int i, int d) { int j = i + d; if (j < 0 || j >= l.Count) return; (l[i], l[j]) = (l[j], l[i]); }
    Dictionary<Par, TextBox> edit = new();

    void Fill()
    {
        boxes.Children.Clear(); edit.Clear(); foreach (var c in secs) c.Where = null; if (none) { Offer(); return; }
        if (stale) boxes.Children.Add(Card(T.Col(8, T.Text("This book was changed on its pages after it was built", 16.5, bold: true), T.Text("The boxes still hold the earlier writing. In this style the changes can't be read back, so building again would replace them. A copy of the book is kept in Versions either way.", 15, T.AshB), T.Wrap(6, T.Btn("Keep the pages", () => sh.View("write"), "Main"), T.Btn("Build from these boxes", () => { stale = false; Fill(); Touch(); }))), true));
        else if (note != "") boxes.Children.Add(T.Text(note, 15, T.BrassB).With(t => t.Margin = new(2, 0, 8, 10)));
        var body = new StackPanel { IsEnabled = !stale, Opacity = stale ? .55 : 1 }; boxes.Children.Add(body); body.Children.Add(Settings());
        for (int i = 0; i < secs.Count; i++) body.Children.Add(Chapter(secs[i], i));
        body.Children.Add(T.Btn("Add a chapter", () => { var c = new Sec { Title = "", Pars = { new() } }; secs.Add(c); open = c; Fill(); Touch(c); Later(() => Title(c)); }, "Main").With(b => { b.HorizontalAlignment = HorizontalAlignment.Left; b.Margin = new(0, 2, 0, 12); }));
    }
    Sec titleOf; TextBox titleBox; void Title(Sec c) { if (titleOf == c && titleBox != null) { titleBox.Focus(); titleBox.BringIntoView(); } }
    void Later(Action f) => Dispatcher.BeginInvoke(DispatcherPriority.Input, f);

    void Offer()
    {
        int at = Math.Max(0, writers.FindIndex(w => !w.Raw && w.Author != "" && Entry.Clean(s.St.Author) == w.Author)); var about = T.Text(writers[at].About, 15, T.AshB).With(t => t.Margin = new(0, 4, 0, 0)); var pick = T.Pick(writers.Select(w => w.Name), at, i => { at = i; about.Text = writers[i].About; });
        boxes.Children.Add(Card(T.Col(8, T.Head("Build this book from boxes", 22), T.Text("This book was written straight onto its pages. Quillwright can make a copy sorted into chapters and paragraphs, in any layout, with a directory that keeps itself up to date. This book stays as it is.", 15.5, T.AshB), T.Field("Layout", pick, about), T.Btn("Make a copy to build from", () => s.Run(async () => { sh.Took(await Engine.Call("composeCopy", new() { ["id"] = s.St.Id, ["writer"] = writers[at].Id }), "build"); sh.Toast("Made a copy. Check the chapters, since they were worked out from the pages."); }), "Main").With(b => b.HorizontalAlignment = HorizontalAlignment.Left))));
    }

    FrameworkElement Settings()
    {
        TextBox box(string v, string hint, Action<string> f) { var t = T.Box(v, hint); t.TextChanged += (_, _) => { f(t.Text); Touch(); }; return t; }
        var now = writers.FirstOrDefault(w => w.Id == writer); var name = T.Text(now?.Name ?? (look == "" ? "This book's own layout" : look), 17, bold: true); name.VerticalAlignment = VerticalAlignment.Center; var pick = T.Grid_("a", "*,a", name, T.Btn("Change or customise", Layouts, "Main").At(0, 1)); var about = T.Text(now?.About is { Length: > 0 } x ? x : "A layout of your own", 14, T.AshB).With(t => t.Margin = new(0, 3, 0, 0));
        return Card(T.Col(0, T.Field("Layout", pick, about), T.Field("Title on the cover", box(cover, "", v => cover = v)), T.Grid_("a", "*,14,130", T.Field("Written by", box(author, "", v => { author = v; if (writers.All(w => w.Author != v)) Desk.Set("author", v); })), T.Field("In-game date", box(date, "Optional", v => date = v)).At(0, 2))));
    }

    // ---- layouts, in the same place as the boxes
    void Layouts()
    {
        Flush(); layouts ??= new LayoutPanel(sh, () => writer, Dress, () => _ = Boxes()); boxes.Visibility = Visibility.Collapsed; if (!column.Children.Contains(layouts)) column.Children.Add(layouts); layouts.Visibility = Visibility.Visible; scroll.ScrollToTop(); layouts.Gallery();
    }
    bool Choosing => layouts?.Visibility == Visibility.Visible;
    async Task Boxes() { if (!Choosing) return; await layouts.Save(); layouts.Visibility = Visibility.Collapsed; boxes.Visibility = Visibility.Visible; writers = await LayoutInfo.All(true); Fill(); scroll.ScrollToTop(); }
    /// <summary>Puts a layout on the book. An author's name that came with the old layout makes way for the new one's.</summary>
    void Dress(string to) { if (none || stale) return; if (to != writer) { var old = writers.FirstOrDefault(w => w.Id == writer); var its = writers.FirstOrDefault(w => w.Id == to); if (its is { Author.Length: > 0 }) author = its.Author; else if (old is { Author.Length: > 0 } && author == old.Author) author = Desk.S("author"); raw = its?.Raw ?? false; writer = to; look = its?.Name ?? ""; } atSec = null; Touch(); }

    FrameworkElement Chapter(Sec c, int i)
    {
        bool on = c == open; c.Where = T.Text(Span(c), 14, T.BrassB, wrap: false); c.Where.VerticalAlignment = VerticalAlignment.Center; c.Where.Margin = new(8, 0, 4, 0);
        var tools = T.Row(0, c.Where, Tiny(Up, () => { Swap(secs, i, -1); Fill(); Touch(c); }, "Move this chapter up"), Tiny(Down, () => { Swap(secs, i, 1); Fill(); Touch(c); }, "Move this chapter down"), Tiny(T.Close, () => Remove(c), "Delete this chapter"));
        if (!on)
        {
            var name = T.Btn(T.Text(c.Title == null ? "Opening, before the first heading" : c.Title.Trim() == "" ? "Untitled" : c.Title, 17, c.Title == null ? T.AshB : T.TallowB, true, false), () => { open = c; Fill(); Show(c, null, 0); Later(() => Title(c)); }, "Quiet", "Open this chapter"); name.HorizontalContentAlignment = HorizontalAlignment.Left; name.HorizontalAlignment = HorizontalAlignment.Stretch;
            return Card(T.Grid_("a", "*,a", name, tools.At(0, 1))).With(q => { q.Padding = new(4, 2, 6, 3); q.Margin = new(0, 0, 6, 6); });
        }
        var list = new StackPanel(); UIElement head;
        if (c.Title == null) head = T.Text("Opening, before the first heading", 16, T.AshB); else { var t = T.Box(c.Title, "Chapter title"); t.FontSize = 18; t.TextChanged += (_, _) => { c.Title = t.Text; Touch(c); }; t.GotKeyboardFocus += (_, _) => Show(c, null, 0); t.KeyDown += (_, e) => { if (e.Key == Key.Enter) { e.Handled = true; if (c.Pars.Count == 0) Add(c, 0, "text"); else Focus(c.Pars[0]); } }; titleOf = c; titleBox = t; head = t; }
        list.Children.Add(T.Grid_("a", "*,a", head, tools.At(0, 1)).With(g => g.Margin = new(0, 0, 0, 8)));
        for (int k = 0; k < c.Pars.Count; k++) list.Children.Add(Paragraph(c, c.Pars[k], k));
        int n = c.Pars.Count; list.Children.Add(T.Wrap(2, Small("+ Paragraph", () => Add(c, n, "text"), "Ctrl+Enter in a box adds one below it"), Small("+ Quote", () => Add(c, n, "quote"), "Words that aren't the writer's own"), Small("+ New page", () => Add(c, n, "break"), "What follows starts on a fresh page"), raw ? null : Small("+ Photo", () => PhotoArt.Choose(sh, t => { foreach (var x in t) c.Pars.Add(new() { Kind = "page", Text = x }); Fill(); Touch(c, c.Pars[^1]); }), "Turn a photo into a page in this chapter")));
        return Card(list, true);
    }

    FrameworkElement Paragraph(Sec c, Par p, int k)
    {
        string name = p.Kind switch { "quote" => "Quote", "break" => "New page starts here", "page" => "Picture page", _ => "Paragraph" }; var label = T.Text(name, 13.5, T.AshB); label.VerticalAlignment = VerticalAlignment.Center;
        var kind = p.Kind is "text" or "quote" ? Small(p.Kind == "text" ? "Make quote" : "Make paragraph", () => { p.Kind = p.Kind == "text" ? "quote" : "text"; Fill(); Touch(c, p); Later(() => Focus(p)); }, "Change its lettering") : null;
        var bar = T.Grid_("a", "*,a", label, T.Row(0, kind, Tiny(Up, () => { Swap(c.Pars, k, -1); Fill(); Touch(c, p); }, "Move up"), Tiny(Down, () => { Swap(c.Pars, k, 1); Fill(); Touch(c, p); }, "Move down"), Tiny(T.Close, () => { c.Pars.Remove(p); Fill(); Touch(c); }, "Delete")).At(0, 1));
        if (kind == null) return new Border { BorderBrush = T.LineB, BorderThickness = new(0, 1, 0, 1), Padding = new(4, 3, 0, 3), Margin = new(0, 0, 0, 10), Child = bar };
        var t = T.Box(p.Text, p.Kind == "quote" ? "Words someone else said or wrote" : "Write here", true); t.MinHeight = 58; t.MaxHeight = 420; if (p.Kind == "quote") t.FontStyle = FontStyles.Italic; edit[p] = t;
        t.TextChanged += (_, _) => { p.Text = t.Text.Replace("\r\n", "\n"); Touch(c, p, t.CaretIndex); }; t.GotKeyboardFocus += (_, _) => Later(() => Show(c, p, t.CaretIndex));
        t.PreviewKeyDown += (_, e) => { if (e.Key == Key.Enter && (Keyboard.Modifiers & ModifierKeys.Control) != 0) { e.Handled = true; Add(c, c.Pars.IndexOf(p) + 1, "text"); } else if (e.Key == Key.Back && t.Text == "" && c.Pars.Count > 1) { e.Handled = true; int i = c.Pars.IndexOf(p); c.Pars.Remove(p); Fill(); Touch(c); var q = c.Pars[Math.Max(0, i - 1)]; Later(() => Focus(q, true)); } };
        // Several paragraphs pasted at once become a box each.
        DataObject.AddPastingHandler(t, (_, e) =>
        {
            if (e.DataObject.GetData(DataFormats.UnicodeText) is not string x) return; var parts = System.Text.RegularExpressions.Regex.Split(x.Replace("\r\n", "\n").Trim('\n'), @"\n[ \t]*\n+").Where(q => q.Trim() != "").ToList(); if (parts.Count < 2) return; e.CancelCommand();
            int a = t.SelectionStart, z = a + t.SelectionLength, i = c.Pars.IndexOf(p); string before = t.Text[..a], after = t.Text[z..]; p.Text = (before + parts[0]).Replace("\r\n", "\n"); for (int n = 1; n < parts.Count; n++) c.Pars.Insert(i + n, new() { Kind = p.Kind, Text = parts[n] }); var last = c.Pars[i + parts.Count - 1]; last.Text += after.Replace("\r\n", "\n"); Later(() => { Fill(); Touch(c, last, last.Text.Length); Later(() => Focus(last, true)); });
        });
        return T.Col(2, bar, t).With(q => q.Margin = new(0, 0, 0, 10));
    }
    void Add(Sec c, int at, string kind) { var p = new Par { Kind = kind }; c.Pars.Insert(Math.Clamp(at, 0, c.Pars.Count), p); if (kind == "break") { var n = new Par(); c.Pars.Insert(c.Pars.IndexOf(p) + 1, n); p = n; } Fill(); Touch(c, p); Later(() => Focus(p)); }
    void Focus(Par p, bool end = false) { if (!edit.TryGetValue(p, out var t)) return; t.Focus(); t.CaretIndex = end ? t.Text.Length : 0; t.BringIntoView(); }
    void Remove(Sec c)
    {
        void go() { int i = secs.IndexOf(c); secs.Remove(c); if (open == c) open = secs.Count > 0 ? secs[Math.Clamp(i, 0, secs.Count - 1)] : null; atSec = null; Fill(); Touch(); }
        if (c.Pars.All(p => p.Text.Trim() == "")) go(); else sh.Ask("Delete this chapter?", T.Text($"\"{c.Title ?? "Opening"}\" and everything in it is taken out of the book. An earlier copy is kept in Versions.", 17), "Delete chapter", go);
    }
}
