# NASUNA 4.3 — vídeo direto

A base 4.2 mantém tema Midnight, Spotify, fila, biblioteca, permissões e CSP. O APK 3.3 do autor foi inspecionado como ZIP, sem executar seus binários: Python, FFmpeg, yt-dlp e QuickJS estavam presentes apenas no APK, não no Git. A arquitetura antiga executava um subprocesso de extração e não tinha a fila atual. Não foram reinseridos executáveis antigos, nem implementada extração de páginas de streaming ou contorno de controles de serviço.

A extensão MP4 de um URL HTTPS direto autorizado é reconhecida, validada e salva em Download/NASUNA pelo motor existente, com mesma fila, cancelamento, retomada e SHA-256. A inspeção Android verifica que o arquivo tem vídeo. Não há conversão de extensão. O teste usa um vídeo sintético silencioso e áudio fictício servidos via loopback, sem acesso a serviços de streaming. A 4.2 permanece em sua própria branch.

Limitação: links de páginas do YouTube, YouTube Music e demais plataformas de streaming continuam sem extração. Use exportações de conteúdo próprio/autorizado ou URLs de arquivo disponibilizadas pela fonte.
