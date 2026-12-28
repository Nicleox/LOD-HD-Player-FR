"""Build the LOD HD Player v0.3.0-beta Full-ZIP release and its latest.json on top of the published v0.2.1-beta ZIP.

The base is the exact published Player v0.2.1-beta ZIP. Only the engine, launcher files, tracked state files,
built-in NPC batches, the seven promoted hero field/battle rigs (six runtime-rig-v5 field heroes and Albert's
battle-rig-v3), and the built-in HD Dragoon actors under assets/actors/ may change or be added. Any unlisted,
missing, or unexpectedly changed file stops the build. The engine is a clean offline build of HEAD.

    python -I build_player_v030.py <Windows x64 Java 25 folder> <v0.2.1 ZIP> <new output folder> \\
        --npc-packages <AI_Models/NPC> --actors <AI_Models/Actors> --ai-models <AI_Models>
"""
import argparse
import json
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import add_dragoons
import build_player_v014 as release
import build_player_v021 as v021
import whats_new
from build_player_v013 import CATALOG, TOOL, encoded, require, sha
from stage_player_v016 import build_jar

release.wrapper = v021.wrapper

# Published v0.2.1-beta ZIP SHA-256.
BASE_SHA = '9346edb5babe455414bd052896664828f570310489e5fc49fefa4bf2ff8341a6'
BASE_RELEASE = 'sc-hd-player-v0.2.1-beta'
VERSION = '0.3.0-beta'
SUMMARY = 'Seven HD Dragoons, updated upright field heroes, Albert swaying battle cape, more HD villagers, and battle and Severed Chains fixes.'
MAX_INDEX_BYTES = 1 << 20

STATE_PREFIXES = v021.STATE_PREFIXES
LAUNCHERS = v021.LAUNCHERS
NPC_PREFIX = 'assets/npc/'
ACTOR_PREFIX = 'assets/actors/'

# The six upright field hero rigs and Albert's battle cape rig promoted in 0.3.0-beta, and the seven base folders they replace.
PROMOTED_PREFIXES = (
    'assets/p218/runtime-rig-v5/',
    'assets/p022/runtime-rig-v5/',
    'assets/p030/runtime-rig-v5/',
    'assets/p042/runtime-rig-v5/',
    'assets/p066/runtime-rig-v5/',
    'assets/p080/runtime-rig-v5/',
    'assets/p204/battle-rig-v3/',
)
REPLACED_PREFIXES = (
    'assets/p218/runtime-rig-v4/',
    'assets/p022/runtime-rig-v4/',
    'assets/p030/runtime-rig-v4/',
    'assets/p042/runtime-rig-v4/',
    'assets/p066/runtime-rig-v4/',
    'assets/p080/runtime-rig-v4/',
    'assets/p204/battle-rig-v2/',
)
PROMOTED_FOLDERS = frozenset(('runtime-rig-v5', 'battle-rig-v3'))

EXPECTED_DRAGOON_ACTORS = (
    'assets/actors/albert-dragoon',
    'assets/actors/dart-dragoon',
    'assets/actors/lavitz-dragoon',
    'assets/actors/meru-dragoon',
    'assets/actors/miranda-dragoon',
    'assets/actors/rose-dragoon',
    'assets/actors/shana-dragoon',
)
EXCLUDED_DRAGOON_ACTORS = frozenset((
    'assets/actors/kongol-dragoon',
    'assets/actors/haschel-dragoon',
    'assets/actors/divine-dragoon',
))


def index_promoted_files(ai_models):
    found = {}
    for folder in ai_models.rglob('*'):
        if folder.is_dir() and not folder.is_symlink() and folder.name in PROMOTED_FOLDERS:
            for path in folder.rglob('*'):
                if path.is_file() and not path.is_symlink():
                    key = (path.parent.name, path.name, sha(path))
                    matches = found.setdefault(key, [])
                    resolved = path.resolve()
                    if all(existing.resolve() != resolved for existing in matches):
                        matches.append(path)
    return found


