global using System; global using System.Collections.Generic; global using System.IO; global using System.Linq; global using System.Threading.Tasks;
global using System.Windows; global using System.Windows.Controls; global using System.Windows.Input; global using System.Windows.Media; global using System.Windows.Media.Imaging; global using System.Windows.Media.Animation; global using System.Windows.Threading; global using System.Windows.Shapes; global using System.Text.Json; global using System.Text.Json.Nodes; global using System.Text; global using System.Diagnostics; global using Path = System.IO.Path;
using System.Net.Http;
namespace Quill;

/// <summary>A refusal from the engine, in words meant for the person using the app.</summary>
sealed class ApiError(string m) : Exception(m);

/// <summary>Talks to the page engine, which lays text out with Minecraft's own code. It has no window of its own.</summary>
static class Engine
{
    /// <summary>A file called port.txt in the app folder keeps a second copy of Quillwright apart from the first.</summary>
    public static readonly Lazy<int> Port = new(() => { try { return int.Parse(File.ReadAllText(Path.Combine(App, "port.txt")).Trim()); } catch { return 27114; } });
    public static string Url => "http://127.0.0.1:" + Port.Value;
    static readonly HttpClient http = new(new SocketsHttpHandler { UseProxy = false, AllowAutoRedirect = false }) { Timeout = TimeSpan.FromSeconds(60) };
    public static string Font = "Minecraft"; public static bool Ready; public static string Failure;
    static Task starting; static Process java;
    public static event Action ReadyChanged;
    public static string Home, App; // the Quillwright folder and its app folder

    /// <summary>The engine this window was made for. The engine outlives the window for a while, so an older one can still be running after an update.</summary>
    public const string Wanted = "0.9.0";
    /// <summary>The version of the engine that is running, or null if none answers.</summary>
    static async Task<string> Running() { try { using var c = new System.Threading.CancellationTokenSource(1500); var r = JsonDocument.Parse(await http.GetStringAsync(Url + "/api/hello", c.Token)).RootElement; return r.S("app") == "quillwright" ? r.S("version") : null; } catch { return null; } }
    public static async Task<bool> Hello() => await Running() == Wanted;
    /// <summary>Ends an engine left over from another version. Its books are saved first: it writes them within half a second of any change.</summary>
    static async Task Retire()
    {
        await Task.Delay(900); try { using var q = new HttpRequestMessage(HttpMethod.Post, Url + "/api/quit") { Content = new StringContent("{}") }; q.Headers.Add("X-Quillwright", "1"); using var c = new System.Threading.CancellationTokenSource(2000); await http.SendAsync(q, c.Token); } catch { }
        for (int i = 0; i < 10; i++) { await Task.Delay(100); if (await Running() == null) return; }
        try
        {
            // Versions before 0.8 can't be asked to stop, so find the Java program listening on Quillwright's own port.
            using var n = Process.Start(new ProcessStartInfo("netstat.exe", "-ano -p TCP") { RedirectStandardOutput = true, UseShellExecute = false, CreateNoWindow = true }); var all = await n.StandardOutput.ReadToEndAsync();
            foreach (var l in all.Split('\n')) { var w = l.Split(' ', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries); if (w.Length < 5 || w[1] != "127.0.0.1:" + Port.Value || !w[2].EndsWith(":0") || !int.TryParse(w[^1], out int id)) continue; using var p = Process.GetProcessById(id); if (p.ProcessName.StartsWith("java", StringComparison.OrdinalIgnoreCase)) { p.Kill(); p.WaitForExit(3000); } }
        }
        catch (Exception e) { Program.Log(e); }
    }
    public static Task Start() => starting is { IsCompleted: false } ? starting : starting = StartNow();
    static async Task StartNow()
    {
        Failure = null; var had = await Running(); if (had == Wanted) { Set(true); return; } if (had != null) { await Retire(); if (await Running() is { } still && still != Wanted) { Fail("An older page engine is still running. Restart your computer, or wait 15 minutes, then try again."); return; } }
        var jar = Path.Combine(App, "quillwright.jar"); var next = Path.Combine(App, "quillwright-new.jar");
        try { if (File.Exists(next)) File.Move(next, jar, true); } catch { }
        if (!File.Exists(jar)) { Fail("The file quillwright.jar is missing from the app folder."); return; }
        var exe = FindJava(); if (exe == null) { Fail("Start your Minecraft 1.21.11 profile once in the Modrinth app, then try again. Quillwright uses the Java it installs."); return; }
        try { File.Delete(Path.Combine(App, "error.log")); } catch { }
        try { var si = new ProcessStartInfo(exe) { WorkingDirectory = Home, UseShellExecute = false, CreateNoWindow = true }; foreach (var a in new[] { "-Xshare:auto", "-XX:TieredStopAtLevel=1", "-Xmx512m", "-Dquillwright.port=" + Port.Value, "-jar", jar, "--no-window", "--quiet" }) si.ArgumentList.Add(a); java = Process.Start(si); }
        catch (Exception e) { Fail("The page engine would not start. " + e.Message); return; }
        for (int i = 0; i < 400; i++)
        {
            if (await Hello()) { Set(true); return; }
            if (java.HasExited && !await Hello()) { string m = "The page engine stopped as it was starting."; try { m = File.ReadAllLines(Path.Combine(App, "error.log"))[0]; int c = m.IndexOf(": "); if (c > 0) m = m[(c + 2)..]; } catch { } Fail(m); return; }
            await Task.Delay(60);
        }
        Fail("The page engine is taking too long to start.");
    }
    static void Set(bool r) { Ready = r; ReadyChanged?.Invoke(); }
    static void Fail(string m) { Failure = m; Set(false); }
    static string FindJava()
    {
        var dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "ModrinthApp", "meta", "java_versions");
        if (!Directory.Exists(dir)) return null;
        return Directory.GetDirectories(dir).Where(d => { var n = Path.GetFileName(d); return n.Contains("jre21") || n.Contains("jdk21"); }).Select(d => Path.Combine(d, "bin", "javaw.exe")).LastOrDefault(File.Exists);
    }
    public static async Task<byte[]> Get(string p) => await http.GetByteArrayAsync(Url + p);
    public static volatile string Last = "nothing";
    public static async Task<JsonElement> Call(string op, JsonObject b = null)
    {
        if (op != "ping") Last = op;         b ??= new(); if (!b.ContainsKey("font")) b["font"] = Font; if (!Ready) await Start(); if (!Ready) throw new ApiError(Failure ?? "The page engine is not running.");
        for (int go = 0; ; go++)
            try
            {
                using var q = new HttpRequestMessage(HttpMethod.Post, Url + "/api/" + op) { Content = new ByteArrayContent(Encoding.UTF8.GetBytes(b.ToJsonString())) }; q.Headers.Add("X-Quillwright", "1");
                using var r = await http.SendAsync(q); var bytes = await r.Content.ReadAsByteArrayAsync(); JsonElement e;
                try { e = JsonDocument.Parse(bytes).RootElement; } catch { throw new ApiError("Something went wrong"); }
                if (e.ValueKind == JsonValueKind.Object && e.TryGetProperty("error", out var x)) throw new ApiError(x.GetString()); return e;
            }
            // The engine rests after a long quiet spell. Wake it and try once more.
            catch (HttpRequestException) when (go == 0) { Ready = false; await Start(); if (!Ready) throw new ApiError(Failure ?? "The page engine is not running."); }
            catch (HttpRequestException) { throw new ApiError("The page engine stopped. Your last saved text is safe."); }
    }
}

