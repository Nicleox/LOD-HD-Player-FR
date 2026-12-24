"""Make src/main/resources/chinese/traditional.tsv (Simplified to Traditional) and characters-tw.txt (what the font needs for it).

    python traditional_table.py <OpenCC dictionary folder>    both files
    python traditional_table.py                               only characters-tw.txt, after changing traditional-own.tsv or menus-tw.lang

The folder needs STCharacters.txt, STPhrases.txt and TWVariants.txt from OpenCC (Apache License 2.0, https://github.com/BYVoid/OpenCC).
Nothing here comes from the discs. A word is kept if it only has characters that the game can show, and at least one of them has more
than one Traditional form. All other words come out right one character at a time. Afterwards, run chinese_font.py.
"""
import sys
from pathlib import Path

RESOURCES = Path(__file__).resolve().parents[2] / 'src/main/resources/chinese'
HEADER = '''# Simplified to Traditional Chinese (Taiwan), made by tools/lang/traditional_table.py. Don't edit it, use traditional-own.tsv.
# From the OpenCC dictionaries, https://github.com/BYVoid/OpenCC, Apache License 2.0. Only what the game can need, with Taiwan's variants.
'''
COLUMNS = 64


def rows(path):
    for line in path.read_text(encoding='utf-8-sig').splitlines():
        if line and not line.startswith('#'):
            source, targets = line.split('\t')
            yield source, targets.split(' ')


def game_characters():
    return set((RESOURCES / 'characters.txt').read_text(encoding='utf-8')) - {'\n', '\ufffd'}


def table(folder, known):
    variants = {source: targets[0] for source, targets in rows(folder / 'TWVariants.txt')}

    def taiwan(text):
        return ''.join(variants.get(character, character) for character in text)

    result = {}
    ambiguous = set()
    # Some are already Traditional on the discs, and may still have another form in Taiwan
    for character in known & variants.keys():
        result[character] = variants[character]
    for source, targets in rows(folder / 'STCharacters.txt'):
        if source in known:
            result[source] = taiwan(targets[0])
            if len(targets) > 1:
                ambiguous.add(source)
    for source, targets in rows(folder / 'STPhrases.txt'):
        if len(source) == len(targets[0]) and known.issuperset(source) and not ambiguous.isdisjoint(source):
            result[source] = taiwan(targets[0])
    return {source: target for source, target in result.items() if len(source) > 1 or source != target}


def extra_characters(known):
    needed = set()
    for name in 'traditional.tsv', 'traditional-own.tsv':
        for _, targets in rows(RESOURCES / name):
            needed.update(targets[0])
    for line in (RESOURCES / 'menus-tw.lang').read_text(encoding='utf-8').splitlines():
        if not line.startswith('#'):
            needed.update(character for character in line if character > '\x7f')
    return sorted(needed - known)


def write(name, text):
    (RESOURCES / name).write_text(text, encoding='utf-8', newline='\n')


if __name__ == '__main__':
    characters = game_characters()
    if len(sys.argv) > 1:
        words = table(Path(sys.argv[1]), characters)
        write('traditional.tsv', HEADER + ''.join(f'{source}\t{target}\n' for source, target in sorted(words.items())))
        print(len(words), 'words and characters')
    extra = ''.join(extra_characters(characters))
    write('characters-tw.txt', ''.join(extra[i:i + COLUMNS] + '\n' for i in range(0, len(extra), COLUMNS)))
    print(len(extra), 'more characters')
