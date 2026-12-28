#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
TEMP="$(mktemp -d)"
trap 'rm -rf "$TEMP"' EXIT
javac -encoding UTF-8 -d "$TEMP" \
  app/src/br/vitor/baixador/Links.java tests/LinksTest.java
java -cp "$TEMP" br.vitor.baixador.LinksTest
if command -v node >/dev/null 2>&1; then
  python3 - "$TEMP" <<'PY'
from pathlib import Path
import re, sys
s=Path('app/ui/index.html').read_text(encoding='utf-8')
js=re.search(r'<script>(.*?)</script>',s,re.S)
if not js: raise SystemExit('script inline não encontrado')
Path(sys.argv[1],'ui.js').write_text(js.group(1),encoding='utf-8')
PY
  node --check "$TEMP/ui.js"
  echo 'OK: JavaScript verificado.'
fi
