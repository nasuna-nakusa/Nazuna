#!/usr/bin/env python3
"""Recupera os binários originais de um APK do NASUNA criado pelo próprio autor.

Uso: python3 recuperar_runtime.py NASUNA-original.apk
Não altera o APK de origem. Não executa os binários extraídos.
"""
from pathlib import Path
import sys
import zipfile

ASSETS = ["python.zip", "ffmpeg.zip", "yt-dlp.pyz"]
LIBS = ["libpython.so", "libffmpeg.so", "libffprobe.so", "libqjs.so"]


def recuperar(apk):
    destino = Path(__file__).resolve().parent / "build"
    with zipfile.ZipFile(apk) as z:
        fontes = {**{f"assets/{n}": destino / "assets" / n for n in ASSETS},
                  **{f"lib/arm64-v8a/{n}": destino / "lib/arm64-v8a" / n for n in LIBS}}
        faltantes = [nome for nome in fontes if nome not in z.namelist()]
        if faltantes:
            raise ValueError("O APK não contém todos os componentes necessários:\n- " +
                             "\n- ".join(faltantes))
        for nome, saida in fontes.items():
            data = z.read(nome)
            if not data:
                raise ValueError(f"Componente vazio: {nome}")
            if nome.endswith(".so") and not data.startswith(b"\x7fELF"):
                raise ValueError(f"Biblioteca inválida: {nome}")
            if nome.endswith(".zip") and not zipfile.is_zipfile(__import__("io").BytesIO(data)):
                raise ValueError(f"ZIP interno inválido: {nome}")
            saida.parent.mkdir(parents=True, exist_ok=True)
            saida.write_bytes(data)
            print("Extraído:", saida.relative_to(destino.parent))
    print("\nComponentes recuperados. Execute ./build.sh para compilar.")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Uso: python3 recuperar_runtime.py NASUNA-original.apk")
    recuperar(sys.argv[1])
