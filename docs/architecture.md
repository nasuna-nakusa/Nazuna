# NASUNA 4.0 — Arquitetura

Documento da versão 4.0. Veja as mudanças de arquitetura em
[NASUNA 4.1](NASUNA-4.1.md#como-funciona).

## Visão geral

O NASUNA 4.0 evolui o projeto Android Java existente (`br.vitor.nasuna.fila`, `minSdk 29`,
`targetSdk 35`) sem reescrevê-lo do zero. O app é uma WebView local isolada que conversa
com um `ForegroundService` de downloads; toda a lógica de rede, fila, correspondência e
integridade fica em Java padrão/Android, sem dependências em runtime.

```
┌──────────────────────────── MainActivity (Activity) ────────────────────────────┐
│ WebView local file:///android_asset/index.html (CSP restritiva, sem rede)       │
│   Início · Fila · Biblioteca · Ajustes                                         │
│   ponte JS: Native.state / paste / run / resolve / cover (assíncrona)           │
└───────────────┬───────────────────────────────────────────────┬─────────────────┘
                │ polling 700 ms                                │ ações/resolução
                ▼                                               ▼
        Fila.snapshot(ctx)                         QueueStore (SharedPreferences "nasuna4")
        (fila+biblioteca+ajustes)                             │
                ▲                                             ▼
                │                                  Fila (ForegroundService dataSync)
                │                                   ├─ HttpFileDownloader (.part + Range)
                │                                   ├─ Resolver (links/Spotify/Archive)
                │                                   └─ MediaStore (Music|Download/NASUNA)
                └──────────────────── notificações de progresso/conclusão ─────────┘
```

## Interface e WebView

- Página única `native/src/main/assets/index.html`, sem recursos remotos; campo de link é um `textarea` de uma linha que cresce até 120 px para aceitar URLs longas ou M3U/M3U8 colado com várias linhas.
- `WebSettings`: JavaScript habilitado apenas para o asset local; `blockNetworkLoads=true`;
  acesso a arquivos/conteúdo desabilitado; DOM storage/database/geolocalização desligados;
  cache `LOAD_NO_CACHE`.
- CSP: `default-src 'none'; img-src data:; style-src 'unsafe-inline'; script-src
  'unsafe-inline'; connect-src 'none'; media-src 'none'; object-src 'none'; base-uri
  'none'; form-action 'none'`.
- `WebViewClient` bloqueia qualquer navegação; a única URL carregada é o asset local.
- Toda entrada da página é inserida via `document.createElement`/`textContent`
  (`innerHTML` não é usado com dados externos).
- A ponte `Native` expõe somente:
  - `state()` — snapshot JSON síncrono da fila/biblioteca/ajustes;
  - `paste()` — leitura limitada da área de transferência;
  - `run(action, payloadJson, callbackId)` — operações da fila/ajustes/biblioteca;
  - `resolve(input, callbackId)` — resolução online em thread separada;
  - `cover(url, callbackId)` — busca de capa HTTPS limitada a 500 KiB e devolvida como
    data URL.
- A interface preserva a identidade do NASUNA: fundo em gradientes roxo/azul, marca
  vetorial circular com barras e anel ciano, título serifado com brilho rosa, cartões com
  borda rosa translúcida, botão principal rosa→violeta com brilho, fonte `system-ui` e
  canvas de pixels caindo (desligado com `prefers-reduced-motion`).
- Telas: **Início** (cola/analisa link, etiqueta plataforma, dica dinâmica, prévia com
  capa, lista de faixas/candidatos, seleção), **Fila** (progresso, iniciar/retomar, pausar,
  repetir, cancelar, limpar finalizados, ações por item), **Biblioteca** (abrir/remover
  registro) e **Ajustes** (destino, concorrência, tags ID3, notificações, limites).
- Layout: coluna central no retrato; em paisagem baixa o painel ocupa a metade direita,
  herdeiro do layout original; suporte a barras do sistema via insets.

## Fila, persistência e serviço

### `QueueStore` (`SharedPreferences` privada `nasuna4`)

- Guarda `queue`, `library`, `settings` e `nextId` como JSON (parser próprio `Json`).
- `QueueItem` contém identidade, metadados, URL, status (`pending`, `downloading`,
  `queued`, `done`, `failed`, `cancelled`, `needs_review`), progresso, SHA-256, URI salva e
  destino (`0=Music/NASUNA`, `1=Download/NASUNA`).
- `addTracks` valida que cada faixa está `ready` e é URL baixável (áudio direto HTTPS ou
  `/download/...` de áudio do Internet Archive), canonicaliza a URL e ignora duplicatas por
  URL ou por identidade de faixa (`pageUrl /track/ + título + artista`), tanto na fila
  quanto na biblioteca. Limites: 2000 itens na fila, 1000 na biblioteca.
- Ajustes com validação: `concurrency` 1–4, `dest` 0–1, `embedTags` booleano, `paused`
  booleano.
- `.part` ficam em `filesDir/downloads/track-<id>.part` (privado) e são apagados ao remover,
  limpar finalizados ou concluir com sucesso.

### `Fila` (`ForegroundService`, tipo `dataSync`)

- `onStartCommand` aceita `process`, `pause` e `cancel_all`; sempre chama `startForeground`
  com notificação do canal `fila` (baixa prioridade) e canal separado `nasuna_concluidos`
  para conclusões.
- `runQueue` usa um pool fixo do tamanho de `concurrency` (1–4) e um coordenador que
  seleciona o próximo `pending` em ordem, marca `downloading` (incrementa `attempt`) e
  submete ao pool. Enquanto houver vagas, novos itens adicionados são absorvidos.
- Pausa: grava `paused=true`; o coordenador para de iniciar novos itens e aguarda os que já
  estão em curso terminarem (não mata downloads em andamento). Retomar volta `paused=false`
  e inicia o serviço; se o coordenador antigo ainda estiver finalizando, `restartRequested`
  garante uma nova passada.
- Cancelar item: marca `cancelled` e cancela o `Future` (interrupção); o downloader verifica
  cancelamento durante a leitura e no backoff. Cancelar tudo: marca pendentes/ativos como
  `cancelled` e interrompe os futuros.
- Encerramento pelo sistema/tempo limite (`onTimeout` API 35): `stopWorkers=true`, pausa a
  fila, interrompe os futuros; itens interrompidos sem pedido de cancelamento voltam a
  `pending` mantendo o `.part` para retomada.
- Na abertura do app, se o serviço não estiver ativo, `QueueStore.resetInterrupted` devolve
  `downloading/queued` órfãos a `pending` e a fila é retomada automaticamente se não estiver
  pausada.
- `processItem`: baixa para `.part` com `HttpFileDownloader(false, 3, 1000ms)`; ao concluir,
  se MP3 e `embedTags`, busca a capa HTTPS (até 400 KiB) e grava ID3v2.3; escolhe nome único
  (biblioteca + consulta MediaStore) e grava via MediaStore com `IS_PENDING=1` → cópia →
  `IS_PENDING=0`; em falha remove a linha pendente. Só então marca `done`, adiciona à
  biblioteca, apaga o `.part` e notifica.
- Notificações de progresso são agregadas (bytes conhecidos, itens ativos/pendentes/
  concluídos/falhas) e atualizadas a cada ~700 ms; progresso persistido a cada ~400 ms.
- `MainActivity` solicita `POST_NOTIFICATIONS` em Android 13+; se negada, o download
  continua e a fila/biblioteca continuam visíveis no app.

### Finalização no MediaStore

- Destino 0: `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI`, caminho `Music/NASUNA`;
  grava `TITLE`, `ARTIST`, `ALBUM`, `YEAR`, `TRACK` (colunas de áudio).
- Destino 1: `MediaStore.Downloads.EXTERNAL_CONTENT_URI`, caminho `Download/NASUNA`;
  grava apenas colunas genéricas (`DISPLAY_NAME`, `MIME_TYPE`, `RELATIVE_PATH`,
  `IS_PENDING`) para compatibilidade entre versões do Android.
- Nenhuma permissão de armazenamento é necessária (API 29+).

## Rede, download e integridade

### `Http`

- Somente `https://` em produção; `http://127.0.0.1` permitido apenas com
  `allowLocalTest=true` (testes JVM).
- Rejeita credenciais embutidas (`user:pass@`), hosts privados/loopback/link-local literais
  e qualquer endereço IP resolvido que seja local/privado/multicast.
- Redirecionamentos manuais (máx. 5), revalidando cada salto; `Proxy.NO_PROXY`;
  `Accept-Encoding: identity`; timeouts 12 s conexão / 20 s leitura; leitura de metadados
  limitada (até 2 MiB).
- `Http.get` rejeita tipos `audio/*`/`video/*` (exceto tipos de playlist M3U/M3U8), para
  evitar tratar áudio como metadado.

### `HttpFileDownloader`

- Tentativas: 1 + 3 com backoff exponencial (1 s, 2 s, 4 s; teto 30 s) e respeito a
  `Retry-After` em segundos. Repete 408/425/429/5xx e erros de I/O; não repete 4xx comuns
  (e apaga `.part` em 4xx definitivo).
- Retomada: envia `Range: bytes=<tamanho>-`; aceita 206 somente com `Content-Range`
  coerente (`start == existente`, total consistente); se o servidor ignorar `Range` e
  responder 200, reinicia o arquivo (truncando) em vez de concatenar.
- 416 com `bytes */total` igual ao `.part` finaliza como completo.
- Valida tipo MIME/URL/Content-Disposition → extensão suportada; rejeita `text/*`,
  `image/*`, JSON/XML/JS; exige tamanho > 0, confere `Content-Length`, valida assinatura
  mágica do formato (MP3 `ID3`/frame sync, M4A `ftyp`, OGG/Opus `OggS`, FLAC `fLaC`, WAV
  `RIFF..WAVE`, AAC ADTS), verifica `Content-MD5` quando presente e calcula SHA-256.
- Em falha de validação/integridade apaga o `.part`; em falha transitória mantém o `.part`
  para retomada.

### `AudioIdentifiers` e `FileNames`

- Extensões aceitas: `mp3`, `m4a`, `aac`, `ogg`, `opus`, `flac`, `wav`.
- Sanitização remove controles e `/\:*?"<>|`, limita a 120 caracteres, evita `.`/`..`,
  garante extensão e gera nomes únicos `nome (2).ext`.

## Resolução de links e provedores

- `LinkResolver.classify` reconhece (sem alegar extração):
  - Spotify faixa/álbum/playlist (`open.spotify.com`, inclusive `/intl-xx/`);
  - YouTube, YouTube Music, SoundCloud, Bandcamp, Jamendo → `unsupported` na resolução;
  - Internet Archive (`archive.org`, `www.archive.org`);
  - M3U/M3U8 e áudio direto por extensão.
- Links HTTP, com credenciais, hosts privados literais ou plataformas desconhecidas são
  recusados na classificação.
- `Resolver.resolve`:
  - **Direto/M3U local**: `resolveSync` reconhece links diretos e texto M3U sem rede.
  - **M3U por URL**: baixa a lista (até 1 MiB), interpreta `#EXTINF` (título/artista/
    duração) e resolve URLs relativas; só aceita itens HTTPS.
  - **Internet Archive**: item (`/details/...`, `/metadata/...`) → API pública
    `/metadata/<id>` → arquivos de áudio ordenados; item com URL direta `/download/...` é
    reconhecido como faixa direta.
  - **Spotify**:
    - faixa: `https://open.spotify.com/embed/track/<id>` → `__NEXT_DATA__` → título,
      artistas, ano, duração, ISRC, capa, álbum;
    - álbum/playlist: embed → lista de faixas (até 50) com URI/título/subtítulo/duração;
    - cada faixa é confrontada com o Internet Archive (busca conservadora por título e
      criador; até 3 itens e 24 arquivos candidatos por faixa; consultas em até 4 threads).
  - **Plataformas não suportadas**: retornam mensagem técnica clara, sem URLs de download.

### `AudioSourceResolver`

- Pontuação: título 45%, artista 25%, duração 20% (10% adicionais se houver ISRC nos dois
  lados). Semelhança de título/artista por normalização (acentos, caixa, pontuação),
  Levenshtein e contenção; artista considera múltiplos artistas (`feat`, `&`, `/`, `,`).
- Duração: ±2 s = 1,0; ±5 s = 0,8; ±10 s = 0,5; ±20 s = 0,2; acima = 0.
- Versões detectadas no título: `remix/rmx/mashup/bootleg`, `live/ao vivo/unplugged`,
  `cover/tribute`, `instrumental/karaoke/backing track`, `acoustic/acústico/acústica`,
  `sped up/speed up/nightcore`, `slowed`.
- Limiares: confiança ≥ 0,75 e diferença ≥ 0,08 para o segundo colocado; versão do
  candidato precisa ser compatível (original só aceita original; versão não original aceita
  a mesma versão ou original com desconto). Caso contrário, `needs_review` com candidatos
  ranqueados e explicação; a UI exige escolha manual.

### Provedores investigados e decisão

| Plataforma | Situação no NASUNA 4.0 | Motivo |
|---|---|---|
| Internet Archive | Suportado (metadados + download real) | API pública documentada `/advancedsearch.php` e `/metadata/<id>`; arquivos públicos. |
| Links diretos HTTPS | Suportado | Download real com validação/retomada. |
| M3U/M3U8 | Suportado por URL | Lista HTTPS interpretada localmente. |
| Spotify | Metadados + correspondência | Embed público sem login; não há extração de stream; correspondência em fonte autorizada. |
| YouTube / YouTube Music | Reconhecido, não baixa | Extração dependeria de player/assinaturas e de bibliotecas não incluídas; fora de escopo sem contornar controles. |
| SoundCloud | Reconhecido, não baixa | Streams dependem de client_id/extratores; não incluído. |
| Bandcamp | Reconhecido, não baixa | Sem API pública de download; páginas de álbum/faixa exigem scraping/compra; não implementado. |
| Jamendo | Reconhecido, não baixa | API exige cadastro/client_id e termos próprios de download; não incluído. |
| Spotsaver | Não integrado | Endpoints testados em 2026-12-28 sem documentação/autorização pública; não é usado. |

## Metadados e formatos

- `Id3Tag` grava ID3v2.3 no início do MP3: `TIT2`, `TPE1`, `TALB`, `TYER`, `TRCK`, `TSRC`
  (UTF-16 com BOM) e `APIC` (capa JPEG/PNG). Antes de gravar, substitui uma tag ID3v2
  existente (v2.2–v2.4) sem tocar nos bytes de áudio; usa arquivo temporário e renomeação.
- Formatos não MP3 não são alterados: os bytes baixados são preservados e o MediaStore
  recebe os metadados disponíveis (para destino de áudio).
- Não há conversão entre formatos nesta build; o formato é o do arquivo baixado.
- Letras não são baixadas nem embutidas.

## Segurança e privacidade

- Sem credenciais, tokens ou chaves no repositório; o keystore local de desenvolvimento é
  gerado em `native/build/keystore/` (ignorado pelo `.gitignore`).
- `allowBackup=false`, `usesCleartextTraffic=false`, componentes não exportados exceto a
  launcher activity, permissões mínimas (INTERNET, POST_NOTIFICATIONS, FOREGROUND_SERVICE,
  FOREGROUND_SERVICE_DATA_SYNC).
- Fila, biblioteca e ajustes ficam em `SharedPreferences` privadas; `.part` ficam em
  armazenamento interno privado.
- `WebView` sem rede, sem acesso a arquivo/conteúdo, sem DOM storage; navegação bloqueada;
  CSP restritiva; dados externos nunca entram via `innerHTML`.
- Limitação conhecida: a validação de DNS é feita antes da conexão, mas o
  `HttpURLConnection` resolve o nome novamente ao conectar; não há fixação de IP. Um ataque
  de DNS rebinding sofisticado exigiria controle do DNS do domínio de origem; só HTTPS é
  aceito e hosts privados literais/resolvidos são bloqueados.

## Build, testes e CI

- Lógica pura testada na JVM com JUnit 4 (`native/src/test/java`): 31 testes.
- Build local `native/build-local.sh`: `javac` (Java 8) → JUnit → `d8` (minApi 29) →
  `aapt` (recursos/assets) → `zipalign` → `apksigner` (v3) → verificação e badging.
- O manifesto do repositório fica compatível com AGP 8 (sem `package=`); o script local
  injeta o atributo apenas em uma cópia temporária porque o `aapt` v1 ainda o exige.
- CI `.github/workflows/fila.yml`: JDK 17, Gradle 8.10.2, `gradle -p native
  testDebugUnitTest`, `gradle -p native lintDebug`, `gradle -p native assembleDebug`,
  verificação do APK com `unzip`/`apksigner`/`sha256sum` e upload do APK + relatórios.
- `native/build.gradle`: namespace `br.vitor.nasuna.fila`, compileSdk 35, minSdk 29,
  targetSdk 35, versionCode 40, versionName `4.0`, Java 8, JUnit 4 de teste.

## Limitações conhecidas

- Extração de streams de YouTube, YouTube Music, SoundCloud, Bandcamp e Jamendo não é
  implementada; esses links são reconhecidos e informados.
- Spotify depende de metadados públicos e de candidato compatível no Internet Archive;
  sem candidato confiável nada é baixado automaticamente.
- ID3v2.3 apenas em MP3; outros formatos preservam os bytes originais (sem escrita de tags
  no contêiner).
- Sem teste em aparelho/emulador neste ambiente; sem execução local do Gradle/lint por
  ausência do toolchain completo; sem push/CI remoto por ausência de credenciais.
