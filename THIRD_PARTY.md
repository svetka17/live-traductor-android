# Исходный код и лицензии LiveTraductor

* Gradle 8.11.1, Android Gradle Plugin 8.9.2, Kotlin и Compose Compiler 2.1.20, kotlinx-coroutines 1.10.2, AndroidX Compose BOM 2025.04.01 (Material 3 и Icons Core), Activity Compose 1.10.1, Lifecycle 2.8.7 — Apache-2.0. JUnit 4.13.2 — EPL-1.0, org.json 20250107 — public domain (только тесты).
* OpenJDK 21.0.13 (GPL-2.0 с Classpath Exception), Android SDK 35 rev 2, Build Tools 35.0.0, NDK r27c (27.2.12479018) — условия Android SDK и лицензии компонентов, CMake 3.22.1 (BSD-3-Clause), Rust 1.91.1 (MIT / Apache-2.0).
* [TinyASR](https://github.com/dkaraush/tinyasr/tree/39021c5372df3d311c9968583c60331e03ab097b) 0.1.0, API 10, GPL-3.0-or-later, включая пакеты TZF и необязательную модель TinyLID (tinylid.bin.gz). [Silero VAD](https://github.com/snakers4/silero-vad) — MIT. См. также сведения об обучении и атрибуции YODAS v3 в README TinyASR.
* [voxnexus-mt.cpp v0.1.3](https://github.com/VoxNexusAI/voxnexus-mt.cpp/releases/tag/v0.1.3) включая llama.cpp и ggml — MIT, см. notices/VoxNexus.txt. Android-реализация libc++ — Apache-2.0 WITH LLVM-exception. При проектировании JNI изучен [пример Android](https://github.com/VoxNexusAI/voxnexus-mt-android/tree/9a6b28776ffc22a7da19fdbe06340201a9a7879f), MIT, см. notices/Android-example.txt. Использован подход с поиском CPU-библиотек в nativeLibraryDir. Код ASR примера, загрузчики и вывод stderr в Logcat не включены.
* Отдельные [веса перевода](https://huggingface.co/voxnexusai/VoxNexus-MT-0.6B-GGUF) требуют VoxNexus MT Community License 1.0 и Gemma Terms of Use. Условия принимает владелец аккаунта.

## Условия распространения

Приложение с включённым TinyASR распространяется по [GNU GPL версии 3](LICENSE) (GPL-3.0-only), без гарантий. Собственные условия сторонних компонентов сохраняются. Библиотека TinyASR включена статически через JNI. В APK доступны уведомления из [notices](notices), включая текст GPL, MIT и Apache с исключениями LLVM.

Каждому подписанному APK соответствует тег версии в [Releases](https://github.com/svetka17/live-traductor-android/releases). Архив `LiveTraductor-<версия>-source.tar.gz` содержит отслеживаемые Git файлы приложения со скриптами сборки и исходники использованной версии TinyASR без моделей. Файлы REVISION содержат идентификаторы коммитов. Для сборки перейдите в каталог LiveTraductor и следуйте README. Скрипт native.sh получает закреплённые версии зависимостей. При использовании собственной сборки TinyASR можно заменить каталог native-deps/tiny исходниками из архива и выполнить команды после проверки Git в native.sh. Ключ подписи не требуется для собственной отладочной сборки.

Дополнительные исходники доступны отдельно.

- [VoxNexus C API, llama.cpp и ggml, точный исходный код v0.1.3](https://github.com/VoxNexusAI/voxnexus-mt.cpp/tree/356d5e133bf24fa831c792bbe7996dfb415f37af) и [сборка движка для Android](https://github.com/VoxNexusAI/voxnexus-mt.cpp/blob/356d5e133bf24fa831c792bbe7996dfb415f37af/tools/voxnexus-mt/README.md).
- [AndroidX](https://android.googlesource.com/platform/frameworks/support/), [Kotlin](https://github.com/JetBrains/kotlin/tree/v2.1.20), [корутины](https://github.com/Kotlin/kotlinx.coroutines/tree/1.10.2), [Rust](https://github.com/rust-lang/rust/tree/1.91.1) и [LLVM libc++](https://github.com/llvm/llvm-project/tree/llvmorg-18.1.8/libcxx).

Веса не входят в APK или архив исходников. Лицензия приложения не даёт прав на распространение весов. Перед использованием VoxNexus проверьте LICENSE, NOTICE и GEMMA_TERMS на странице модели, включая ограничения коммерческого использования. См. также [условия Gemma](https://ai.google.dev/gemma/terms).

Только для дополнительных UI-тестов используются Robolectric 4.14.1 (MIT) и Compose UI Test JUnit4 1.8.0 (Apache-2.0). Для проверки на Linux нужны системный FFmpeg с Flite и открытые образцы Piper. Они не входят в APK. Контрольная сумма GGUF взята из [официального списка моделей](https://github.com/VoxNexusAI/voxnexus-mt.cpp/blob/8531fe2f33e425767f623457c1559dd0903e9e1c/tools/voxnexus-mt/mobile-bench/models.json). Ревизия весов e5c0ab2c6e19fe5964a72e528474d7a5d388b95d.
