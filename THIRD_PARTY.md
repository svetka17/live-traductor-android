# Компоненты личной сборки

* Gradle 8.11.1, Android Gradle Plugin 8.9.2, Kotlin и Compose Compiler 2.1.20, kotlinx-coroutines 1.10.2, AndroidX Compose BOM 2025.04.01 (Material 3 и Icons Core), Activity Compose 1.10.1, Lifecycle 2.8.7 — Apache-2.0. JUnit 4.13.2 — EPL-1.0, org.json 20250107 — public domain (только тесты).
* OpenJDK 21.0.13 (GPL-2.0 с Classpath Exception), Android SDK 35 rev 2, Build Tools 35.0.0, NDK r27c (27.2.12479018) — условия Android SDK и лицензии компонентов, CMake 3.22.1 (BSD-3-Clause), Rust 1.91.1 (MIT / Apache-2.0).
* [TinyASR](https://github.com/dkaraush/tinyasr/tree/39021c5372df3d311c9968583c60331e03ab097b) 0.1.0, API 10, GPL-3.0-or-later, включая пакеты TZF. [Silero VAD](https://github.com/snakers4/silero-vad) — MIT. См. также сведения об обучении и атрибуции YODAS v3 в README TinyASR.
* [voxnexus-mt.cpp v0.1.3](https://github.com/VoxNexusAI/voxnexus-mt.cpp/releases/tag/v0.1.3) включая llama.cpp и ggml — MIT, см. notices/VoxNexus.txt. Android-реализация libc++ — Apache-2.0 WITH LLVM-exception. При проектировании JNI изучен [пример Android](https://github.com/VoxNexusAI/voxnexus-mt-android/tree/9a6b28776ffc22a7da19fdbe06340201a9a7879f), MIT, см. notices/Android-example.txt. Использован подход с поиском CPU-библиотек в nativeLibraryDir. Код ASR примера, загрузчики и вывод stderr в Logcat не включены.
* Отдельные [веса перевода](https://huggingface.co/voxnexusai/VoxNexus-MT-0.6B-GGUF) требуют VoxNexus MT Community License 1.0 и Gemma Terms of Use. Условия принимает владелец аккаунта.

Только для личной разработки. Перед любым распространением проверить совместимость лицензий, обязанности по предоставлению исходников GPL, атрибуцию и условия моделей. Веса в приложение не входят.
