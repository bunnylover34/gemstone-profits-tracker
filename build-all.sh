#!/usr/bin/env bash
# Builds one jar per supported Minecraft version into dist/.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf dist && mkdir -p dist
for f in versions/*.properties; do
    mc="$(basename "$f" .properties)"
    echo "==> Building for Minecraft $mc"
    ./gradlew build -Pmc="$mc"
    cp build/libs/gemstone-profit-comparison-*+"$mc".jar dist/
done
ls -l dist
