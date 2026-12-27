"""Builds the Chinese build's 'Set up the 4K pack.html': Simplified, Traditional and English on one page, with links between them at the top.

The three markdown files are the only source. The page style and the markdown conversion come from the English project's make_setup_page.py.
Until that file is part of this branch, give the folder of a checkout that has it.
Usage: python make_setup_page.py [checkout of the English project]
"""
import importlib.util
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[2]
TARGET = HERE / 'Set up the 4K pack.html'
FONTS = {'zh-Hans': '"Segoe UI","Microsoft YaHei UI",sans-serif', 'zh-Hant': '"Segoe UI","Microsoft JhengHei UI",sans-serif', 'en': '"Segoe UI",sans-serif'}
PARTS = (('zh-Hans', '简体中文', 'setup-4k-pack.zh.md'), ('zh-Hant', '繁體中文', 'setup-4k-pack.tw.md'), ('en', 'English', 'setup-4k-pack.md'))


def build(english=REPO):
    english = Path(english)
    spec = importlib.util.spec_from_file_location('english_setup_page', english / 'tools' / 'release' / 'make_setup_page.py')
    page = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(page)
    sections = []
    for language, _, name in PARTS:
        folder = english if language == 'en' else REPO
        converted = page.convert((folder / 'docs' / name).read_text(encoding='utf-8'))
        body = re.search(r'<main>\n(.*)\n</main>', converted, re.S).group(1)
        sections.append('<section id="%s" lang="%s">\n%s\n</section>' % (language, language, body))
    links = ' · '.join('<a href="#%s" lang="%s">%s</a>' % (language, language, label) for language, label, _ in PARTS)
    style = page.STYLE + 'section+section{margin-top:4em;border-top:1px solid #333b4d;padding-top:2em}' + ''.join(
        ':lang(%s){font-family:%s}' % item for item in FONTS.items()) + 'code{font-family:Consolas,monospace!important}'
    return ('<!DOCTYPE html>\n<html lang="zh-Hans"><head><meta charset="utf-8"><title>安装 4K 资源包 / 安裝 4K 資源包 / Set up the 4K pack</title>'
            '<meta name="viewport" content="width=device-width,initial-scale=1"><style>%s</style></head>\n<body><main>\n<nav>%s</nav>\n%s\n</main></body></html>\n'
            % (style, links, '\n'.join(sections)))


if __name__ == '__main__':
    TARGET.write_bytes(build(*sys.argv[1:2]).encode('utf-8'))
