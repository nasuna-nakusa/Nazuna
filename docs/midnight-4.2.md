# NASUNA 4.2 — Midnight

- Base: 4.1 (`7d0fcd3125c409a1736d2d61ad52cbc96972b739`).
- Tema único escolhido pelo usuário, foto de Nazuna fornecida por ele. Capa offline, ícone e splash usam a mesma imagem. Direitos da personagem e imagem pertencem a seus respectivos titulares; não é uma edição oficial.
- Navegação inferior, atalhos de fila e biblioteca, resumo e recentes baseados exclusivamente no snapshot nativo. A tela Sobre está nos Ajustes.
- Sem alterações no código Java, provedores, motor de downloads, permissões, pacote ou CSP. A imagem da WebView é embutida como data URI para não exigir acesso adicional a arquivos/rede.
- Verificação local: sintaxe JavaScript, IDs/destinos e opções de concorrência, igualdade do CSP, igualdade dos bytes da capa e funções de núcleo preservadas. Chromium local não possui o executável necessário para teste visual; compilação e testes Android dependem de CI ou Termux.

## Termux

No clone existente, faça `git fetch origin`, `git switch --track origin/nasuna-4.2-midnight` e `bash native/build-local.sh`. Use a mesma chave local da versão anterior para atualizar sem desinstalar. O script gera `NASUNA-4.2.apk` e verifica sua assinatura.
