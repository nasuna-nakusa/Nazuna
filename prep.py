"""Reempacota os zips do repositório: links simbólicos viram uma lista SYMLINKS.txt."""
import stat, sys, zipfile
src, dst = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(src) as a, zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as b:
    # partes do pacote que o yt-dlp não usa (instaladores e arquivos de desenvolvimento)
    fora = ("usr/lib/python3.11/site-packages/", "usr/lib/python3.11/distutils/",
            "usr/lib/python3.11/lib2to3/", "usr/lib/python3.11/ensurepip/",
            "usr/lib/python3.11/test/", "usr/lib/python3.11/idlelib/",
            "usr/lib/python3.11/tkinter/", "usr/lib/python3.11/pydoc_data/",
            "usr/include/", "__MACOSX/")
    links = []
    for i in a.infolist():
        if i.filename.startswith(fora):
            continue
        if stat.S_ISLNK(i.external_attr >> 16):
            links.append(f"{i.filename}\t{a.read(i).decode()}")
        elif not i.is_dir():
            b.writestr(i.filename, a.read(i))
    b.writestr("SYMLINKS.txt", "\n".join(links))
    print(dst, "links:", len(links), "arquivos:", len(b.namelist()))
