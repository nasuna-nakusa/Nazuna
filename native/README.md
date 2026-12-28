# NASUNA 4.0 — módulo Android

Abra `native` no Android Studio com JDK 17, SDK 35 e Gradle 8.10.2. Comandos de CI:

```bash
gradle -p native testDebugUnitTest
gradle -p native lintDebug
gradle -p native assembleDebug
```

Sem Gradle (Termux/JDK + build-tools), use `./native/build-local.sh` a partir da raiz do
repositório: ele compila, roda os testes JUnit, empacota o DEX, compila recursos, assina
com uma chave local de desenvolvimento (ignorada pelo git), verifica a assinatura e gera
`NASUNA-4.0.apk` na raiz.

- Código: `src/main/java/br/vitor/nasuna/fila/` (sem dependências em runtime).
- Interface: `src/main/assets/index.html` (WebView local isolada, CSP, sem rede).
- Recursos: `src/main/res/` (ícones vetoriais e tema; as fotos pessoais `fundo.jpg` e
  `logo.jpg` não existem no repositório público).
- Testes JVM: `src/test/java/br/vitor/nasuna/fila/` (31 testes).
- Documentação: `../README.md`, `../docs/architecture.md`, `../docs/RELATORIO-TESTES.md`.

O módulo legado `app/` (versão 3.1) permanece apenas como referência histórica e não é
usado pelo build 4.0.
