# NASUNA 4.1 — validação e arquitetura

Base: `nasuna-4.0-funcional-2026-12-28` (`698a34b`). Branch:
`nasuna-4.1-call-of-the-night`. Pacote `br.vitor.nasuna.fila`, versão `4.1`
(`versionCode 41`), Android 10+ (`minSdk 29`, `targetSdk 35`).

## Como funciona

- `SpotifyPlaylistFetcher` consulta metadados em páginas de até 100, seguindo
  o cursor devolvido pelo serviço. A prévia mostra nome, capa, faixa por
  faixa, contagem e duração conhecida. Falha na paginação mantém o que
  já chegou ou usa a prévia do embed, sinalizada como incompleta. O endpoint
  web do provedor é sujeito a mudanças.
- A interface procura fontes em lotes de 12, com até quatro consultas de
  correspondência em paralelo; esse limite é para **metadados**, separado
  das vagas de download. A correspondência Spotify–Archive só apresenta
  fontes com indicação explícita de licença aberta e isola falhas por faixa.
  Disponibilidade de metadados não comprova disponibilidade de áudio. A
  obtenção do áudio utiliza o fluxo HTTPS existente; o Spotify fornece
  apenas metadados.
- `ConcurrencyPolicy` calcula vagas com memória, núcleos, armazenamento,
  largura de banda estimada, rede medida, bateria e temperatura. Os modos
  numéricos definem um teto; os dinâmicos derivam a capacidade dos recursos.
  O HTTP 429 suspende novas admissões do host pelo intervalo solicitado.
- A fila usa as mesmas preferências privadas da 4.0; arquivos parciais
  ficam no app e são retomados com `Range` quando disponível. O serviço
  `dataSync` continua em primeiro plano com ações na notificação e solicita
  reinício ao sistema. Um encerramento forçado exige reabrir o app. A busca
  de fontes da prévia pertence à tela, antes de inserir as transferências
  na fila persistente.
- A biblioteca usa MediaStore como destino e o player do Android para
  tocar arquivos locais. “Compartilhar” usa o seletor do Android.

## Arte e licenças

As ilustrações em SVG inline (cidade noturna, lua e morcego) e o ícone
adaptativo/monocromático vetorial foram desenhados para o projeto. A inspiração
é a atmosfera urbana e vampírica de Nazuna Nanakusa, de *Call of the Night*
(Kotoyama); não há retrato oficial nem imagem da série embutida. Os vetores são
distribuídos junto ao código sob a [licença do repositório](../LICENSE). Capas
de playlist são metadados fornecidos pelo Spotify.

Não havia arte gerada no repositório no ponto de retomada. A geração raster
falhou por credencial/limite do provedor, e Caveman não estava disponível como
skill. O build preserva Java/WebView e o pipeline Termux da 4.0. A integração
local com Skillpedia/Compose não foi usada.

## Verificação

| Evidência | Resultado |
| --- | --- |
| JUnit local | **47 testes** em 2,591 s. Paginação simulada de 10, 50, 100, 250 e 500; fallback, cursor ausente e 429; 8 transferências simultâneas com fixture local e um 404 isolado; vagas adaptativas, liberação de vaga em `Retry-After` e barreira de espaço; regressões de `Range`, HTTPS, tags e matching. |
| Spotify ao vivo | Uma playlist de 200 faixas foi paginada pelo resolvedor Java: 200 linhas, 52.953.000 ms de duração conhecida, sem truncamento. Uma faixa individual foi resolvida com `needs_review` após a correção de matching. A verificação consultou metadados. |
| Build Android local | `./native/build-local.sh`: compila Java, executa JUnit, empacota e verifica a assinatura do APK. A assinatura v3 reutiliza a chave de desenvolvimento da 4.0. |
| Android físico | POCO X7 Pro (2412DPC0AG), Android 16 / HyperOS 3.0, 1220×2712: instalação com `pm install -r` sobre 4.0 bem-sucedida. Durante o envio de uma faixa de teste à fila, `dumpsys` confirmou `.Fila` em primeiro plano após pressionar Home, com `dataSync` e duas ações na notificação. |
| Download ao vivo | Gravação histórica Edison #5161, de 1916, no Internet Archive: a fila mostrou `2,6 MB / 7,0 MB · 36%`, `412 KB/s` instantâneos e ETA de `0:11`. O [estado concluído](qa/4.1/transferencia.png) foi confirmado e o MP3 final com tags tinha **7.392.332 bytes** em `Music/NASUNA`. |
| CI | Workflow configurado para a branch. Sem execução remota verificada, lint/Gradle local ou assinatura de produção. |

