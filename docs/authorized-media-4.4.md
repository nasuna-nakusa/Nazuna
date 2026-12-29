# NASUNA 4.4 — mídia autorizada

- O fluxo preserva o motor de links diretos/Spotify e o serviço da fila 4.3.
- O provedor independente recebe links HTTPS de vídeos individuais YouTube, com seleção MP4/MP3 e confirmação de autorização. Não recebe playlists, cookies, autenticação nem configurações externas.
- Referências: grqz/yt-dlp (fork consultado; master antigo, não incorporado); JunkFood02/youtubedl-android, utilizado pela 3.3 (dependências Maven library e ffmpeg fixadas em 0.18.1).
- FFmpeg realiza a conversão MP3 e união MP4; validação por assinatura de mídia, SHA-256 e verificação de faixa de vídeo no fluxo existente.
- Fila mantém distinção entre formatos. Pausa/cancelamento encerra o subprocesso e remove arquivos temporários; a próxima tentativa reinicia a transferência deste provedor, não promete retomada por bytes.
- O pacote usa Gradle/Android SDK por causa de dependências AAR. O script antigo aapt/d8 não é compatível.
- A disponibilidade externa e a instalação em aparelho real precisam de teste separado. O teste unitário do link fornecido verifica apenas a normalização, sem baixar mídia.
- Não há integração com extração de Spotify por este provedor; use apenas mídias próprias ou que tenham autorização de download.
