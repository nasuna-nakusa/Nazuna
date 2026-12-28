# NASUNA 3.1

Aplicativo Android para baixar conteúdos de áudio e vídeo de fontes compatíveis com o motor **yt-dlp**, conforme os direitos de uso e termos de cada serviço.

> **Estado:** código-fonte de desenvolvimento. Não há APK pronto neste repositório nem garantia de funcionamento antes da compilação e dos testes em dispositivo.

## Recursos

- Download de faixas isoladas e playlists em fontes suportadas pelo yt-dlp.
- Arquivos organizados com títulos, metadados e, quando possível, nome da playlist.
- Interface responsiva com animações discretas, feedback de progresso e opção de movimento reduzido.
- Compartilhamento de URLs para o aplicativo no Android.
- Detecção de links do Spotify para abertura no aplicativo oficial. **Não exporta música ou playlist do Spotify para MP3.**

## Arquitetura

- Android Java (`app/src/br/vitor/baixador/`)
- Interface HTML, CSS e JavaScript (`app/ui/`)
- Motor yt-dlp, Python e FFmpeg (dependências a serem fornecidas pelo autor)
- Shell e Python para preparação, testes e construção

## Testes

Java (JDK) e, opcionalmente, Node.js:

```bash
bash testar.sh
```

O teste valida regras de URLs, detecção de playlists, percentuais de progresso e sintaxe JavaScript. **Não testa downloads reais nem executa o aplicativo em um Android.**

## Compilar um APK de testes

O ZIP de origem não contém os binários Android necessários. Leia `LEIAME.txt` para a lista de dependências e limitações. Se houver um APK próprio anterior que contenha os mesmos componentes:

```bash
python3 recuperar_runtime.py NASUNA-original.apk
bash testar.sh
bash build.sh
```

`build.sh` pressupõe um sistema Linux com Android SDK e utilitários de compilação. Ele gera um APK de desenvolvimento, não um build de distribuição.

## Licenças e direitos

Código e elementos vetoriais originais sob GPL-3.0, conforme `LICENSE`. As imagens pessoais de terceiros que existiam na cópia recebida foram removidas antes da publicação; a interface usa fundo CSS e vetores próprios. Os componentes de Python, yt-dlp e FFmpeg não estão incluídos neste repositório e mantêm suas licenças próprias.

Use os recursos de download apenas para conteúdo cuja cópia local é permitida.

## Changelog

Veja `MELHORIAS.md` para uma descrição técnica da versão 3.1.