APK: `NASUNA-4.1.apk`, também em `Download/NASUNA-4.1.apk` no celular.
SHA-256: `11a8259321db002c26a2a373c6b11ddd75871436d532e2fad33362b3b97e4108`.
A atualização preservou as cinco entradas que já apareciam na biblioteca
da instalação anterior.

### Revisões

- O smoke inicial encontrou uma versão com tom alterado classificada como
  original. O teste de regressão falhou antes da correção; o matching agora
  examina o título e o nome do arquivo. Os metadados individuais do Spotify
  continuam visíveis mesmo quando não há correspondência autorizada.
- A revisão de código apontou corrida no encerramento do serviço, janela de
  admissão via rede móvel, ocupação de vaga durante HTTP 429, truncamento
  silencioso, seleção ignorada na ação de playlist e descarte de entradas
  de biblioteca. O código usa o `startId` no encerramento, vincula conexões
  ao Wi‑Fi quando exigido, devolve a faixa à fila no 429 e corrige os outros
  casos. A corrida e a troca de rede não foram reproduzidas em aparelho.
- Na primeira inspeção visual, o cabeçalho encostava na barra de status,
  rótulos de abas colidiam e o placeholder cortava texto. A segunda build
  ajustou os insets e encurtou os rótulos. A revisão seguinte deixou o
  contador dentro da aba, separou o botão do estado vazio e passou a rolar
  diretamente para a prévia de playlist.

| Tela | Nota visual | Evidência |
| --- | ---: | --- |
| Início | 8,5/10 | [Captura](qa/4.1/inicio.png): marca e arte legíveis, CTA destacado, texto de compatibilidade longo. |
| Prévia Spotify | 8/10 | [Captura](qa/4.1/playlist.png): capa, proprietário, duração e ação em destaque; títulos longos ainda ocupam várias linhas. |
| Downloads | 8/10 | [Captura](qa/4.1/downloads.png): resumo, ações e filtro. O estado vazio deixa visíveis vários comandos desabilitados. |
| Biblioteca | 8/10 | [Captura](qa/4.1/biblioteca.png): acervo preservado, busca e controles visíveis; os cartões ficam altos com três ações. |
| Ajustes | 8/10 | [Captura](qa/4.1/ajustes.png): modos e Wi‑Fi visíveis, opções inferiores requerem rolagem. |
| Sobre | 8,5/10 | [Captura](qa/4.1/sobre.png): arte própria da tela, versão, créditos e limites legíveis. |

As notas são de inspeção visual em retrato no aparelho indicado. Não
equivalem a teste de TalkBack, captura do splash ou auditoria de contraste.

O teste de oito conexões mede paralelismo no servidor JVM de loopback, não
desempenho do rádio ou do Android. Não há medição sustentada de CPU, bateria,
temperatura ou throughput no aparelho. Faltam testes Android de fila de 500
downloads reais, reinício do processo durante transferência, tela bloqueada,
perda e retorno de rede, cancelamento em massa e armazenamento quase cheio.
Uma playlist sem fonte autorizada para cada faixa não pode ser baixada na
íntegra; a prévia separa as faixas prontas e as sem fonte ou para revisão.
