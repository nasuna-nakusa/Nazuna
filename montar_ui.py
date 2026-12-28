"""Copia a interface (HTML e imagens) para build/assets/ui."""
import pathlib, shutil
d = pathlib.Path("build/assets/ui")
shutil.rmtree(d, ignore_errors=True)
shutil.copytree("app/ui", d)
