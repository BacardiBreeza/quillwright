package quillwright.mod;
import com.google.gson.*;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import org.slf4j.*;
import quillwright.core.*;
import quillwright.engine.McEngine;
public final class Quillwright implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("Quillwright");
    public static boolean enabled = true; public static Mode mode = Mode.AUTO; public static Overflow overflow = Overflow.NEW_PAGE; public static String library = "";
    private static CompletableFuture<McEngine> engine;
    private static Path config() { return FabricLoader.getInstance().getConfigDir().resolve("quillwright.json"); }
    @Override public void onInitializeClient() {
        library = Path.of(System.getProperty("user.home"), "Documents", "Quillwright", "library").toString();
        try {
            if (Files.exists(config())) {
                JsonObject o = JsonParser.parseString(Files.readString(config())).getAsJsonObject();
                if (o.has("enabled")) enabled = o.get("enabled").getAsBoolean(); if (o.has("mode")) mode = Mode.valueOf(o.get("mode").getAsString());
                if (o.has("overflow")) overflow = Overflow.valueOf(o.get("overflow").getAsString()); if (o.has("library")) library = o.get("library").getAsString();
            } else saveConfig();
        } catch (Exception e) { LOG.warn("Could not read quillwright.json, using defaults", e); }
    }
    public static void saveConfig() {
        JsonObject o = new JsonObject(); o.addProperty("enabled", enabled); o.addProperty("mode", mode.name()); o.addProperty("overflow", overflow.name()); o.addProperty("library", library);
        try { Files.writeString(config(), new GsonBuilder().setPrettyPrinting().create().toJson(o)); } catch (Exception e) { LOG.warn("Could not save quillwright.json", e); }
    }
    /** Measures with the game's normal font even when a font pack is on, because that is what other readers see. */
    public static synchronized McEngine engine() {
        if (engine == null) { long t = System.currentTimeMillis();
            engine = CompletableFuture.supplyAsync(() -> { try { return new McEngine(List.of(MinecraftClient.getInstance().getDefaultResourcePack()), "Minecraft", false, false); } catch (Exception e) { throw new RuntimeException(e); } });
            engine.thenAccept(e -> LOG.info("Book layout ready in {} ms", System.currentTimeMillis() - t)); }
        return engine.join();
    }
    public static BookFile files() throws java.io.IOException { return new BookFile(Path.of(library)); }
}
