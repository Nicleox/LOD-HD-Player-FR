"""The Chinese texts of the package. The HD Backgrounds window, the 4K pack page and the start tip have the same keys, placeholders, step numbers
and links as the English. Those and the Setup, updater and what's-new texts keep each script free of the other one's characters. Reads files only. Run: python test_chinese_window_text.py
"""
import json
import re
import sys
import unittest
from pathlib import Path

TOOL = Path(__file__).resolve().parents[1]
REPO = TOOL.parents[1]
CHINESE = TOOL / 'chinese'
WINDOW = TOOL / 'scenery-window-text.json'
PAGE = CHINESE / 'Set up the 4K pack.html'
PACKAGE = CHINESE / 'player-text.json', TOOL / 'update-text.json', CHINESE / 'whats-new.json', CHINESE / 'update-settings.json'
# Mainland words that a reader in Taiwan would not expect, written in Traditional characters.
NOT_TAIWAN = '文件夾 鼠標 屏幕 視頻 默認 軟件 硬件 程序 顯存 顯卡 硬盤 分區 加載 設置 信息 網絡 打開 保存 點擊 菜單 界面 高清 粘貼 卸載 服務器 圖標 光盤 漢化'.split()


def load(path):
    return json.loads(path.read_text(encoding='utf-8'))


def leaves(value, path=''):
    if isinstance(value, dict):
        for key, item in value.items():
            yield from leaves(item, path + '/' + key)
    elif isinstance(value, list):
        for index, item in enumerate(value):
            yield from leaves(item, '%s/%d' % (path, index))
    else:
        yield path, value


def entries(value, path=''):
    """(where, entry) of every entry that has a Simplified and a Traditional text, however deep."""
    if isinstance(value, dict):
        if 'zh' in value or 'tw' in value:
            yield path, value
        else:
            for key, item in value.items():
                yield from entries(item, path + '/' + key)
    elif isinstance(value, list):
        for index, item in enumerate(value):
            yield from entries(item, '%s/%d' % (path, index))


def script_characters():
    """Characters that only Simplified uses, and only Traditional uses, by the game's own conversion table."""
    left, right = set(), set()
    for name in 'traditional.tsv', 'traditional-own.tsv':
        for line in (REPO / 'src/main/resources/chinese' / name).read_text(encoding='utf-8').splitlines():
            if line and not line.startswith('#'):
                simplified, traditional = line.split('\t')[:2]
                left.update(simplified)
                right.update(traditional)
    return left - right, right - left


ONLY_SIMPLIFIED, ONLY_TRADITIONAL = script_characters()