static class J
{
    public static string S(this JsonElement e, string k, string d = "") => e.TryGetProperty(k, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() : d;
    public static int I(this JsonElement e, string k, int d = 0) => e.TryGetProperty(k, out var v) && v.ValueKind == JsonValueKind.Number ? (int)v.GetDouble() : d;
    public static long L(this JsonElement e, string k) => e.TryGetProperty(k, out var v) && v.ValueKind == JsonValueKind.Number ? (long)v.GetDouble() : 0;
    public static bool B(this JsonElement e, string k) => e.TryGetProperty(k, out var v) && v.ValueKind == JsonValueKind.True;
    public static bool Has(this JsonElement e, string k) => e.TryGetProperty(k, out var v) && v.ValueKind != JsonValueKind.Null;
    public static IEnumerable<JsonElement> A(this JsonElement e, string k) => e.TryGetProperty(k, out var v) && v.ValueKind == JsonValueKind.Array ? v.EnumerateArray() : Enumerable.Empty<JsonElement>();
    public static double[] D(this JsonElement e) { var r = new double[e.GetArrayLength()]; int i = 0; foreach (var x in e.EnumerateArray()) r[i++] = x.GetDouble(); return r; }
    public static Dictionary<string, string> Map(this JsonElement e, string k) { var m = new Dictionary<string, string>(); if (e.TryGetProperty(k, out var v) && v.ValueKind == JsonValueKind.Object) foreach (var p in v.EnumerateObject()) m[p.Name] = p.Value.ToString(); return m; }
}

sealed class Line { public int S, E; public double[] X, G; }
sealed class PageV
{
    public int N, Hidden; public string Text; public Line[] Lines;
    public static PageV[] Read(JsonElement e) => e.A("view").Select(v => new PageV { N = v.I("n"), Hidden = v.I("hidden"), Text = v.S("text"), Lines = v.A("lines").Select(l => new Line { S = l.I("s"), E = l.I("e"), X = l.TryGetProperty("x", out var x) ? x.D() : null, G = l.GetProperty("g").D() }).ToArray() }).ToArray();
    public int LineOf(int o) { int k = 0; for (int i = 0; i < Lines.Length; i++) if (Lines[i].S <= o) k = i; return k; }
    public double CaretX(int o) { var l = Lines[LineOf(o)]; return l.X[Math.Clamp(o - l.S, 0, l.X.Length - 1)]; }
    public int At(int i, double x) { if (i < 0) return 0; if (i >= Lines.Length) return Lines[^1].E; var l = Lines[i]; for (int k = 0; k + 1 < l.X.Length; k++) if (x < (l.X[k] + l.X[k + 1]) / 2) return l.S + k; return l.E; }
}
sealed class Suggestion { public string Id, Kind, Note, Before, After; public int Page, Count, Pages; }
sealed class State
{
    public string Id, Title, SignTitle, SignsAs, Author, Mode, Overflow, Refused, Message; public Dictionary<string, string> Tags; public bool Styled, CanUndo, CanRedo; public string Changed;
    public (int lines, int chars, int flags)[] Pages; public int Page; public int? Offset, Anchor; public PageV[] View; public (int page, string text)[] Problems; public Suggestion[] Suggestions;
    public static State Read(JsonElement e) => new()
    {
        Id = e.S("id"), Title = e.S("title"), SignTitle = e.S("signTitle"), SignsAs = e.S("signsAs"), Author = e.S("author"), Mode = e.S("mode"), Overflow = e.S("overflow"), Refused = e.S("refused", null), Message = e.S("message", null), Tags = e.Map("tags"),
        Styled = e.B("styled"), CanUndo = e.B("canUndo"), CanRedo = e.B("canRedo"), Changed = e.TryGetProperty("changed", out var c) ? c.ToString() : "", Pages = e.A("pages").Select(p => ((int)p[0].GetDouble(), (int)p[1].GetDouble(), (int)p[2].GetDouble())).ToArray(), Page = e.I("page"),
        Offset = e.Has("offset") ? e.I("offset") : null, Anchor = e.Has("anchor") ? e.I("anchor") : null, View = PageV.Read(e), Problems = e.A("problems").Select(p => (p.I("page"), p.S("text"))).ToArray(),
        Suggestions = e.A("suggestions").Select(s => new Suggestion { Id = s.TryGetProperty("id", out var i) ? i.ToString() : "", Kind = s.S("kind"), Note = s.S("note"), Before = s.S("before"), After = s.S("after"), Page = s.I("page"), Count = s.I("count", 1), Pages = s.I("pages", 1) }).ToArray()
    };
}

/// <summary>A book as the shelf knows it.</summary>
sealed class Entry
{
    public string Id, Title, Author; public int Pages; public long Modified; public bool Broken; public Dictionary<string, string> Tags = new();
    public string Name => Title.Any(char.IsLetter) ? Title : Id;
    public string Writer => Clean(Author) is { Length: > 0 } a ? a : Tags.GetValueOrDefault("Character") is { Length: > 0 } c ? c : "";
    public string Date => Tags.GetValueOrDefault("In-game date", "");
    public static string Clean(string s) { var b = new StringBuilder(); for (int i = 0; i < s.Length; i++) if (s[i] == '§') i++; else b.Append(s[i]); return b.ToString().Trim(); }
    public static List<Entry> Read(JsonElement e) => e.A("books").Select(b => new Entry { Id = b.S("id"), Title = Clean(b.S("title")), Author = b.S("author"), Pages = b.I("pages"), Modified = b.L("modified"), Broken = b.Has("broken") && b.GetProperty("broken").ValueKind != JsonValueKind.False, Tags = b.Map("tags") }).ToList();
}

/// <summary>What the app remembers between visits. Books themselves are never touched by this.</summary>
static class Desk
{
    static JsonObject d = new(); static string file; static bool dirty;
    public static void Load() { file = Path.Combine(Engine.App, "desk.json"); try { d = JsonNode.Parse(File.ReadAllText(file)).AsObject(); } catch { d = new(); } }
    public static void Save() { if (!dirty) return; dirty = false; try { File.WriteAllText(file + ".tmp", d.ToJsonString()); File.Move(file + ".tmp", file, true); } catch { } }
    public static string S(string k, string def = "") { try { return (string)d[k] ?? def; } catch { return def; } }
    public static double N(string k, double def) { try { return d[k] is { } v ? (double)v : def; } catch { return def; } }
    public static bool B(string k, bool def) { try { return d[k] is { } v ? (bool)v : def; } catch { return def; } }
    public static void Set(string k, JsonNode v) { d[k] = v; dirty = true; }
    public static int PageOf(string id) { try { return d["at"]?[id] is { } v ? (int)v : 0; } catch { return 0; } }
    public static void SetPage(string id, int p) { if (d["at"] is not JsonObject o) d["at"] = o = new(); o[id] = p; dirty = true; }
    public static List<Entry> Shelf() { try { return Entry.Read(JsonDocument.Parse(File.ReadAllText(Path.Combine(Engine.App, "cache", "shelf.json"))).RootElement); } catch { return new(); } }
    public static void KeepShelf(string json) { try { Directory.CreateDirectory(Path.Combine(Engine.App, "cache")); File.WriteAllText(Path.Combine(Engine.App, "cache", "shelf.json"), json); } catch { } }
}