def resolve_promoted_file(promoted_index, path, digest):
    parts = path.split('/')
    matches = promoted_index.get((parts[-2], parts[-1], digest), [])
    require(bool(matches), f'No hash-matching promoted asset under --ai-models for {path}')
    require(len(matches) == 1,
            f'Multiple files match promoted asset {path}: {", ".join(str(match) for match in matches)}')
    return matches[0]


def validate_hd_actors(catalog, actors_dir, allow_partial_dragoons=False):
    hd_actors = catalog.get('hd_actors')
    require(isinstance(hd_actors, list) and all(isinstance(entry, str) for entry in hd_actors),
            'Catalog must declare hd_actors as a list of folder paths')
    require(len(set(hd_actors)) == len(hd_actors), 'Duplicate entry in catalog hd_actors')
    for entry in hd_actors:
        require(entry.startswith(ACTOR_PREFIX) and '/' not in entry.removeprefix(ACTOR_PREFIX),
                f'Unexpected hd_actors entry: {entry}')
        require(entry not in EXCLUDED_DRAGOON_ACTORS, f'Excluded Dragoon actor listed in catalog: {entry}')
    if allow_partial_dragoons:
        require(set(hd_actors) <= set(EXPECTED_DRAGOON_ACTORS) and len(hd_actors) >= 5,
                f'Unexpected partial Dragoon actor set: {hd_actors}')
    else:
        require(sorted(hd_actors) == sorted(EXPECTED_DRAGOON_ACTORS),
                f'Expected all seven 0.3 Dragoon actors in catalog hd_actors, got {hd_actors}')

    assets = catalog['assets']
    actor_folders = set(hd_actors)
    for folder in hd_actors:
        folder_prefix = f'{folder}/'
        catalog_files = {path.removeprefix(folder_prefix): digest
                         for path, digest in assets.items() if path.startswith(folder_prefix)}
        for required_file in ('actor.json', 'body.glb', 'rig.json'):
            require(required_file in catalog_files, f'Missing catalog asset for actor: {folder}/{required_file}')
        if actors_dir is not None:
            on_disk = actors_dir / folder.removeprefix(ACTOR_PREFIX)
            pkg = add_dragoons.read_dragoon_package(on_disk)
            require(f"{ACTOR_PREFIX}{pkg['folder_name']}" == folder,
                    f"Actor folder {on_disk} targets {pkg['form']!r}, expected {folder}")
            require(pkg['files'] == catalog_files,
                    f"Actor folder {on_disk} does not match catalog: disk={sorted(pkg['files'])}, catalog={sorted(catalog_files)}")

    for path in assets:
        if path.startswith(ACTOR_PREFIX):
            folder = '/'.join(path.split('/')[:3])
            require(folder in actor_folders, f'Asset under {ACTOR_PREFIX} is not listed in hd_actors: {path}')


def check_unlisted_rows(rows, catalog, engine_path):
    """Stop if any runtime asset or state file in the package is unlisted in the catalog."""
    catalog_assets = catalog['assets']
    catalog_state = catalog['state_files']
    for path in rows:
        if path.startswith('runtime/assets/'):
            rel = path.removeprefix('runtime/')
            require(rel in catalog_assets, f'Unlisted runtime asset in package: {path}')
        elif path.startswith('state/'):
            rel = path.removeprefix('state/')
            require(rel in catalog_state or rel == '.hd-state-v1', f'Unlisted state file in package: {path}')
    require(f'runtime/{engine_path}' in rows, f'Missing engine JAR in package: {engine_path}')


