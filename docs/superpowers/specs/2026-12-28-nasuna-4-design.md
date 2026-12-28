# NASUNA 4.0 — Documento de design

## Intenção

Transformar o NASUNA Fila em um aplicativo Android instalável, estável e funcional,
preservando a identidade visual original e evoluindo a fila de downloads diretos para uma
experiência completa: identificação de plataformas, prévia de faixas, resolução de links
Spotify por metadados públicos + correspondência em fonte autorizada, fila persistente em
segundo plano, biblioteca local e ajustes.

## Metas

- APK instalável (Android 10+, ARM64) compilado e assinado localmente; CI Gradle para
  `testDebugUnitTest`, `lintDebug` e `assembleDebug`.
- Links diretos HTTPS e listas M3U/M3U8 com download real, retomada, cancelamento,
  repetição com backoff, verificação de integridade e prevenção de duplicatas.
- Metadados Spotify (faixa/álbum/playlist) via embed público; `AudioSourceResolver` com
  pontuação por título, artista, duração, ISRC e versão; correspondência ambígua bloqueada.
- Internet Archive como fonte autorizada de candidatos e download.
- Interface única consistente (Início, Fila, Biblioteca, Ajustes), acessível, responsiva,
  com a identidade NASUNA.
- Testes unitários JVM para toda a lógica pura; documentação de arquitetura e limitações.

## Não-metas

- Não contornar DRM, autenticação, CAPTCHA ou termos de serviço.
- Não alegar suporte/extrator para plataformas que não tenham provedor funcional nesta build.
- Não reescrever a interface original nem substituir por UI genérica.
- Não embarcar Python/yt-dlp/FFmpeg.

## Abordagens consideradas

1. **WebView local + Java puro (escolhida):** mantém a interface HTML/CSS/JS original,
   zero dependências externas em runtime, compila com `javac`/`aapt`/`d8` local e Gradle CI.
   Permite lógica pura testável na JVM.
2. **Jetpack Compose + Kotlin:** mais moderno, porém exigiria reescrever a UI e baixar
   muitas dependências Gradle/AndroidX; arriscado no ambiente Termux sem SDK Gradle local.
3. **Embutir Python/yt-dlp/FFmpeg:** cobriria mais plataformas, mas os binários não estão
   no repositório, aumentariam muito o APK e teriam questões de licença/manutenção; o
   próprio pedido pede evitar Python embarcado.

## Decisões técnicas

- Fila em `SharedPreferences` JSON privada; serviço `Fila` em foreground (`dataSync`).
- Downloads em arquivo `.part` privado para retomada via `Range`; finalização via MediaStore
  (`Music/NASUNA` ou `Download/NASUNA`) ou pasta do app.
- `Http` centraliza validações de URL/redirecionamento e leitura limitada.
- `Fila.stateJson()` expõe fila, biblioteca, ajustes e resultado da resolução para a UI por
  polling leve (600 ms) — mesmo padrão já usado pelo projeto.
- JSON próprio (`Json`) evita dependência `org.json` nos testes JVM.
- ID3v2.3 próprio para MP3; formatos não MP3 preservam os bytes originais.
- CI: workflow `NASUNA Fila` com testes, lint, build, verificação e upload do APK.

## O que fica para o construtor

Detalhes de implementação de cada classe, telas e testes estão no plano
`docs/superpowers/plans/2026-12-28-nasuna-4.md` e em `docs/architecture.md`.
