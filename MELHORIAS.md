# NASUNA 3.1 — alterações e observações

## Skills consultadas (Skillpedia)

- `design-html` (garrytan/gstack): preservar a interface existente, tornar todos os controles funcionais, permitir diferentes telas e reduzir animações quando solicitado pelo sistema.
- `android-permissions-security` (android/skills): verificar permissões, evitar acesso desnecessário ao armazenamento e restringir o WebView com ponte JavaScript.
- `mobile-android-design` (wshobson/agents): alvos de toque, contraste, feedback, adaptabilidade e transições discretas.

## Principais arquivos modificados

| Arquivo | Alterações |
|---|---|
| `app/src/br/vitor/baixador/Motor.java` | Playlists, modelos de nomes e metadados, mensagens de andamento e comportamento de falhas por item. |
| `app/src/br/vitor/baixador/MainActivity.java` | Múltiplos arquivos e pastas, salvamento individual, URL Spotify, restrições do WebView, atualização de progresso. |
| `app/src/br/vitor/baixador/Links.java` | URLs compartilhadas, detecção Spotify e playlists, porcentagem validada. |
| `app/ui/index.html` | Chave playlist, avisos contextuais, animações sutis, vetores originais e suporte a movimento reduzido. |
| `build.sh`, `testar.sh`, `recuperar_runtime.py` | Verificação de dependências, testes locais e migração opcional do runtime de um APK próprio antigo. |

## Recursos não disponíveis

- **Download MP3 do Spotify:** não implementado; a plataforma não concede acesso de exportação dos arquivos de áudio completos via Web API.
- **APK instalável:** não gerado, pois não há SDK Android nem dependências binárias no ZIP recebido; consultar `LEIAME.txt`.
- **Testes em dispositivo e em rede:** não realizados neste ambiente. Testar com URLs públicas autorizadas antes de distribuir.

## Preparação para publicação pública

As imagens pessoais de terceiros que constavam no arquivo de origem foram removidas. Fundo e marca agora são feitos com CSS e SVG inline; os ícones Android usam VectorDrawable.

## Observações

O download se aplica exclusivamente a conteúdos cuja gravação local é permitida. Algumas URLs requerem autenticação, região ou formatos que não são disponibilizados pelo site, e nenhuma implementação pode garantir suporte ilimitado a todos os serviços.
