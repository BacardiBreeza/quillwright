# Building

| Folder | What it is |
| --- | --- |
| `src/core` | Pages, layouts, lettering and photo art. Plain Java, used by both the app and the mod |
| `src/app` | The page engine that runs beside the desktop app |
| `src/engine` | Measures and draws text with the game's own code |
| `src/mod` | The Fabric mod |
| `src/mcp` | Lets Claude read books and suggest changes |
| `desktop` | The Windows app (C#, WPF, .NET 10) |
| `prebuilt` | `src/engine` and `src/mod`, already compiled and mapped to the game |

**Page engine and mod:** `./build-jars.sh <client-1.21.11.jar> <gson.jar>`, with Java 21. This compiles `src/core` and `src/app`, and takes the classes that talk to the game from `prebuilt`. If you change `src/engine` or `src/mod`, those have to be compiled against Yarn-named Minecraft and remapped to intermediary first. There is no script for that here yet.

**Desktop app:** `dotnet build desktop/Quillwright.csproj -c Release` with the .NET 10 SDK, on Windows.

The desktop app has an optional Alchemy screen. It needs `desktop/assets/alchemy.json`, which isn't included. Without that file the screen is hidden.
