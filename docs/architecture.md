# NASUNA 4.0 — Arquitetura

## Objetivo

Evoluir o NASUNA Fila (Android 10+, Java, WebView local) sem reescrever o projeto do zero:
fila persistente em segundo plano, provedores independentes, correspondência de faixas,
downloads diretos autorizados, metadados, biblioteca local e interface consistente com a
identidade visual original (roxo escuro, rosa `#ff5fc8`, ciano `#85f6ff`, logo vetorial).

## Decisões

- **Plataforma:** Android nativo em Java (`br.vitor.nasuna.fila`), `minSdk 29`, `targetSdk 35`.
  Sem dependências externas em runtime; apenas APIs do Android e Java padrão.
- **Interface:** WebView local (`file:///android_asset/index.html`) com `blockNetworkLoads=true`,
  sem acesso a arquivos/conteúdo, JavaScript apenas local. Uma única SPA com telas
  Início, Fila, Biblioteca e Ajustes, preservando o cartão, cores, marca e animações originais.
- **Camada de lógica pura (testável na JVM):** `Json`, `LinkResolver`, `M3uParser`,
  `TrackMeta`, `AudioSourceResolver`, `FileNames`, `Id3Tag`, `SpotifyMetadata`,
  `ArchiveSource`, `Http`, `AudioIdentifiers`, `HttpFileDownloader`.
- **Serviço de download:** `Fila` é um `ForegroundService` (`dataSync`). A escolha se deve ao
  download iniciado pelo usuário, com progresso contínuo e possibilidade de cancelar em tempo
  real; WorkManager adicionaria dependência e não oferece progresso fino nem cancelamento
  imediato tão simples. A fila e a biblioteca ficam em `SharedPreferences` privadas.
- **Motor HTTP:** `HttpURLConnection` com redirecionamentos manuais (máx. 5), validação de
  HTTPS e bloqueio de endereços privados/loopback/link-local em cada salto, timeouts,
  `Range` para retomada (`206 Partial Content`), verificação de tamanho, `Content-MD5`
  quando presente, SHA-256 e validação de assinatura mágica do formato.
- **Formatos:** bytes originais preservados para MP3, M4A, AAC, Opus, OGG, FLAC e WAV.
  Sem conversão fictícia. Tags ID3v2.3 são gravadas em MP3 quando há metadados e a opção
  está ativa; para os demais formatos os bytes originais são mantidos.
- **Provedores independentes:**
  - `DIRECT_AUDIO`: links HTTPS diretos de áudio; download real.
  - `M3U`: conteúdo M3U/M3U8 ou URL de playlist; expansão real em itens.
  - `SPOTIFY_TRACK/ALBUM/PLAYLIST`: metadados públicos do embed do Spotify (sem autenticação
    e sem burlar controles); correspondência via `AudioSourceResolver` contra candidatos
    do Internet Archive.
  - `INTERNET_ARCHIVE`: API pública de metadados e arquivos de áudio; download real.
  - `YOUTUBE`, `YOUTUBE_MUSIC`, `SOUNDCLOUD`, `BANDCAMP`, `JAMENDO`: classificados e
    exibidos com mensagem técnica; extração direta não é alegada nesta build porque
    dependeria de extratores/credenciais não incluídos.
  - Spotsaver: endpoints verificados em 2026-12-28 (`/api/spotify/` responde 400 sem
    parâmetros e 200 com `?url=`; `/api/get-id/` responde 405; `/api/download/` responde 400).
    Não há documentação pública que autorize integração externa; não é usado.
- **Correspondência:** pontuação normalizada de título, artista, duração, ISRC e versão
  (original/cover/remix/live/instrumental/acústico/sped up/slowed). Candidato ambíguo ou
  com versão divergente não é baixado automaticamente.
- **Armazenamento:** MediaStore (`Music/NASUNA`, `Download/NASUNA`) ou pasta privada do app
  (`Android/data/br.vitor.nasuna.fila/files/Music`). Sem permissão de armazenamento em API 29+.
- **Segurança:** somente HTTPS, sem credenciais em texto puro, nomes sanitizados, limite de
  tamanho de playlist/metadados, escape de HTML na interface (uso de `textContent`),
  componentes não exportados exceto a launcher activity, `allowBackup=false`.
- **CI/CD:** GitHub Actions com `gradle -p native testDebugUnitTest`, `lintDebug`,
  `assembleDebug`, verificação de APK e upload de artefato.

## Limitações conhecidas

- Extração de streams do YouTube, YouTube Music, SoundCloud, Bandcamp e Jamendo não é
  implementada nesta build; esses links são reconhecidos e informados, não baixados.
- Spotify fornece metadados públicos; a correspondência depende de existir candidato
  compatível e autorizado no Internet Archive. Sem candidato confiável, nada é baixado.
- Tags ID3v2 são embutidas apenas em MP3; outros contêineres preservam as tags originais.
- Imagens pessoais de anime citadas no pedido original não estão presentes no repositório
  público (foram removidas antes da publicação); a interface preserva a marca vetorial, as
  cores e o fundo CSS originais, com suporte a `fundo.jpg`/`logo.jpg` locais se fornecidos.
