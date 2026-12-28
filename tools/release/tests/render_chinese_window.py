"""Writes the runtime scripts of the Chinese build into a folder, for Test-ChineseWindow.ps1. With --all, as if chinese/mods.json left no mod out."""
import argparse
import sys
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_player_chinese as chinese
import test_folder

parser = argparse.ArgumentParser()
parser.add_argument('output', type=Path)
parser.add_argument('--all', action='store_true')
arguments = parser.parse_args()
test_folder.check(arguments.output)
if arguments.all:
    chinese.left_out = lambda: ([], [])
chinese.configure()
arguments.output.mkdir(parents=True)
files = chinese.runtime_files()
files.update((name, (chinese.TOOL / name).read_bytes()) for name in ('Style.xaml', 'Cast-Drawing.xaml'))
files['Release-Manager.ps1'] = chinese.edit_manager(chinese.release.render_manager(b'{}', 'sc-hd-player-chinese-v' + chinese.VERSION))
for name, data in files.items():
    (arguments.output / name).write_bytes(data)
