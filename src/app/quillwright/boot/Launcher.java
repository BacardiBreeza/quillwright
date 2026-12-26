package quillwright.boot;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
/** Finds the installed game and starts the app on top of it. Nothing from Minecraft is shipped with Quillwright. */
public final class Launcher {
    static final String GAME = "1.21.11";
    public static void main(String[] args) throws Exception {
        Path jar = Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI()), app = jar.getParent();
        try { start(jar, app, args); }
        catch (Throwable t) {
            Throwable c = t; while (c.getCause() != null) c = c.getCause(); StringWriter w = new StringWriter(); t.printStackTrace(new PrintWriter(w)); try { Files.writeString(app.resolve("error.log"), w.toString()); } catch (IOException ignored) {}
            String m = "Quillwright could not start.\n\n" + (c.getMessage() == null ? c.toString() : c.getMessage()) + "\n\nDetails are in error.log in the app folder."; System.err.println(m);
            if (!List.of(args).contains("--quiet")) try { javax.swing.JOptionPane.showMessageDialog(null, m, "Quillwright", javax.swing.JOptionPane.ERROR_MESSAGE); } catch (Throwable ignored) {}
            System.exit(1);
        }
    }
    private static void start(Path jar, Path app, String[] args) throws Exception {
        String home = System.getProperty("quillwright.modrinth"); if (home == null) { String ad = System.getenv("APPDATA"); home = ad == null ? "" : Path.of(ad, "ModrinthApp").toString(); }
        Path mod = Path.of(home), meta = mod.resolve("meta"); if (!Files.isDirectory(meta)) throw new FileNotFoundException("I couldn't find the Modrinth app at " + mod);
        Path cache = app.resolve("cache").resolve("client-" + GAME + ".jar");
        if (!Files.exists(cache)) {
            Path src = newest(mod.resolve("profiles"), 5, p -> p.getFileName().toString().equals("client-intermediary.jar") && p.getParent().getFileName().toString().startsWith("minecraft-" + GAME + "-"));
            if (src == null) throw new FileNotFoundException("Start your Minecraft " + GAME + " profile once in the Modrinth app, then try again. Quillwright uses the copy of the game it prepares.");
            Files.createDirectories(cache.getParent()); Path tmp = cache.resolveSibling("copying.tmp"); Files.copy(src, tmp, StandardCopyOption.REPLACE_EXISTING); Files.move(tmp, cache, StandardCopyOption.REPLACE_EXISTING);
        }
        Path ver = newest(meta.resolve("versions"), 2, p -> p.getFileName().toString().matches(java.util.regex.Pattern.quote(GAME) + "-.*\\.json")); if (ver == null) throw new FileNotFoundException("The Modrinth app has no Minecraft " + GAME + " installed.");
        String js = Files.readString(ver); List<URL> cp = new ArrayList<>(List.of(jar.toUri().toURL(), cache.toUri().toURL()));
        // Library names are "group:artifact:version[:natives]".
        var m = java.util.regex.Pattern.compile("\"name\"\\s*:\\s*\"([^\":]+):([^\":]+):([^\":]+)(?::([^\":]+))?\"").matcher(js); boolean win = System.getProperty("os.name").toLowerCase().contains("win");
        while (m.find()) {
            String nat = m.group(4); if (nat != null && !(win && nat.equals("natives-windows"))) continue;
            Path l = meta.resolve("libraries").resolve(m.group(1).replace('.', '/')).resolve(m.group(2)).resolve(m.group(3)).resolve(m.group(2) + "-" + m.group(3) + (nat == null ? "" : "-" + nat) + ".jar"); if (Files.exists(l)) cp.add(l.toUri().toURL());
        }
        String extra = System.getProperty("quillwright.natives"); if (extra != null) try (Stream<Path> s = Files.list(Path.of(extra))) { for (Path p : s.toList()) cp.add(p.toUri().toURL()); }
        var ai = java.util.regex.Pattern.compile("\"assetIndex\"\\s*:\\s*\\{[^}]*?\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(js); if (!ai.find()) throw new IOException("Unexpected version file " + ver);
        System.setProperty("sun.net.httpserver.nodelay", "true"); // answers leave at once, so typing feels immediate
        System.setProperty("log4j2.configurationFile", "quillwright-log4j.xml"); // stops the game library creating a logs folder
        System.setProperty("quillwright.app", app.toString()); System.setProperty("quillwright.client", cache.toString()); System.setProperty("quillwright.assets", meta.resolve("assets").toString());
        System.setProperty("quillwright.index", meta.resolve("assets").resolve("indexes").resolve(ai.group(1) + ".json").toString()); System.setProperty("quillwright.profiles", mod.resolve("profiles").toString());
        URLClassLoader cl = new URLClassLoader(cp.toArray(URL[]::new), ClassLoader.getPlatformClassLoader()); Thread.currentThread().setContextClassLoader(cl);
        cl.loadClass("quillwright.app.Server").getMethod("main", String[].class).invoke(null, (Object) args);
    }
    private static Path newest(Path root, int depth, java.util.function.Predicate<Path> p) throws IOException {
        if (!Files.isDirectory(root)) return null; List<Path> hit = new ArrayList<>();
        Files.walkFileTree(root, Set.of(), depth, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path f, java.nio.file.attribute.BasicFileAttributes a) { if (p.test(f)) hit.add(f); return FileVisitResult.CONTINUE; }
            @Override public FileVisitResult visitFileFailed(Path f, IOException e) { return FileVisitResult.CONTINUE; }
            @Override public FileVisitResult preVisitDirectory(Path d, java.nio.file.attribute.BasicFileAttributes a) { return Set.of("mods", "saves", "logs", "screenshots", "xaero", "config").contains(d.getFileName().toString()) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE; }
        });
        return hit.stream().max(Comparator.comparingLong(f -> f.toFile().lastModified())).orElse(null);
    }
}
