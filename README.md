# NASUNA 4.0

Aplicativo Android para baixar áudio de fontes permitidas, com fila persistente em segundo
plano, prévia de faixas, biblioteca local e a identidade visual original do NASUNA (roxo
escuro, rosa `#ff5fc8`, ciano `#85f6ff`, marca vetorial e pixels caindo).

> **Estado:** código Android Java (sem dependências em runtime), testes unitários JVM (31 testes),
> workflow de CI e APK de desenvolvimento assinado localmente. O APK local usa uma chave de
> desenvolvimento; não é uma assinatura de produção. O teste em aparelho/emulador não foi
> executado neste ambiente (veja `docs/RELATORIO-TESTES.md`).

## Recursos

- **Links diretos HTTPS** de MP3, M4A, AAC, Opus, OGG, FLAC e WAV (download real, sem
  conversão fictícia).
- **Listas M3U/M3U8** por URL HTTPS ou texto M3U colado no fluxo de resolução.
- **Internet Archive**: itens públicos (`archive.org/details/...`) têm arquivos de áudio
  listados para seleção e download real.
- **Spotify**: faixa, álbum ou playlist via página pública de embed (sem login, sem DRM).
  O NASUNA não exporta áudio do Spotify; ele usa os metadados públicos e procura uma
  gravação compatível em fonte autorizada (Internet Archive) com `AudioSourceResolver`.
  Correspondência ambígua ou com versão divergente (cover/remix/ao vivo etc.) não é
  baixada automaticamente; o usuário escolhe um candidato na prévia.
- **Reconhecidos, mas sem extração nesta build:** YouTube, YouTube Music, SoundCloud,
  Bandcamp e Jamendo. O app informa isso claramente e não simula download.
- **Fila persistente**: downloads individuais ou em lote, concorrência configurável (1–4),
  progresso, pausa/retomada, cancelamento por item ou total, repetição com backoff
  exponencial, retomada via `Range` quando o servidor suporta, prevenção de duplicatas.
- **Background Android**: `ForegroundService` `dataSync` com notificações de progresso e
  de conclusão; fila e biblioteca sobrevivem ao fechamento do app.
- **Integridade e segurança**: somente HTTPS, bloqueio de redirecionamentos para hosts
  privados/loopback/link-local em cada salto, limite de redirecionamentos, validação de
  tipo/assinatura mágica do áudio, tamanho, `Content-MD5` quando presente e SHA-256.
  Nomes de arquivo são sanitizados; nenhum Python/yt-dlp/FFmpeg é embutido.
- **Organização automática** via MediaStore em `Music/NASUNA` ou `Download/NASUNA`, sem
  permissão de armazenamento em Android 10+.
- **Metadados**: MP3 recebe ID3v2.3 (título, artista, álbum, ano, faixa, ISRC e capa quando
  disponível) e a coleção de áudio do MediaStore recebe os campos de áudio. Os demais
  formatos preservam os bytes/tags originais.
- **Interface**: SPA local única com Início, Fila, Biblioteca e Ajustes, mantendo o cartão,
  as cores, o logo vetorial e a animação de pixels do NASUNA; inclui reconhecimento de
  links, prévia com capa, seleção/candidatos, acessibilidade por teclado e movimento
  reduzido.

## Estrutura

- `native/src/main/java/br/vitor/nasuna/fila/` — código Android e lógica pura.
  - `MainActivity`, `Fila`: Activity/WebView e serviço em primeiro plano.
  - `QueueStore`, `QueueItem`: fila/biblioteca/ajustes persistidos.
  - `Resolver`, `LinkResolver`, `M3uParser`: classificação e resolução de links.
  - `SpotifyMetadata`, `ArchiveSource`, `AudioSourceResolver`: metadados e correspondência.
  - `Http`, `HttpFileDownloader`, `UrlPolicy`, `AudioIdentifiers`, `FileNames`: rede,
    download retomável, integridade e sanitização.
  - `Json`, `Id3Tag`, `TrackMeta`: utilitários sem dependências externas.
