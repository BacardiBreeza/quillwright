using System.Runtime.InteropServices;
namespace Quill;

static class Program
{
    public const string Version = "1.4"; public static string[] Files = Array.Empty<string>(); public static int WakeMsg; static readonly Stopwatch clock = Stopwatch.StartNew(); static bool timing;
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int RegisterWindowMessageW(string s); [DllImport("user32.dll")] static extern bool PostMessageW(IntPtr h, int m, IntPtr w, IntPtr l); [DllImport("user32.dll")] static extern bool AllowSetForegroundWindow(int p);
    public static void Log(Exception e) { try { File.AppendAllText(Path.Combine(Engine.App ?? AppContext.BaseDirectory, "quillwright-app.log"), $"{DateTime.Now:s} {e}\n\n"); } catch { } }
    /// <summary>Only in a development copy: notes each time the window stops answering, for how long, and how busy the program was meanwhile.</summary>
    static void Watch(Dispatcher d)
    {
        var file = Path.Combine(Engine.App, "stalls.log"); var me = Process.GetCurrentProcess(); void note(string s) { try { File.AppendAllText(file, $"{DateTime.Now:HH:mm:ss.fff} {s}\n"); } catch { } }
        note("started"); new System.Threading.Thread(() =>
        {
            while (!d.HasShutdownStarted)
            {
                System.Threading.Thread.Sleep(250); var t = Stopwatch.StartNew(); me.Refresh(); var busy = me.TotalProcessorTime; var op = d.InvokeAsync(() => { }, DispatcherPriority.Input); if (op.Wait(TimeSpan.FromMilliseconds(600)) == DispatcherOperationStatus.Completed) continue;
                if (d.HasShutdownStarted) return; bool reader = System.Windows.Automation.Peers.AutomationPeer.ListenerExists(System.Windows.Automation.Peers.AutomationEvents.StructureChanged); note($"stopped answering, last asked the engine for {Engine.Last}, screen reader or remote control listening: {reader}"); op.Wait(); me.Refresh(); note($"answering again after {t.ElapsedMilliseconds} ms, used {(me.TotalProcessorTime - busy).TotalMilliseconds:F0} ms of processor");
            }
        }) { IsBackground = true, Name = "watch" }.Start();
    }
    public static void Mark(string s) { if (timing) Console.WriteLine($"{s} {(DateTime.Now - Process.GetCurrentProcess().StartTime).TotalMilliseconds:F0} ms, own clock {clock.ElapsedMilliseconds}"); }
    public static void Tick(string op, long a, long b) { if (timing) Console.WriteLine($"{op}: engine {a * 1000.0 / Stopwatch.Frequency:F1} ms, drawing {b * 1000.0 / Stopwatch.Frequency:F1} ms"); }
    [STAThread]
    static int Main(string[] args)
    {
        // The program sits in Quillwright\app\desktop and the books in Quillwright\library.
        var here = new DirectoryInfo(AppContext.BaseDirectory.TrimEnd('\\', '/')); Engine.App = here.Parent?.FullName ?? here.FullName; Engine.Home = here.Parent?.Parent?.FullName ?? Engine.App; if (Environment.GetEnvironmentVariable("QUILL_APP") is { Length: > 0 } t) Engine.App = t; timing = args.Contains("--time"); bool soft = args.Contains("--soft"); Files = args.Where(a => !a.StartsWith("--") && File.Exists(a)).ToArray();
        WakeMsg = RegisterWindowMessageW("Quillwright.Wake" + Engine.Port.Value); using var one = new System.Threading.Mutex(true, "Quillwright.Desktop" + Engine.Port.Value, out bool first); if (!first && Files.Length == 0) { AllowSetForegroundWindow(-1); PostMessageW(0xffff, WakeMsg, 0, 0); return 0; }
        AppDomain.CurrentDomain.UnhandledException += (_, e) => Log(e.ExceptionObject as Exception ?? new Exception("unknown")); if (soft) RenderOptions.ProcessRenderMode = System.Windows.Interop.RenderMode.SoftwareOnly;
        try
        {
            var app = new Application { ShutdownMode = ShutdownMode.OnMainWindowClose }; app.DispatcherUnhandledException += (_, e) => { Log(e.Exception); e.Handled = true; (app.MainWindow as Shell)?.Toast("Something went wrong, but your book is safe. " + e.Exception.Message); };
            ToolTipService.ShowDurationProperty.OverrideMetadata(typeof(DependencyObject), new FrameworkPropertyMetadata(7000)); Desk.Load(); Light.Motion = Desk.S("motion", !SystemParameters.ClientAreaAnimation ? "off" : soft || RenderCapability.Tier >> 16 > 0 ? "full" : "calm"); Engine.Font = Desk.S("font", "Minecraft"); T.Load(); Mark("look");
#if CHECK
            if (args.Contains("--check")) { app.Startup += async (_, _) => { try { await Check.Run(); } catch (Exception e) { Console.WriteLine(e); } app.Shutdown(); }; return app.Run(); }
#endif
            var w = new Shell(); app.MainWindow = w; Mark("built"); w.ContentRendered += (_, _) => { Mark("shown"); w.Begin(); }; if (File.Exists(Path.Combine(Engine.App, "port.txt"))) Watch(app.Dispatcher); w.Show(); return app.Run();
        }
        catch (Exception e) { Log(e); MessageBox.Show("Quillwright could not start.\n\n" + e.Message + "\n\nDetails are in app\\quillwright-app.log.", "Quillwright"); return 1; }
    }
}
