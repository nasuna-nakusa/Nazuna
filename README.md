# NASUNA 4.1 — Call of the Night Edition

Aplicativo Android para baixar áudio de fontes permitidas, com fila persistente em segundo
plano, prévia de faixas e biblioteca local. A edição inclui arte vetorial noturna,
uma nova marca de lua e morcego e as cores `#080910`, `#11152D`, `#24143D`,
`#A855F7`, `#EC4899`, `#818CF8` e `#F4F0FF`.

> O APK local usa assinatura de desenvolvimento. Consulte
> [a validação da versão 4.1](docs/NASUNA-4.1.md) para ver testes e limitações.

## Recursos

- **Links diretos HTTPS** de MP3, M4A, AAC, Opus, OGG, FLAC e WAV (download real, sem
  conversão fictícia).
- **Listas M3U/M3U8** por URL HTTPS ou texto M3U colado no fluxo de resolução.
- **Internet Archive**: itens públicos (`archive.org/details/...`) têm arquivos de áudio
  listados para seleção e download real.
- **Spotify**: faixa e álbum via embed público; playlists com paginação de metadados
  públicos, nome, capa, quantidade e duração. Uma prévia incompleta é sinalizada.
  O NASUNA não exporta áudio do Spotify; ele usa os metadados públicos e procura uma
  gravação compatível em fonte autorizada (Internet Archive) com `AudioSourceResolver`.
  Correspondência ambígua ou com versão divergente (cover/remix/ao vivo etc.) não é
  baixada automaticamente; o usuário escolhe um candidato na prévia. A busca de fontes
  para playlists exige indicação explícita de licença aberta no item do Internet Archive.
  A ação **Baixar playlist inteira** põe na fila todas as faixas com fonte selecionável.
- **Reconhecidos, mas sem extração nesta build:** YouTube, YouTube Music, SoundCloud,
  Bandcamp e Jamendo. O app informa isso claramente e não simula download.
- **Fila persistente**: downloads individuais ou em lote, modos 1, 2, 4, 8, 16, 32,
  Ilimitado e Automático inteligente, com ajuste por recursos e provedor,
  progresso, pausa/retomada, cancelamento por item ou total, repetição com backoff
  exponencial, retomada via `Range` quando o servidor suporta, prevenção de duplicatas.
- **Background Android**: serviço em primeiro plano `dataSync`, notificação com progresso
  e ações, Wi‑Fi opcional e retomada da fila persistente respeitando os limites do Android.
- **Integridade e segurança**: somente HTTPS, bloqueio de redirecionamentos para hosts
  privados/loopback/link-local em cada salto, limite de redirecionamentos, validação de
  tipo/assinatura mágica do áudio, tamanho, `Content-MD5` quando presente e SHA-256.
  Nomes de arquivo são sanitizados; nenhum Python/yt-dlp/FFmpeg é embutido.
- **Organização automática** via MediaStore em `Music/NASUNA` ou `Download/NASUNA`, sem
  permissão de armazenamento em Android 10+.
- **Metadados**: MP3 recebe ID3v2.3 (título, artista, álbum, ano, faixa, ISRC e capa quando
  disponível) e a coleção de áudio do MediaStore recebe os campos de áudio. Os demais
  formatos preservam os bytes/tags originais.
- **Interface**: Início, Downloads, Biblioteca, Ajustes e Sobre; prévia com seleção,
  filtros, busca e compartilhamento local. Abertura de áudio pelo player do Android.

## Estrutura

- `native/src/main/java/br/vitor/nasuna/fila/` — código Android e lógica pura.
  - `MainActivity`, `Fila`: Activity/WebView e serviço em primeiro plano.
  - `QueueStore`, `QueueItem`: fila/biblioteca/ajustes persistidos.
  - `Resolver`, `LinkResolver`, `M3uParser`: classificação e resolução de links.
  - `SpotifyMetadata`, `ArchiveSource`, `AudioSourceResolver`: metadados e correspondência.
  - `Http`, `HttpFileDownloader`, `UrlPolicy`, `AudioIdentifiers`, `FileNames`: rede,
    download retomável, integridade e sanitização.
  - `Json`, `Id3Tag`, `TrackMeta`: utilitários sem dependências externas.
- `native/src/main/assets/index.html` — interface NASUNA 4.1.
- `native/src/main/res/` — ícones/recursos originais e tema.
- `native/src/test/java/` — testes JUnit 4 da lógica Java e servidor de fixtures.
- `native/build-local.sh` — build local (javac + d8 + aapt + zipalign + apksigner).
- `.github/workflows/fila.yml` — CI: `testDebugUnitTest`, `lintDebug`, `assembleDebug`,
  verificação e upload do APK.
- `docs/architecture.md`, `docs/RELATORIO-TESTES.md` — arquitetura e evidências técnicas.
- `app/` — material legado da versão 3.1 mantido como referência histórica (não é usado
   pelo build nativo 4.1).

## Compilar e testar

### Localmente (Termux/JDK + ferramentas Android, sem Gradle)

```bash
./native/build-local.sh
```

O script compila os fontes contra `android.jar`, executa os testes JUnit, empacota o DEX,
compila recursos com `aapt`, assina e verifica o APK, gerando `NASUNA-4.1.apk` na raiz do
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

1. Abra o `NASUNA-4.1.apk` gerado pelo build local.
2. No Android 10+ (API 29+), permita a instalação de fontes desconhecidas para o app de
   arquivos/navegador e toque no APK.
3. Para atualizar preservando a fila, use um APK com a mesma chave. Uma instalação
   com outra assinatura não é compatível com atualização direta.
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
