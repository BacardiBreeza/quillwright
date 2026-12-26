#!/bin/sh
# Builds the page engine and the mod into dist/.
# Usage: build-jars.sh <client-1.21.11.jar> <gson.jar>
# Quillwright copies the client jar into app/cache the first time it starts. Gson comes with the game, in the Modrinth app's libraries.
set -e
cd "$(dirname "$0")"; rm -rf out dist; mkdir -p out/app/web out/mod dist
(cd out/app && jar xf ../../prebuilt/game-classes.jar quillwright/engine); (cd out/mod && jar xf ../../prebuilt/game-classes.jar quillwright)
rm -rf out/app/META-INF out/mod/META-INF
javac -proc:none --release 21 -Xlint:-options -cp "out/app:$1:$2" -d out/app src/core/quillwright/core/*.java $(find src/app -name '*.java')
cp src/web/index.html out/app/web/; cp src/app-res/* out/app/; cp -r src/core-res/* out/app/
jar cfe dist/quillwright.jar quillwright.boot.Launcher -C out/app .
javac -proc:none --release 21 -Xlint:-options -cp "$1:$2" -d out/mod src/core/quillwright/core/*.java
cp src/mod-res/* out/mod/; cp -r src/core-res/* out/mod/
jar cf "dist/quillwright-0.5.0+mc1.21.11.jar" -C out/mod .
ls dist
