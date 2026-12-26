package quillwright.engine;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;
import java.util.zip.*;
import net.minecraft.resource.*;
import net.minecraft.resource.metadata.ResourceMetadataSerializer;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
/** Hands Minecraft's resource loader files from the installed game or a resource pack. Only fonts and textures are listed. */
final class FilePack implements ResourcePack {
    private final String name; private final Map<String, InputSupplier<InputStream>> files = new HashMap<>(); private final List<Closeable> open = new ArrayList<>();
    FilePack(String name) { this.name = name; }
    FilePack zip(Path jar) throws IOException {
        ZipFile z = new ZipFile(jar.toFile()); open.add(z);
        z.stream().filter(e -> !e.isDirectory() && e.getName().startsWith("assets/")).forEach(e -> put(e.getName().substring(7), () -> z.getInputStream(e))); return this;
    }
    FilePack folder(Path dir) throws IOException {
        Path a = dir.resolve("assets"); if (Files.isDirectory(a)) try (var s = Files.walk(a)) { s.filter(Files::isRegularFile).forEach(f -> put(a.relativize(f).toString().replace('\\', '/'), () -> Files.newInputStream(f))); } return this;
    }
    void put(String path, InputSupplier<InputStream> in) { files.put(path, in); }
    public InputSupplier<InputStream> openRoot(String... s) { return null; }
    public InputSupplier<InputStream> open(ResourceType t, Identifier id) { return t == ResourceType.field_14188 ? files.get(id.getNamespace() + "/" + id.getPath()) : null; }
    public void findResources(ResourceType t, String ns, String prefix, ResultConsumer c) {
        String p = ns + "/" + prefix + "/"; files.forEach((k, v) -> { if (k.startsWith(p)) { Identifier id = Identifier.tryParse(ns, k.substring(ns.length() + 1)); if (id != null) c.accept(id, v); } });
    }
    public Set<String> getNamespaces(ResourceType t) { Set<String> s = new HashSet<>(); files.keySet().forEach(k -> { if (k.indexOf('/') > 0) s.add(k.substring(0, k.indexOf('/'))); }); return s; }
    public <T> T parseMetadata(ResourceMetadataSerializer<T> s) { return null; }
    public ResourcePackInfo getInfo() { return new ResourcePackInfo(name, Text.literal(name), ResourcePackSource.BUILTIN, Optional.empty()); }
    public void close() { for (Closeable c : open) try { c.close(); } catch (IOException ignored) {} }
}
