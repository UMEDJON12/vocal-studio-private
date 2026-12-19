#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
javac -encoding UTF-8 -d "$tmp" app/src/main/java/tj/vocalstudio/{Dsp,Pcm,Calibration,Take,Mastering}.java tests/DspTest.java tests/UpgradeTest.java tests/TakeTest.java tests/StudioTest.java tests/LivePreviewTest.java
java -cp "$tmp" tj.vocalstudio.DspTest
java -cp "$tmp" tj.vocalstudio.UpgradeTest
java -cp "$tmp" tj.vocalstudio.TakeTest
java -cp "$tmp" tj.vocalstudio.StudioTest

java -cp "$tmp" tj.vocalstudio.LivePreviewTest
