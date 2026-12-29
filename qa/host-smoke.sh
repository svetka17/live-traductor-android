#!/usr/bin/env bash
# Linux x86_64, after scripts/native.sh and ./gradlew testDebugUnitTest.
# Supply an external folder containing the three uncompressed TinyASR files.
set -euo pipefail
models=$(realpath "${1:?pass the folder with .tzf and .onnx files}")
cd "$(dirname "$0")/.."
root=$PWD
cache=${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1
tiny=$root/native-deps/tiny
cargo build --manifest-path "$tiny/Cargo.toml" --release --features c-api --offline
mkdir -p native-deps/host
cd native-deps/host
mt=$PWD/voxnexus-mt-v0.1.3-linux-x64
if [[ ! -f linux.tar.gz ]]; then
    curl -fsSL --retry 2 "https://github.com/VoxNexusAI/voxnexus-mt.cpp/releases/download/v0.1.3/${mt##*/}.tar.gz" -o linux.tar.gz
fi
echo 'd16ee2ed89a7dd972f18867cdf6d1ce23b58edc0077b6830692a6b3ed2c5d483  linux.tar.gz' | sha256sum -c -
tar xf linux.tar.gz
gcc -fPIC -shared -O2 -Wl,-z,defs -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    -I"$tiny/include" -I"$mt/include" "$root/app/src/main/cpp/live.c" "$tiny/target/release/libtinyasr.a" \
    -L"$mt/lib" -lvoxnexus-mt -lggml -lm -ldl -lpthread -o liblive.so
export LD_LIBRARY_PATH="$mt/lib"
export CLASSPATH=.:$root/app/build/tmp/kotlin-classes/debug:$(find "$cache" -name kotlin-stdlib-2.1.20.jar -print -quit):$(find "$cache" -name json-20250107.jar -print -quit)
javac -d . "$root/qa/Smoke.java"
run_smoke() {
    java -Xcheck:jni -Djava.library.path=. io.github.svetka17.livetraductor.Smoke \
        "$models/$1.tzf" "$models/silero_vad.onnx" "${@:2}"
}
head -c 640000 /dev/zero | run_smoke en-es-it-pt es silence
ffmpeg -loglevel error -f lavfi -i "flite=text='The interview starts at a quarter past twelve':voice=slt" \
    -af apad=pad_dur=3 -ar 16000 -ac 1 -f f32le - | run_smoke en-es-it-pt en
for spec in es/es_ES/davefx/medium ru/ru_RU/irina/medium en/en_GB/alba/medium; do
    lang=${spec:0:2}
    pack=en-es-it-pt
    if [[ "$lang" = ru ]]; then pack=en-ru-uk; fi
    curl -fsSL "https://huggingface.co/rhasspy/piper-voices/resolve/main/$spec/samples/speaker_0.mp3" \
        | ffmpeg -loglevel error -i - -af apad=pad_dur=3 -ar 16000 -ac 1 -f f32le - | run_smoke "$pack" "$lang"
done

# Optional bilingual test. No recordings or transcripts are written to the project.
if [[ -f "$models/tinylid.bin" ]]; then
    javac -d . "$root/qa/TurnsSmoke.java"
    declare -A voices=([ES]=es/es_ES/davefx/medium [RU]=ru/ru_RU/irina/medium [EN]=en/en_GB/alba/medium)
    for pair in ES,RU RU,EN EN,ES; do
        a=${pair%,*}
        b=${pair#*,}
        for lang in "$a" "$b"; do
            curl -fsSL "https://huggingface.co/rhasspy/piper-voices/resolve/main/${voices[$lang]}/samples/speaker_0.mp3" \
                | ffmpeg -loglevel error -i - -af apad=pad_dur=2 -ar 16000 -ac 1 -f f32le -
        done | java -Xcheck:jni -Djava.library.path=. io.github.svetka17.livetraductor.TurnsSmoke "$models" "$a" "$b"
    done
    # Short Russian reply after silence, Spanish selected as the initial source.
    curl -fsSL "https://huggingface.co/rhasspy/piper-voices/resolve/main/${voices[RU]}/samples/speaker_0.mp3" \
        | ffmpeg -loglevel error -i - -af 'atrim=duration=1.6,adelay=600:all=1,apad=pad_dur=1.5' -ar 16000 -ac 1 -f f32le - \
        | java -Xcheck:jni -Djava.library.path=. io.github.svetka17.livetraductor.TurnsSmoke "$models" ES RU RU
fi
