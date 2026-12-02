#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" app/src/main/java/app/futuremagic/tts/{Router,Wave,Pcm,SpeechSession,EngineOrder,Segments}.java checks/Check.java
rustc --edition=2021 --test native/pcm.rs -o "$out/pcm_test"
"$out/pcm_test"
rustc --edition=2021 --crate-type staticlib -C panic=abort native/pcm.rs -o "$out/core.a"
cc -shared -fPIC -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" native/bridge.c "$out/core.a" -ldl -lpthread -lm -o "$out/libfuturemagic_pcm.so"
java -Djava.library.path="$out" -cp "$out" app.futuremagic.tts.Check