class ChineseWindowText(unittest.TestCase):
    def texts(self):
        """(where, script, text) of every Chinese text."""
        for script in 'zh', 'tw':
            for path, value in leaves(load(CHINESE / ('scenery-window-text.%s.json' % script))['window']):
                yield 'window' + path, script, value
            yield 'page', script, (REPO / 'docs' / ('setup-4k-pack.%s.md' % script)).read_text(encoding='utf-8')
            for name in 'start-tip.json', 'scenery-window-extra.json':
                for key, entry in load(CHINESE / name).items():
                    yield name + '/' + key, script, entry[script]
            for path in PACKAGE:
                for where, entry in entries(load(path)):
                    text = entry[script] if isinstance(entry[script], str) else '\n'.join(entry[script])
                    # The offer to switch the language is written for the reader of the other script.
                    other = {'zh': 'tw', 'tw': 'zh'}[script] if where == '/text/switchLanguage' else script
                    yield path.name + where, other, text

    def test_window_matches_the_english(self):
        english = dict(leaves(load(WINDOW)))
        for script in 'zh', 'tw':
            chinese = dict(leaves(load(CHINESE / ('scenery-window-text.%s.json' % script))))
            self.assertEqual(list(english), list(chinese), script)
            self.assertEqual(chinese['/language'], script)
            for path, value in english.items():
                if not isinstance(value, str):
                    self.assertEqual(value, chinese[path], path)
                    continue
                self.assertTrue(chinese[path].strip(), path)
                self.assertEqual(sorted(re.findall(r'\{\d+\}', value)), sorted(re.findall(r'\{\d+\}', chinese[path])), path)
                self.assertEqual(re.findall(r'^\d+\.  ', value), re.findall(r'^\d+\.  ', chinese[path]), path)
                if path.startswith('/links'):
                    self.assertEqual(value, chinese[path], path)

    def test_the_other_texts_have_every_language(self):
        for name in 'start-tip.json', 'scenery-window-extra.json':
            for key, entry in load(CHINESE / name).items():
                self.assertEqual(['zh', 'tw', 'en'], list(entry), key)
                for script in 'zh', 'tw':
                    self.assertTrue(entry[script].strip(), key)
                    self.assertEqual(sorted(re.findall(r'\{\d+\}', entry['en'])), sorted(re.findall(r'\{\d+\}', entry[script])), key)

    def test_each_script_is_clean(self):
        # The table must be able to tell the scripts apart, or this test proves nothing.
        self.assertTrue(set('设门战闭') <= ONLY_SIMPLIFIED and set('設門戰閉') <= ONLY_TRADITIONAL)
        for where, script, text in self.texts():
            wrong = set(text) & (ONLY_SIMPLIFIED if script == 'tw' else ONLY_TRADITIONAL)
            self.assertFalse(wrong, '%s %s: %s' % (where, script, ''.join(wrong)))
            if script == 'tw':
                self.assertFalse([word for word in NOT_TAIWAN if word in text], where)
                self.assertNotRegex(text, '[“”]', where)
            else:
                self.assertNotRegex(text, '[「」]', where)

    def test_the_texts_of_this_build_replace_real_ones(self):
        english = load(WINDOW)['window']['switches']
        parts = [('en', load(CHINESE / 'scenery-window-en.json')['switches'])]
        mods = load(CHINESE / 'mods.json')
        known = {module['id'] for module in load(TOOL / 'scenery-seed.json')['modules']}
        self.assertLessEqual(set(mods['leaveOut']) | set(mods['texts']), known)
        self.assertLessEqual(set(mods['leaveOut']), set(mods['texts']))
        for texts in mods['texts'].values():
            self.assertTrue(not texts or list(texts) == ['zh', 'tw', 'en'])
            parts += texts.items()
        for script, switches in parts:
            current = english if script == 'en' else load(CHINESE / ('scenery-window-text.%s.json' % script))['window']['switches']
            for switch, entry in switches.items():
                for key, text in entry.items():
                    self.assertNotEqual(current[switch][key], text, switch)
                    self.assertFalse(script != 'en' and set(text) & (ONLY_SIMPLIFIED if script == 'tw' else ONLY_TRADITIONAL), switch)

    def test_the_package_texts_are_covered(self):
        for path in PACKAGE:
            found = list(entries(load(path)))
            self.assertTrue(found, path.name)
            for where, entry in found:
                self.assertTrue(entry.get('zh') and entry.get('tw'), path.name + where)
                self.assertIs(type(entry['zh']), type(entry['tw']), path.name + where)

    def test_the_pack_has_one_name(self):
        for where, script, text in self.texts():
            self.assertNotRegex(text, '背景包', where)
        self.assertNotIn('背景包', (TOOL / 'CHINESE-README.md').read_text(encoding='utf-8'))

    def test_the_page(self):
        page = PAGE.read_text(encoding='utf-8')
        self.assertNotIn('<script', page)
        self.assertNotIn('**', page)
        links = [item['url'] for item in load(WINDOW)['links']]
        parts = dict(re.findall(r'<section id="([^"]+)"[^>]*>\n(.*?)\n</section>', page, re.S))
        self.assertEqual(['zh-Hans', 'zh-Hant', 'en'], list(parts))
        for name, body in parts.items():
            self.assertEqual(links, re.findall(r'href="([^"]+)"', body), name)
            # The same shape as the English: headings, steps, sub-points and file names.
            for tag in 'h1', 'h2', 'ol', 'ul', 'li', 'blockquote':
                self.assertEqual(parts['en'].count('<%s>' % tag), body.count('<%s>' % tag), name + ' ' + tag)
            self.assertEqual(set(re.findall(r'<code>(.*?)</code>', parts['en'])), set(re.findall(r'<code>(.*?)</code>', body)), name)

    def test_the_page_names_what_the_window_shows(self):
        for script in 'zh', 'tw':
            text = (REPO / 'docs' / ('setup-4k-pack.%s.md' % script)).read_text(encoding='utf-8')
            window = load(CHINESE / ('scenery-window-text.%s.json' % script))['window']
            names = [item['name'] for key, item in window['switches'].items() if key not in ('smooth_battles', 'smooth_battles_120', 'hd_effects')]
            self.assertIn('、'.join(names), text)
            for word in (window['labels']['rescan'], window['labels']['save'], window['labels']['allVerified'],
                         window['chips']['verified'], window['chips']['missing']):
                self.assertIn(('“%s”' if script == 'zh' else '「%s」') % word, text)
            for key in 'verified', 'experimental', 'missing':
                self.assertIn(window['chips'][key] + '：', window['legend']['text'])

    def test_the_project_note_is_about_this_build(self):
        sys.path.insert(0, str(TOOL))
        import build_player_chinese as builder
        note = builder.project_notice('0' * 40).decode('ascii')
        self.assertIn('version ' + builder.VERSION, note)
        self.assertIn('Engine commit: ' + '0' * 40, note)
        self.assertNotIn('M3-4B.2', note)


if __name__ == '__main__':
    unittest.main()