def check_index_size(index, version):
    """Refuse an oversized distribution-index.json before write_release writes any output file."""
    settings = release.update_settings()
    preview_rows = list(index['files'])
    if any(row['path'] == 'runtime/HD Backgrounds.cmd' for row in preview_rows):
        command = release.wrapper('Backgrounds')
        preview_rows.append(dict(path='runtime/commands/backgrounds.cmd.txt', installAs='HD Backgrounds.cmd',
                                 bytes=len(command), kind='object', sha256=sha(command)))
    for name, data in release.installed_front().items():
        preview_rows.append(dict(path=name, bytes=len(data), kind='object', sha256=sha(data)))
    for name, data in (('Update-Check.ps1', release.update_check()),
                       *((name, (TOOL / name).read_bytes()) for name in ('Player-Window.ps1', 'Style.xaml'))):
        preview_rows.append(dict(path=f'runtime/{name}', bytes=len(data), kind='object', sha256=sha(data)))
    preview_rows.sort(key=lambda row: row['path'].encode('utf-8'))
    preview = dict(index, release=f"{settings['releasePrefix']}{version}", files=preview_rows)
    index_size = len(encoded(preview))
    require(index_size <= MAX_INDEX_BYTES,
            f'distribution-index.json is too large for the updaters ({index_size} bytes > {MAX_INDEX_BYTES})')
    return index_size


