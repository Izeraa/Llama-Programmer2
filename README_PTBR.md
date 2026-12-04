# Llama Programmer

Aplicativo Android nativo focado nas duas funções principais de inferência local extraídas do **WaylandDroid** (sem overhead de PRoot e sem compositor Wayland/Wine, que ficou no **WineDroid**):

1. **Iniciar modelos `.llamafile` / `.gguf` baixados e expor na rede (LAN)** em velocidade nativa ARM64 (via `llama-server` nativo no Termux ou `sh ./modelo.llamafile --server` direto em 2º plano), com `WakeLock`, `WifiLock`, encaminhador TCP `0.0.0.0:<porta> -> 127.0.0.1:<porta>` e detecção automática de IP + porta.
2. **Baixar modelos e empacotar** (18 presets Qwen 2.5 Coder, Qwen 3, Llama 3.2, Gemma 3, SmolLM2, DeepSeek Coder, SD-Turbo q4_0/q8_0 ou URL personalizada) com retomada HTTP `Range`, verificação de espaço livre (`StatFs`) e empacotamento automático com `llamafile-0.10.6` + `zipalign` + `.args`.

> **Por que sem PRoot?** O PRoot intercepta chamadas de sistema com `ptrace`, reduzindo a taxa de tokens/s durante carregamento `mmap` e inferência. No Llama Programmer a execução padrão usa binário nativo Bionic/ARM64 (`llama-server` no Termux ou `.llamafile` direto).

## Estrutura

- `:app` — `LlamaProgrammerActivity`, `LlamaProgrammerService` (daemon + WakeLock + encaminhador TCP LAN) e `EndpointDetector` (detecção nativa de IP LAN e `/proc/net/tcp`).
- `:common-core` — contratos HTTP OpenAI-compatível (`LlamaServerContract`) e catálogo compartilhado de modelos (`ModelCatalog`).

## Grifo Agent

O **Grifo Agent** (projeto Rust independente no PC/Linux) conecta-se ao servidor HTTP deste APK (`/health`, `/v1/models`, `/v1/chat/completions`) pela rede local (LAN) ou via `adb forward`.

## Build

Requer JDK 17, Gradle 8.10.2 e Android SDK 35 (`gradle :app:assembleDebug`). O workflow `.github/workflows/build-apk.yml` gera o `app-debug.apk` automaticamente no GitHub Actions.
