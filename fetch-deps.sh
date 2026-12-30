#!/usr/bin/env bash
# This app has no binary libraries: pure Java against the Android SDK
# only, and its launcher icon is a text VectorDrawable/adaptive icon.
# Nothing is fetched; the script exists so every project builds the
# same way (./build.sh runs it) and so the excluded binaries are
# documented in one place: the old per-density launcher PNGs were
# replaced by res/drawable/ic_launcher_*.xml +
# res/mipmap-anydpi-v26/ic_launcher*.xml, so nothing needs restoring.
set -euo pipefail
echo "No binary dependencies to fetch."