def build(jdk, base_path, output, npc_packages=None, actors_dir=None, ai_models=None, allow_partial_dragoons=False):
    require(sha(base_path) == BASE_SHA, f'Expected the exact published {BASE_RELEASE} ZIP')
    require('severed_chains_windows' not in str(output.resolve()).casefold(), 'Refusing the protected installation')
    require(not release.git('status', '--porcelain'), 'Commit every change before packaging')
    commit = release.git('rev-parse', 'HEAD')
    jar = build_jar(jdk, commit)
    catalog = json.loads(CATALOG.read_bytes())
    validate_hd_actors(catalog, actors_dir, allow_partial_dragoons=allow_partial_dragoons)
    sources = {}
    promoted_index = None

    with zipfile.ZipFile(base_path) as base:
        index = json.loads(base.read('distribution-index.json'))
        require(index['release'] == BASE_RELEASE, 'Unexpected base release')
        rows = {row['path']: row for row in index['files']}

        def add(path, data):
            digest = sha(data)
            rows[path] = dict(path=path, bytes=len(data), kind='object', sha256=digest)
            sources[digest] = data

        def add_file(path, source_file, expected_digest):
            digest = sha(source_file)
            require(digest == expected_digest, f'Asset differs from the catalog: {path}')
            rows[path] = dict(path=path, bytes=source_file.stat().st_size, kind='object', sha256=digest)
            sources[digest] = source_file

        # Remove only explicitly replaceable base assets that are no longer in the catalog.
        removable = (NPC_PREFIX, ACTOR_PREFIX, *REPLACED_PREFIXES)
        for path in [p for p in rows if p.startswith('runtime/') and p.removeprefix('runtime/').startswith(removable)
                     and p.removeprefix('runtime/') not in catalog['assets']]:
            del rows[path]

        for prefix, files in (('runtime/', catalog['assets']), ('state/', catalog['state_files'])):
            for path, digest in files.items():
                current = rows.get(prefix + path, {}).get('sha256')
                if prefix == 'runtime/' and current != digest:
                    if path.startswith(NPC_PREFIX):
                        require(npc_packages is not None, f'Give --npc-packages for the new asset {path}')
                        source_file = npc_packages / path.removeprefix(NPC_PREFIX)
                        require(source_file.is_file() and not source_file.is_symlink(), f'Missing NPC asset: {source_file}')
                        add_file(prefix + path, source_file, digest)
                    elif path.startswith(ACTOR_PREFIX):
                        require(actors_dir is not None, f'Give --actors for the new Dragoon asset {path}')
                        source_file = actors_dir / path.removeprefix(ACTOR_PREFIX)
                        require(source_file.is_file() and not source_file.is_symlink(), f'Missing actor asset: {source_file}')
                        add_file(prefix + path, source_file, digest)
                    elif path.startswith(PROMOTED_PREFIXES):
                        require(ai_models is not None, f'Give --ai-models for the promoted asset {path}')
                        if promoted_index is None:
                            promoted_index = index_promoted_files(ai_models)
                        source_file = resolve_promoted_file(promoted_index, path, digest)
                        add_file(prefix + path, source_file, digest)
                if prefix == 'state/' and path.startswith(STATE_PREFIXES) and current != digest:
                    committed = v021.blobs(commit, [path])[path]
                    data = next((form for form in v021.line_forms(committed, path) if sha(form) == digest), None)
                    require(data is not None, f'The built commit does not match the catalog pin: {path}')
                    add(prefix + path, data)
                    print(f'STATE_FILE_UPDATED={path}')
                require(prefix + path in rows, f'Missing catalog file in package: {path}')
                require(rows[prefix + path]['sha256'] == digest, f'Catalog file differs from the base: {path}')

        lock = json.loads(base.read(release.object_name(rows['runtime/runtime-lock.json']['sha256'])))
        engine = lock['classpath'][0]
        require(engine['role'] == 'engine', 'Unexpected base runtime lock')
        del rows['runtime/' + engine['path']]
        name = f'lod-game-{commit}.jar'
        data = jar.read_bytes()
        engine.update(component=commit, file=name, path=name, bytes=len(data), sha256=sha(data))
        add('runtime/' + name, data)
        add('runtime/runtime-lock.json', json.dumps(lock, indent=2).encode('utf-8'))
        for launcher in LAUNCHERS:
            add('runtime/' + launcher, (TOOL / launcher).read_bytes())
        # write_release adds this release's copies of these. The 0.2.1 base already has the updater window files.
        for front in (*release.installed_front(), 'runtime/commands/backgrounds.cmd.txt',
                      'runtime/Update-Check.ps1', 'runtime/Player-Window.ps1', 'runtime/Style.xaml'):
            del rows[front]
        check_unlisted_rows(rows, catalog, name)
        v021.check_state_files(commit, catalog, rows,
                               lambda digest: sources[digest] if digest in sources else base.read(release.object_name(digest)))
        index.update(built_commit=commit, runtime_lock_sha256=rows['runtime/runtime-lock.json']['sha256'],
                     catalog_sha256=sha(CATALOG), files=list(rows.values()))
        # The test fixture of the Chinese project's settings must never reach players, and the English updater has no Chinese in it.
        require(not any('fixtures' in path.lower() or 'chinese' in path.lower() for path in rows),
                'A test fixture or Chinese file is in the package')
        for part in (*release.MANAGER_PARTS, 'Update-Check.ps1.in'):
            text = release.part(part)
            require(text.isascii() and not any(item in text for item in ('Player-Chinese', 'player-chinese')),
                    f'Chinese text or address in {part}')
        news = whats_new.read(TOOL / 'whats-new.json', VERSION, ['en'])
        check_index_size(index, VERSION)
        target_path = release.write_release(output, index, sources, base, VERSION, SUMMARY, news=news, edit=v021.add_start_tip)
        with zipfile.ZipFile(target_path) as bundle:
            index_size = bundle.getinfo('distribution-index.json').file_size
        if index_size > MAX_INDEX_BYTES:
            for written in (target_path, output / 'latest.json', output / 'SHA256SUMS.txt'):
                if written.exists():
                    written.unlink()
            sys.exit(f'distribution-index.json is too large for the updaters ({index_size} bytes > {MAX_INDEX_BYTES})')
        return target_path


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('jdk', type=Path)
    parser.add_argument('base', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--npc-packages', type=Path, help='folder written by add_npc_batch.py (e.g. AI_Models/NPC)')
    parser.add_argument('--actors', type=Path, help='folder written by add_dragoons.py (e.g. AI_Models/Actors)')
    parser.add_argument('--ai-models', type=Path, help='AI_Models folder containing promoted runtime-rig-v5 and battle-rig-v3 files')
    parser.add_argument('--allow-partial-dragoons', action='store_true',
                        help='allow a pre-final test build with 5-6 Dragoons instead of all 7')
    arguments = parser.parse_args()
    package = build(arguments.jdk.resolve(), arguments.base, arguments.output,
                    npc_packages=arguments.npc_packages, actors_dir=arguments.actors,
                    ai_models=arguments.ai_models, allow_partial_dragoons=arguments.allow_partial_dragoons)
    print(f'{package} ({package.stat().st_size:,} bytes)')
