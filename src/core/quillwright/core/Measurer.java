package quillwright.core;
import java.util.List;
/** Line breaking, always answered by Minecraft's own code (offline in the engine, live in the mod). */
public interface Measurer {
    int MAX_LINES = 14, MAX_CHARS = 1024, MAX_PAGES = 100, WIDTH = 114;
    /** Lines as the game's book editor lays them out: {start, end} offsets into text. */
    List<int[]> lines(String text);
    /** The larger of the line counts used by the game's editing screen and its reading screen. */
    int lineCount(String text);
    /** Pixels a run of text takes up. */
    float width(String text);
    default boolean fits(String text) { return text.length() <= MAX_CHARS && lineCount(text) <= MAX_LINES; }
}