- `native/src/main/assets/index.html` — interface NASUNA 4.0.
- `native/src/main/res/` — ícones/recursos originais e tema.
- `native/src/test/java/` — testes JUnit 4 da lógica pura (31 testes).
- `native/build-local.sh` — build local (javac + d8 + aapt + zipalign + apksigner).
- `.github/workflows/fila.yml` — CI: `testDebugUnitTest`, `lintDebug`, `assembleDebug`,
  verificação e upload do APK.
- `docs/architecture.md`, `docs/RELATORIO-TESTES.md` — arquitetura e evidências técnicas.
- `app/` — material legado da versão 3.1 mantido como referência histórica (não é usado
  pelo build nativo 4.0).

## Compilar e testar

### Localmente (Termux/JDK + ferramentas Android, sem Gradle)

```bash
./native/build-local.sh
```

O script compila os fontes contra `android.jar`, executa os testes JUnit, empacota o DEX,
compila recursos com `aapt`, assina e verifica o APK, gerando `NASUNA-4.0.apk` na raiz do
repositório. Variáveis opcionais: `ANDROID_JAR`, `D8_JAR`, `APKSIGNER_JAR`, `JUNIT_JARS`,
`APK_OUT`. A chave de desenvolvimento fica em `native/build/keystore/` (ignorada pelo git).

### Com Gradle / CI

```bash
gradle -p native testDebugUnitTest
gradle -p native lintDebug
gradle -p native assembleDebug
```

O APK de debug fica em `native/build/outputs/apk/debug/`. O workflow
`.github/workflows/fila.yml` executa esses três comandos em Ubuntu com JDK 17 e Gradle
8.10.2, verifica o APK gerado e publica o artefato e os relatórios.

## Instalação

1. Baixe o artefato `NASUNA-4.0.apk` (build local) ou o APK de debug gerado pelo CI.
2. No Android 10+ (API 29+), permita a instalação de fontes desconhecidas para o app de
   arquivos/navegador e toque no APK.
3. Como a assinatura é de desenvolvimento, se existir uma instalação anterior com outra
   chave será necessário desinstalá-la antes.
4. Ao abrir, permita notificações (Android 13+) para ver o progresso/conclusão. O app não
   pede permissão de armazenamento: usa o MediaStore.

Via ADB (se disponível em sua máquina):

```bash
adb install -r NASUNA-4.0.apk
```

## Limitações honestas desta build

- Não há extração de streams de YouTube, YouTube Music, SoundCloud, Bandcamp ou Jamendo.
- A correspondência Spotify depende de metadados públicos e de candidato compatível no
  Internet Archive; sem candidato confiável nada é baixado automaticamente.
- Tags ID3v2.3 são embutidas apenas em MP3; M4A/AAC/Opus/OGG/FLAC/WAV não recebem escrita
  de tags nesta versão (os bytes originais são preservados).
- Letras não são baixadas nem embutidas.
- As imagens pessoais `fundo.jpg`/`logo.jpg` não existem no repositório público; a interface
  usa o fundo em gradiente, a marca vetorial e os pixels animados originais.
- O APK local foi verificado estaticamente (assinatura, badging, conteúdo, testes JVM e
  smoke real de rede/download), mas **não foi instalado/executado em aparelho** neste
  ambiente por ausência de `adb`/emulador. O lint e o build Gradle também não puderam ser
  executados localmente por ausência do toolchain Gradle/SDK completo; estão configurados
  no workflow de CI.
- O push para o GitHub e a execução do workflow dependem de credenciais ausentes neste
  ambiente; veja o relatório de testes.

## Licenças e direitos

Código e elementos vetoriais originais sob GPL-3.0, conforme `LICENSE`. Use os recursos de
download apenas para conteúdo cuja cópia local é permitida, respeitando os termos de cada
serviço. O material legado em `app/` e os documentos `LEIAME.txt`/`MELHORIAS.md` referem-se
à versão 3.1.
