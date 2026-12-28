# NASUNA 4.0 — Relatório técnico de testes e verificação

Para a edição atual, veja [NASUNA 4.1](NASUNA-4.1.md#verificação).

Data: 2026-12-28
Branch: `nasuna-fila-34`
Commit base: `a1d4d9dc443e3065ca718844652dccb8b7d89772` (repositório original)
Remote: `https://github.com/nasuna-nakusa/Nazuna.git`

Este relatório separa **o que foi realmente executado e comprovado** do que **não foi
executado** neste ambiente (Termux/Android, sem Gradle, sem Android SDK completo, sem
`adb`/aparelho e sem credenciais de push). Nenhum resultado abaixo foi simulado.

## 1. Ambiente de verificação

| Item | Valor / estado |
|---|---|
| Sistema | Termux em Android (arm64) |
| JDK | OpenJDK 17.0.21.1 (runtime e `javac` locais via ambiente extraído) |
| Android `android.jar` | plataforma API 36 local (`~/android-local/build/android.jar`), usada só para compilar/empacotar |
| Build tools locais | `aapt` v0.2-android-16.0.0_r4, `zipalign`, `d8` (R8), `apksigner` 0.9, `keytool` |
| JUnit | 4.13.2 + hamcrest-core 1.3 (apenas testes) |
| Gradle / Android Gradle Plugin | **ausentes localmente** — não foi possível executar `testDebugUnitTest`/`lintDebug`/`assembleDebug` via Gradle neste ambiente |
| `adb` / aparelho / emulador | **ausentes** — não houve instalação nem execução em Android real |
| Credenciais GitHub (`gh`, token, credential helper) | **ausentes** — nada foi enviado ao GitHub e o workflow de CI ainda não foi executado |
| Confiança TLS do JDK local | truststore do Termux incompleto; os smokes JVM usaram `~/nasuna-smoke/truststore.p12` apenas para validar os certificados públicos no host local. No Android vale o truststore do sistema. |
| Imagens pessoais `fundo.jpg` / `logo.jpg` | ausentes no repositório público; a UI usa os gradientes, a marca vetorial SVG e os pixels animados originais |

O script `native/build-local.sh` foi criado para compilar, testar, assinar e verificar o APK
sem Gradle, usando as ferramentas disponíveis. O build Gradle oficial permanece configurado
em `native/build.gradle` e no workflow `.github/workflows/fila.yml`.

## 2. Testes automatizados JVM (executados)

Comando (executado várias vezes, a última após todas as correções de código):

```bash
cd ~/Nazuna && ./native/build-local.sh
```

Saída relevante da última execução:

```
JUnit version 4.13.2
...............................
Time: 1.738

OK (31 tests)
```

Distribuição:

- `CoreLogicTest` — **9 testes**: JSON round-trip/unicode/truncado; classificação de
  plataformas e áudio direto; ID Spotify e canonicalização de URL (incluindo preservação
  de query assinada e remoção de `utm_`/`si`/`feature`); M3U com metadados, URLs relativas
  e bloqueio de hosts privados; sanitização/deduplicação de nomes (`+` literal em URL e
  `%20`); `QueueStore.isDownloadableUrl` (áudio direto e `/download/` de áudio do
  Archive, rejeitando HTTP, página de detalhes, imagem, HTML, Spotify, `javascript:`);
  bloqueio de hosts/IPs privados literais; bloqueio de IPv4 mapeado em IPv6.
- `MatchingAndMetadataTest` — **10 testes**: correspondência exata confiável; cover/remix
  rejeitado para original; candidatos ambíguos bloqueiam download automático; duração/ISRC
  reduzem confiança; parsing de embed Spotify (faixa e playlist); parsing de busca e
  arquivos do Internet Archive; construção de ID3v2.3 com capa; substituição de tag ID3
  existente preservando os bytes de áudio e sem empilhar cabeçalhos; extensões/magic
  (MP3, M4A, OGG/Opus, FLAC, WAV, AAC, rejeição de HTML/dados inválidos).
- `DownloadCoreTest` — **12 testes**: parsing de `Content-Range`; política de backoff e
  `Retry-After`; retomada real via `Range` em servidor local; reinício quando o servidor
  ignora `Range`; nova tentativa após HTTP 500; rejeição de HTML disfarçado de áudio;
  `Content-MD5` válido e corrompido; bloqueio de redirecionamento para host não
  permitido/HTTP/loopback/privado; `416` com `.part` maior que o remoto reinicia do zero;
  `Content-Type` de M3U permitido em metadados e áudio/vídeo bloqueado; round-trip de
  `QueueItem`; `Resolver.resolveSync` sem rede (M3U colada, link direto e YouTube
  reconhecido como não suportado).

Observação: `QueueStore` (depende de `android.content.Context`), `Fila` (serviço) e
`MainActivity` (WebView/MediaStore/notificações) **não têm testes instrumentados** neste
relatório; sua lógica de estado foi compilada e revisada, mas depende de execução em
aparelho/emulador.

## 3. Build local e APK (executado)

`./native/build-local.sh` executa: `javac` (Java 8) → JUnit → `d8 --min-api 29` →
`aapt` (manifesto temporário com `package`, recursos e assets) → `zipalign -f 4` →
`apksigner` (v3) → `apksigner verify --verbose --print-certs` → `aapt dump badging` →
`sha256sum`.

Evidências da última execução:

```
APK: /data/data/com.termux/files/home/Nazuna/NASUNA-4.0.apk
430d4ed141d0fa9417217577d1937cae33896655b592981b304402c1b0496fc6  NASUNA-4.0.apk
```

- Tamanho: 82.499 bytes (81 KiB).
- Assinatura: `Verifies`; **APK Signature Scheme v3: true** (v1/v2: false; `apksigner`
  local 0.9 gerou apenas bloco v3). `minSdk 29` (Android 10) aceita v3, portanto o APK é
  instalável em Android 10+. É uma **chave de desenvolvimento** gerada localmente em
  `native/build/keystore/` (ignorada pelo git), não uma chave de produção.
- Certificado v3: `CN=NASUNA 4.0 Debug, O=NASUNA, C=BR`; SHA-256
  `d38099af620e446a8945f40535784c327692831c139ade55214ae147757cff36`.
- `zipalign -c -v 4`: `Verification successful`.
- Conteúdo do APK: `AndroidManifest.xml`, `classes.dex`, `assets/index.html`,
  `res/drawable/icone_background.xml`, `res/drawable/icone_foreground.xml`,
  `res/mipmap-anydpi-v21/icone.xml`, `res/mipmap-anydpi-v26/icone.xml`,
  `resources.arsc` (8 arquivos).
- Badging: `package: name='br.vitor.nasuna.fila' versionCode='40' versionName='4.0'`;
  `sdkVersion:'29'`; `targetSdkVersion:'35'`; permissões `INTERNET`,
  `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`;
  `application-label:'NASUNA'`; ícone `res/mipmap-anydpi-v26/icone.xml`; launcher
  `br.vitor.nasuna.fila.MainActivity`.
- O `aapt` local informa `compileSdkVersion='36'` porque o `android.jar` disponível é o da
  API 36; `native/build.gradle` compila com `compileSdk 35` e `targetSdk 35`.

Validação estática da interface (executada com Bun sobre o asset final):

- Sintaxe JavaScript válida (`new Function(script)`).
- 40 IDs no HTML; todas as referências `$("id")` existem (os 2 IDs criados em tempo de
  execução — `btnAdicionar` e os radios `rdN` — foram conferidos no código).
- Chaves CSS balanceadas (182 `{` / 182 `}`).

## 4. Smoke real de rede (executado nos smokes JVM em `~/nasuna-smoke/`)

Os smokes usaram as classes compiladas do projeto e o truststore local apenas para TLS.
Eles não substituem teste no aparelho, mas exercitam o código real de resolução, HTTP,
download, retomada e ID3 contra serviços públicos.

### 4.1 Resolução de links

`ResolveSmoke` (execução final):

| Entrada | Resultado real |
|---|---|
| `https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT` | `kind=spotify_track`, `status=needs_review`, título `Rick Astley - Never Gonna Give You Up`, 5 candidatos ranqueados, `url` vazio, motivo `Candidatos ambíguos: confirme manualmente` (9,2 s) |
| `https://archive.org/details/18-blue-danube` | `kind=archive`, `status=done`, título `Blue Danube Waltz (Edison 78 rpm)`, 1 faixa `ready`, URL `https://archive.org/download/18-blue-danube/18%20Blue%20Danube.mp3` (0,38 s) |
| `https://www.youtube.com/watch?v=dQw4w9WgXcQ` | `kind=unsupported`, `status=error`, mensagem explícita de que YouTube é reconhecido mas não há extração nesta build |

Sondagem adicional de faixas Spotify públicas (todas retornaram metadados reais e
correspondência conservadora, **sem** auto-download):

- The Weeknd — *Blinding Lights*: `needs_review`; dois candidatos empatados em 0,95
  (um deles “Radio Edit” rotulado como original no Archive) → ambíguo, bloqueado.
- Ed Sheeran — *Shape of You*: `needs_review`; melhor 0,955, segundo 0,889 (diferença
  0,067 < 0,08) e versões/durações divergentes → bloqueado.
- Michael Jackson — *Billie Jean*: `needs_review`; melhor 0,714 (< 0,75) → confiança
  insuficiente.
- Queen — *Bohemian Rhapsody (Remastered 2011)* e Eagles — *Hotel California*:
  `needs_review`; nenhum candidato encontrado.
- Mariah Carey — *All I Want for Christmas Is You*: `needs_review`; candidato marcado
  como cover (0,251) rejeitado por versão divergente.

Conclusão honesta: nos casos ao vivo testados o caminho automático **não** encontrou um
candidato confiável (o bloqueio conservador funcionou como projetado). O caminho feliz de
correspondência confiável (`ready`) está coberto pelos testes JVM (`exactMatchIsConfident`,
`Resolver`/`AudioSourceResolver`) e pela resolução+download reais do Internet Archive, mas
não foi observado ao vivo a partir do Spotify nesta amostra.

### 4.2 Download real, retomada, ID3 e bloqueios

`DownloadSmoke` usando a faixa real do item `18-blue-danube` (7.392.227 bytes):

```
RESOLVE https://archive.org/details/18-blue-danube -> kind=archive status=done title=Blue Danube Waltz (Edison 78 rpm)
TRACK  - Blue Danube Waltz (Edison 78 rpm) url=https://archive.org/download/18-blue-danube/18%20Blue%20Danube.mp3
RESOLVE direct -> kind=direct status=done tracks=1
DOWNLOAD ok ext=mp3 mime=audio/mpeg bytes=7392227 sha256=d38da8ef2f526d4a9010463e838ba3d6b5a7b53297b16bf9cf74860369d414fc finalUrl=https://dn710207.ca.archive.org/0/items/18-blue-danube/18%20Blue%20Danube.mp3 dispositionName=
MAGIC 49 44 33 03
ID3 applied=true header=ID3 newBytes=7392317 audioPreserved=true audioShaBefore=2fede5baef3c9468 audioShaAfter=2fede5baef3c9468
ID3 reapply applied=true sameAudio=true byteIdentical=true
RESUME half=4096 bytes=7392227 sameSha=true matchesFull=true
BLOCK OK http://archive.org/download/18-blue-danube/test.mp3 -> Somente links HTTPS são permitidos
BLOCK OK https://127.0.0.1/a.mp3 -> Destino privado ou local bloqueado
BLOCK OK https://10.0.0.8/a.mp3 -> Destino privado ou local bloqueado
BLOCK OK https://user:pass@archive.org/a.mp3 -> URL com credenciais não é permitida
```

O que isso comprova de ponta a ponta no código real:
1. Resolução de item público do Internet Archive via API → faixa `ready` com URL de áudio.
2. Download HTTPS real com redirecionamento para CDN, validação de tamanho/MIME/magic e
   SHA-256 calculado.
3. Injeção de ID3v2.3 no MP3 sem alterar os bytes de áudio (hash do áudio antes/depois
   igual) e reaplicação idempotente (substitui a tag, não empilha).
4. Retomada real com `.part` parcial de 4.096 bytes + `Range`: resultado final idêntico
   ao arquivo completo (mesmo SHA-256 e mesmos bytes).
5. Bloqueio de HTTP, loopback, IP privado e URL com credenciais antes de qualquer
   download.

## 5. Matriz de funcionalidades

| Requisito | Estado | Evidência / observação |
|---|---|---|
| Download individual e em lote | Implementado | `QueueStore.addTracks`, seleção múltipla na UI; lógica de lote na UI não testada em aparelho |
| Fila persistente | Implementado | `SharedPreferences` privada `nasuna4` (fila, biblioteca, ajustes, `nextId`); sobrevive a fechamento do app; não testado em aparelho |
| Concorrência configurável (1–4) | Implementado | pool fixo em `Fila.runQueue` + ajuste validado em `QueueStore`; não testado em aparelho |
| Progresso, pausa, cancelamento, repetição | Implementado | progresso persistido a cada ~400 ms; pausa deixa itens em curso terminarem; cancelamento por item/total; `retry`; testes JVM de downloader/backoff; fluxo de serviço não instrumentado |
| Backoff exponencial e `Retry-After` | Implementado e testado | `backoffAndRetryPolicy`, `retriesServerErrorsThenSucceeds` |
| Retomada `Range` | Implementado e testado | testes JVM + smoke real de 4.096 bytes no Archive; `416` com parcial maior reinicia (teste JVM) |
| Verificação de integridade | Implementado e testado | tipo, magic, tamanho, `Content-MD5`, SHA-256, rejeição de HTML; testes JVM + smoke real |
| Prevenção de duplicatas | Implementado | URL canônica e identidade de faixa Spotify (`/track/` + título + artista) contra fila e biblioteca; `QueueStore.addTracks` depende de `Context` (sem teste JVM direto) |
| Segundo plano / notificações | Implementado, não verificado em aparelho | `ForegroundService` `dataSync`, canais de progresso/conclusão, `onTimeout` API 35, permissão `POST_NOTIFICATIONS` |
| Organização automática | Implementado, não verificado em aparelho | MediaStore `Music/NASUNA` ou `Download/NASUNA`, `IS_PENDING`; colunas de áudio só na coleção de áudio |
| Formatos MP3/M4A/AAC/Opus/OGG/FLAC/WAV | Download e validação implementados | magic e MIME testados para todos; nenhuma conversão é feita; tag ID3 só em MP3 |
| Metadados (título/artista/álbum/capa/ano/faixa) | Parcial conforme documentado | ID3v2.3 em MP3 (testado) + colunas do MediaStore para destino de áudio; M4A/AAC/Opus/OGG/FLAC/WAV preservam bytes originais, sem escrita de tags no contêiner |
| Letras | Não implementado | nenhuma fonte de letras integrada; nada é baixado/embutido |
| Spotify → fonte autorizada | Implementado | embed público + `AudioSourceResolver` + Internet Archive; bloqueio conservador validado ao vivo; caminho confiável coberto por testes JVM |
| YouTube/YT Music/SoundCloud | Reconhecidos, sem extração | classificação e mensagem ao usuário; smoke ao vivo do YouTube |
| Bandcamp/Jamendo | Reconhecidos, sem extração | documentado; sem API pública de download integrada |
| Links diretos, M3U/M3U8, Internet Archive | Implementado | classificação/resolução/download testados; smoke real do Archive |
| Interface e identidade visual | Implementado, não testado em WebView real | SPA local com Início/Fila/Biblioteca/Ajustes, CSP, sem rede, DOM segura, texto M3U colável, candidatos, biblioteca, ajustes; preserva gradientes, marca vetorial, paleta e pixels; imagens pessoais indisponíveis no repo |
| Segurança | Implementado e testado em parte | HTTPS obrigatório, sem credenciais na URL, bloqueio de IPs privados resolvidos e literais, redirecionamentos manuais limitados, sanitização de nomes, WebView bloqueando rede/arquivo, `allowBackup=false`, `usesCleartextTraffic=false` |
| Testes/CI/APK | Testes JVM e build local executados | Gradle `testDebugUnitTest`/`lintDebug`/`assembleDebug` configurados no workflow, **não executados** neste ambiente; APK local verificado |

## 6. Segurança — pontos verificados

- `Http.validateUrl` rejeita HTTP, credenciais embutidas, host privado literal e qualquer IP
  resolvido que seja loopback/privado/link-local/multicast/CGNAT; `allowLocalTest` só é
  ativado em testes JVM.
- Redirecionamentos são seguidos manualmente (máx. 5), com revalidação de cada salto;
  redirecionamento para `http://localhost` testado e bloqueado.
- `LinkResolver.classify`, `M3uParser` e `QueueStore.isDownloadableUrl` também recusam
  hosts privados/HTTP; `HttpFileDownloader` rejeita respostas HTML/JSON/imagem e valida
  magic bytes antes de finalizar.
- `FileNames.sanitize` remove caracteres de controle e reservados, evita `.`/`..` e limita
  a 120 caracteres; o nome final é gerado pelo app dentro de `Music/NASUNA` ou
  `Download/NASUNA`.
- WebView: `blockNetworkLoads=true`, acesso a arquivo/conteúdo/DOM storage desligado,
  navegação bloqueada, CSP sem rede, sem `innerHTML` com dados externos; a ponte expõe
  apenas operações da fila e `cover` com limite de 500 KiB e validação de imagem.
- Manifesto: `allowBackup=false`, `usesCleartextTraffic=false`, serviço não exportado,
  apenas a launcher activity exportada, permissões mínimas.
- Limitação conhecida: a validação de DNS é feita antes da conexão e o
  `HttpURLConnection` resolve o nome novamente ao conectar; não há fixação de IP. Um DNS
  rebinding sofisticado exigiria controlar o DNS do domínio remoto; só HTTPS é aceito.

## 7. CI (configurado, não executado)

`.github/workflows/fila.yml` (gatilhos `workflow_dispatch`, `push`/`pull_request` em
`nasuna-fila-34`) executa em `ubuntu-latest` com JDK 17 e Gradle 8.10.2:

1. `gradle -p native testDebugUnitTest --no-daemon --stacktrace`
2. `gradle -p native lintDebug --no-daemon --stacktrace`
3. `gradle -p native assembleDebug --no-daemon --stacktrace`
4. Verificação do APK: `sha256sum`, `unzip -l` de `classes.dex`, `assets/index.html` e
   `AndroidManifest.xml`, `apksigner verify --verbose --print-certs`.
5. Upload do artefato `nasuna-4.0-debug` com APK, relatório HTML de testes e relatórios
   de lint (mesmo em falha).

**Não há link de execução real do GitHub Actions** porque não há credenciais para push
neste ambiente. Depois de enviar a branch, o link será
`https://github.com/nasuna-nakusa/Nazuna/actions/workflows/fila.yml`.

## 8. Instalação

1. Use o APK local `NASUNA-4.0.apk` (na raiz do repositório; ignorado pelo git) ou baixe
   o artefato `nasuna-4.0-debug` gerado pelo CI após o push.
2. Em Android 10+ (API 29+), permita instalar de fontes desconhecidas para o app de
   arquivos/navegador e abra o APK. Se já existir uma instalação com assinatura diferente,
   desinstale antes.
3. Ao abrir, permita notificações (Android 13+) para acompanhar progresso e conclusões. O
   app não pede permissão de armazenamento em Android 10+.
4. Via ADB (se disponível): `adb install -r NASUNA-4.0.apk`.

## 9. Limitações e itens não verificados

- **Não foi instalado nem executado em aparelho/emulador Android.** Isso significa que
  WebView/carregamento do asset, ponte JS, permissões, serviço em primeiro plano,
  notificações, MediaStore, notificação de conclusão, tela de biblioteca e abertura de
  áudio externo não foram exercitados em runtime Android neste ambiente — apenas
  compilados e revisados.
- **Gradle, `lintDebug` e `assembleDebug` não foram executados localmente** (toolchain
  ausente). O build local equivalente passou, mas o lint só será confirmado no CI.
- **Push e GitHub Actions não executados** por ausência de credenciais; não existe link de
  run real ainda.
- Extração de YouTube, YouTube Music, SoundCloud, Bandcamp e Jamendo não é implementada.
- Correspondência automática Spotify só baixa com confiança ≥ 0,75 e diferença ≥ 0,08;
  nos testes ao vivo houve apenas casos `needs_review`. O usuário pode escolher um
  candidato manualmente na prévia.
- Sem conversão entre formatos; ID3v2.3 apenas em MP3; sem letras.
- Sem as imagens pessoais `fundo.jpg`/`logo.jpg` no repositório público; identidade mantida
  com gradientes, marca vetorial, paleta e pixels.
- APK local assinado só com v3 (válido a partir do Android 9/API 28; nosso `minSdk` é 29)
  usando chave de desenvolvimento.

## 10. Artefatos e commits desta entrega

- APK: `/data/data/com.termux/files/home/Nazuna/NASUNA-4.0.apk`
  - SHA-256: `430d4ed141d0fa9417217577d1937cae33896655b592981b304402c1b0496fc6`
  - Tamanho: 82.499 bytes
- Código: `native/src/main/java/br/vitor/nasuna/fila/*`, `native/src/main/assets/index.html`,
  `native/src/main/res/*`, `native/src/test/java/*`.
- Build local: `native/build-local.sh`.
- CI: `.github/workflows/fila.yml`.
- Documentação: `README.md`, `docs/architecture.md`,
  `docs/superpowers/specs/2026-12-28-nasuna-4-design.md`,
  `docs/superpowers/plans/2026-12-28-nasuna-4.md`, este relatório.
- Commits anteriores nesta branch: `994b14e` (núcleo JSON/URL/M3U/arquivos), `0516055`
  (correspondência/Spotify/Archive/ID3), `08ff1bf` (HTTP/downloader/QueueItem/Resolver).
- O commit desta entrega é o commit atual no topo da branch `nasuna-fila-34` (QueueStore,
  Fila, MainActivity, SPA, build local, CI, testes e documentos); consulte `git log -1`.
- Nada foi enviado ao remote (sem credenciais).
