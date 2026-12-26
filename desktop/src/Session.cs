namespace Quill;

/// <summary>The open book: its state, the cursor, and an orderly queue so fast typing always lands in order.</summary>
sealed class Session
{
    public State St; public (int p, int o) Cur; public (int p, int o)? Anc; public double? WantX; public bool Saving; public long Blink;
    public event Action Changed; public event Action SavedChanged; public Action<string> Say = _ => { };
    readonly LinkedList<Func<Task>> q = new(); bool busy; Func<Task> typing; StringBuilder typed;
    public bool Idle => !busy && q.Count == 0;
    public void Run(Func<Task> f) { q.AddLast(f); Pump(); }
    public Task Do(Func<Task> f) { var t = new TaskCompletionSource(); Run(async () => { try { await f(); } finally { t.TrySetResult(); } }); return t.Task; }
    async void Pump() { if (busy) return; busy = true; while (q.Count > 0) { var f = q.First.Value; q.RemoveFirst(); try { await f(); } catch (ApiError e) { Say(e.Message); } catch (Exception e) { Program.Log(e); Say("That didn't work. " + e.Message); } } busy = false; if (Saving) { Saving = false; SavedChanged?.Invoke(); } }
    public PageV V(int p) => St?.View.FirstOrDefault(v => v.N == p);
    public string Txt(int p) => V(p)?.Text ?? "";
    public void Redraw() { Blink = Environment.TickCount64; Changed?.Invoke(); }
    public async Task<JsonElement> Book(string op, JsonObject b = null, bool keep = false) { b ??= new(); b["id"] = St.Id; if (!b.ContainsKey("page")) b["page"] = Cur.p; var t = Stopwatch.GetTimestamp(); var r = await Engine.Call(op, b); var m = Stopwatch.GetTimestamp(); Take(r, keep); Program.Tick(op, m - t, Stopwatch.GetTimestamp() - m); return r; }
    public void Take(JsonElement r, bool keep = false)
    {
        if (!r.TryGetProperty("view", out _)) return; var s = State.Read(r); St = s;
        if (s.Offset is { } o) Cur = (s.Page, o); else if (!keep) Cur = (s.Page, Math.Min(Cur.p == s.Page ? Cur.o : 0, Txt(s.Page).Length));
        if (!keep) Anc = s.Anchor is { } a ? (s.Page, a) : null; else if (Anc is { } an && (V(an.p)?.Text.Length ?? int.MaxValue) < an.o) Anc = null;
        if (V(Cur.p) is { } cv && Cur.o > cv.Text.Length) Cur.o = cv.Text.Length; if (s.Refused != null) Say(s.Refused); if (s.Message != null) Say(s.Message); Desk.SetPage(s.Id, Cur.p); Redraw();
    }
    public void Close() { St = null; Cur = default; Anc = null; }
    public async Task Open(string id, int page = 0) { var r = await Engine.Call("open", new() { ["id"] = id, ["page"] = page }); await Ink.Know(PageV.Read(r)); Close(); Take(r); Cur = (St.Page, 0); Anc = null; Redraw(); }
    public ((int p, int o) a, (int p, int o) b)? Range() { if (Anc is not { } x || x == Cur) return null; return x.CompareTo(Cur) < 0 ? (x, Cur) : (Cur, x); }
    public async Task Load(int p) { if (V(p) != null) return; var n = State.Read(await Engine.Call("open", new() { ["id"] = St.Id, ["page"] = p })); await Ink.Know(n.View); St = n; }
    public void Go(int p, int o, bool select = false) => Run(async () => { p = Math.Clamp(p, 0, St.Pages.Length - 1); if (select) Anc ??= Cur; else Anc = null; await Load(p); Cur = (p, Math.Min(o, Txt(p).Length)); WantX = null; Desk.SetPage(St.Id, p); Redraw(); });
    static JsonObject Span(((int p, int o) a, (int p, int o) b) r, string text) => new() { ["page"] = r.a.p, ["start"] = r.a.o, ["toPage"] = r.b.p, ["end"] = r.b.o, ["text"] = text };
    /// <summary>Letters typed while an earlier edit is still on its way travel together.</summary>
    public void Type(string s)
    {
        if (St == null) return; if (typing != null && q.Last?.Value == typing) { typed.Append(s); return; }
        var b = new StringBuilder(s); Func<Task> f = null; f = async () => { if (typing == f) typing = null; var R = Range(); await (R is { } r ? Book("edit", Span(r, b.ToString())) : Book("edit", new() { ["start"] = Cur.o, ["end"] = Cur.o, ["text"] = b.ToString() })); }; typed = b; typing = f; Mark(); Run(f);
    }
    public void Mark() { if (!Saving) { Saving = true; SavedChanged?.Invoke(); } }
    public void Erase(bool back, bool word) { typing = null; Mark(); Run(async () => { if (Range() is { } r) await Book("edit", Span(r, "")); else if (back && word && Cur.o > 0) await Book("edit", new() { ["start"] = WordL(Txt(Cur.p), Cur.o), ["end"] = Cur.o, ["text"] = "" }); else if (!back && word && Cur.o < Txt(Cur.p).Length) await Book("edit", new() { ["start"] = Cur.o, ["end"] = WordR(Txt(Cur.p), Cur.o), ["text"] = "" }); else await Book(back ? "backspace" : "delete", new() { ["offset"] = Cur.o }); }); }
    public void Op(string op, JsonObject b = null, bool keep = false, string say = null) { Mark(); Run(async () => { await Book(op, b, keep); if (say != null) Say(say); }); }
    /// <summary>The selected text. The engine puts it together, since only two pages are held here at a time.</summary>
    public async Task<string> Picked() { if (St == null || Range() is not { } r) return ""; return (await Engine.Call("slice", new() { ["id"] = St.Id, ["page"] = r.a.p, ["start"] = r.a.o, ["toPage"] = r.b.p, ["end"] = r.b.o })).S("text"); }
    /// <summary>Changes the paragraph the cursor is in: up, down, join, split, remove, left, centre, right, indent, heading, body or quote.</summary>
    public void Para(string what) { if (St == null) return; typing = null; Mark(); Run(async () => { Anc = null; WantX = null; await Book("para", new() { ["offset"] = Cur.o, ["do"] = what }); }); }
    public void Style(string code) => Run(async () => { if (Range() is not { } r) { Say("Select some text first"); return; } if (r.a.p != r.b.p) { Say("Style one page at a time"); return; } await Book("format", new() { ["page"] = r.a.p, ["start"] = r.a.o, ["end"] = r.b.o, ["code"] = code }); });
    // ---- moving the cursor. A § and the letter after it count as nothing, since they can't be seen.
    public static int Prev(string t, int i) { while (i >= 2 && t[i - 2] == '§') i -= 2; if (i <= 0) return 0; return i - (i >= 2 && char.IsLowSurrogate(t[i - 1]) ? 2 : 1); }
    public static int Next(string t, int i) { while (i + 1 < t.Length && t[i] == '§') i += 2; if (i >= t.Length) return t.Length; return i + (char.IsHighSurrogate(t[i]) && i + 1 < t.Length ? 2 : 1); }
    public static int WordL(string t, int i) { while (i > 0 && char.IsWhiteSpace(t[i - 1])) i--; while (i > 0 && !char.IsWhiteSpace(t[i - 1])) i--; return i; }
    public static int WordR(string t, int i) { while (i < t.Length && !char.IsWhiteSpace(t[i])) i++; while (i < t.Length && char.IsWhiteSpace(t[i])) i++; return i; }
    void To(int o, bool sel) { if (sel) Anc ??= Cur; else Anc = null; Cur = (Cur.p, o); Redraw(); }
    async Task Hop(int p, bool sel, Func<PageV, int> o) { if (sel) Anc ??= Cur; else Anc = null; await Load(p); Cur = (p, o(V(p))); Desk.SetPage(St.Id, p); Redraw(); }
    public void Side(int d, bool sel, bool word) => Run(async () =>
    {
        WantX = null; if (Range() is { } r && !sel) { Cur = d < 0 ? r.a : r.b; Anc = null; await Load(Cur.p); Redraw(); return; } var t = Txt(Cur.p);
        if (d < 0 && Cur.o == 0 && Cur.p > 0) { await Hop(Cur.p - 1, sel, v => v.Text.Length); return; } if (d > 0 && Cur.o >= t.Length && Cur.p + 1 < St.Pages.Length) { await Hop(Cur.p + 1, sel, _ => 0); return; }
        To(d < 0 ? word ? WordL(t, Cur.o) : Prev(t, Cur.o) : word ? WordR(t, Cur.o) : Next(t, Cur.o), sel);
    });
    public void Row(int d, bool sel) => Run(async () =>
    {
        var v = V(Cur.p); if (v == null) return; int n = v.LineOf(Cur.o) + d; WantX ??= v.CaretX(Cur.o); double x = WantX.Value;
        if (n < 0 || n >= v.Lines.Length) { int p = Cur.p + d; if (p < 0 || p >= St.Pages.Length) { To(d < 0 ? 0 : v.Text.Length, sel); return; } await Hop(p, sel, w => w.At(d > 0 ? 0 : w.Lines.Length - 1, x)); return; } To(v.At(n, x), sel);
    });
    public void Edge(bool end, bool page, bool sel) => Run(() => { var v = V(Cur.p); if (v != null) { WantX = null; var l = v.Lines[v.LineOf(Cur.o)]; To(page ? end ? v.Text.Length : 0 : end ? l.E : l.S, sel); } return Task.CompletedTask; });
    public void All() => Run(() => { Anc = (Cur.p, 0); Cur = (Cur.p, Txt(Cur.p).Length); Redraw(); return Task.CompletedTask; });
    public void Turn(int d) { if (St == null) return; int p = Cur.p - Cur.p % 2 + 2 * d; if (p >= 0 && p < St.Pages.Length) Go(p, 0); else if (d > 0) Op("insert", new() { ["page"] = St.Pages.Length, ["count"] = 1 }); }
}
