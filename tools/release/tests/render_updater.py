"""Write the updater functions of the English and the Chinese Player, and their check scripts, for Test-UpdateOffer.ps1 and
Test-UpdateDownload.ps1: the same text the builder puts into the manager."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import build_player_v014 as release

output = Path(sys.argv[1])
output.mkdir(parents=True, exist_ok=True)
for name, settings in (('english', 'update-settings.json'), ('chinese', 'chinese/update-settings.json')):
    release.UPDATE_SETTINGS = release.TOOL / settings
    parts = [part for part in release.MANAGER_PARTS if part.startswith('Player-') and part not in ('Player-Upgrade.ps1.in', 'Player-Manager-Main.ps1.in')]
    (output / f'{name}.ps1').write_bytes('\n'.join(map(release.part, parts)).encode('ascii'))
    (output / f'{name}-check.ps1').write_bytes(release.update_check())
