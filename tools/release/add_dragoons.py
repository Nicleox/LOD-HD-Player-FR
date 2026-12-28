"""Add finished Dragoon actor packages to the release catalog and copy them to the shipped actors folder.

Each input folder is either a Dragoon package folder (holding actor.json) or a parent folder holding a single
Dragoon package subfolder. Every file hash is verified against actor.json, duplicate character targets are refused,
local paths are refused, and the copied files are re-hashed after copying.

Safe to run with five Dragoons, then again with seven (or to re-run after a package is updated): the catalog's
hd_actors list and assets/actors/* entries are replaced with the verified set passed on this run, and each
target folder under <actors folder> is updated atomically only when its contents differ.

    python -I add_dragoons.py <actors folder> <package folder> [<package folder> ...] [--catalog <release-catalog-v1.json>]
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

CATALOG = Path(__file__).resolve().parents[2] / 'src/main/resources/legend/game/release/release-catalog-v1.json'
ACTOR_PREFIX = 'assets/actors/'
SHIPPED_DRAGOON_FORMS = frozenset(('dart', 'lavitz', 'albert', 'shana', 'miranda', 'rose', 'meru'))
EXCLUDED_DRAGOON_FORMS = frozenset(('kongol', 'haschel', 'divine'))
DRAGOON_FORMS = SHIPPED_DRAGOON_FORMS | EXCLUDED_DRAGOON_FORMS
ACTOR_ID = re.compile(r'[a-z0-9_-]+')
FILE_NAME = re.compile(r'[A-Za-z0-9_-][A-Za-z0-9_.-]{0,126}')
HEX64 = re.compile(r'[0-9a-f]{64}')
LOCAL_PATH = re.compile(rb'[A-Za-z]:(?:\\|/)(?!/)|\\\\|/Users/|/home/')
MAX_JSON_BYTES = 65536
MAX_RIG_BYTES = 262144
MAX_GLB_BYTES = 128 * 1024 * 1024


def require(condition, message):
    if not condition:
        sys.exit(message)


def sha(data):
    if isinstance(data, Path):
        with data.open('rb') as stream:
            return hashlib.file_digest(stream, 'sha256').hexdigest()
    return hashlib.sha256(data).hexdigest()


def parse_strict_json(raw, label):
    def no_duplicates(pairs):
        out = {}
        for key, value in pairs:
            require(key not in out, f'Duplicate JSON key {key!r} in {label}')
            out[key] = value
        return out

    try:
        value = json.loads(raw.decode('utf-8'), object_pairs_hook=no_duplicates)
    except (UnicodeDecodeError, json.JSONDecodeError) as error:
        sys.exit(f'Invalid JSON in {label}: {error}')
    require(isinstance(value, dict), f'Expected a JSON object in {label}')
    return value


def require_file_name(name, label):
    require(isinstance(name, str) and FILE_NAME.fullmatch(name) and not name.endswith('.'),
            f'Invalid file name {name!r} in {label}')


def require_sha(value, label):
    require(isinstance(value, str) and HEX64.fullmatch(value), f'Invalid SHA-256 in {label}')


def check_no_local_path(raw, label):
    require(not LOCAL_PATH.search(raw), f'A local path would be published in {label}')


def check_ordinary_file(path, limit, label):
    require(path.exists() and not path.is_symlink() and path.is_file(), f'Missing or linked file: {label}')
    size = path.stat().st_size
    require(0 < size <= limit, f'File size out of bounds ({size} bytes) for {label}')


def check_glb(path, expected_sha, label):
    check_ordinary_file(path, MAX_GLB_BYTES, label)
    require(sha(path) == expected_sha, f'SHA-256 mismatch for {label}')
    with path.open('rb') as stream:
        header = stream.read(20)
        require(len(header) == 20 and header[:4] == b'glTF' and header[16:20] == b'JSON',
                f'Not a binary glTF file: {label}')
        json_len = int.from_bytes(header[12:16], 'little')
        require(0 < json_len <= 16 * 1024 * 1024, f'Invalid glTF JSON chunk size in {label}')
        check_no_local_path(stream.read(json_len), label)


def check_scenes(path, parts, label):
    check_ordinary_file(path, MAX_JSON_BYTES, label)
    raw = path.read_bytes()
    check_no_local_path(raw, label)
    config = parse_strict_json(raw, label)
    require(set(config) == {'scenes'} and isinstance(config['scenes'], list), f'Invalid scenes structure in {label}')
    seen = set()
    for item in config['scenes']:
        require(isinstance(item, dict) and set(item) <= {'package', 'file', 'sha256', 'fingerprint', 'normal', 'extra_parts'},
                f'Invalid scene entry in {label}')
        pack = item.get('package')
        require(isinstance(pack, int) and not isinstance(pack, bool) and 0 <= pack <= 999999 and pack not in seen,
                f'Invalid or duplicate scene package in {label}')
        seen.add(pack)
        file_index = item.get('file')
        require(isinstance(file_index, int) and not isinstance(file_index, bool) and 0 <= file_index <= 65535,
                f'Invalid scene file index in {label}')
        require_sha(item.get('sha256'), f'{label} scene {pack} sha256')
        require_sha(item.get('fingerprint'), f'{label} scene {pack} fingerprint')
        if 'normal' in item:
            normal = item['normal']
            require(isinstance(normal, dict) and set(normal) == {'file', 'parts', 'sha256', 'fingerprint'},
                    f'Invalid normal scene entry in {label}')
            n_file = normal['file']
            n_parts = normal['parts']
            require(isinstance(n_file, int) and not isinstance(n_file, bool) and 0 <= n_file <= 65535 and n_file != file_index,
                    f'Invalid normal scene file in {label}')
            require(isinstance(n_parts, int) and not isinstance(n_parts, bool) and 1 <= n_parts <= 64,
                    f'Invalid normal scene parts in {label}')
            require_sha(normal['sha256'], f'{label} scene {pack} normal sha256')
            require_sha(normal['fingerprint'], f'{label} scene {pack} normal fingerprint')
        if 'extra_parts' in item:
            extras = item['extra_parts']
            require(isinstance(extras, list), f'Invalid extra_parts in {label}')
            scene_parts = parts + len(extras)
            require(scene_parts <= 64, f'Too many scene parts in {label}')
            seen_extra = set()
            for entry in extras:
                require(isinstance(entry, int) and not isinstance(entry, bool) and 0 <= entry < scene_parts and entry not in seen_extra,
                        f'Invalid extra_part in {label}')
                seen_extra.add(entry)
    return sha(raw)


def resolve_package_dir(folder):
    require(folder.exists() and not folder.is_symlink() and folder.is_dir(), f'Not a package folder: {folder}')
    if (folder / 'actor.json').exists():
        return folder
    children = [child for child in folder.iterdir() if not child.is_symlink()]
    dirs = [child for child in children if child.is_dir() and (child / 'actor.json').exists()]
    require(len(children) == 1 and len(dirs) == 1,
            f'Expected actor.json in {folder} or in its single subfolder')
    return dirs[0]


def read_dragoon_package(folder):
    package_dir = resolve_package_dir(folder)
    actor_path = package_dir / 'actor.json'
    check_ordinary_file(actor_path, MAX_JSON_BYTES, str(actor_path))
    actor_raw = actor_path.read_bytes()
    check_no_local_path(actor_raw, str(actor_path))
    manifest = parse_strict_json(actor_raw, str(actor_path))

    allowed_root = {'schema', 'id', 'label', 'domain', 'target', 'mesh', 'driver',
                    'visibility_groups', 'retained_native_parts', 'sockets', 'additive_materials'}
    require(set(manifest) <= allowed_root, f'Unexpected keys in {actor_path}')
    require(manifest.get('schema') == 'lod-hd-actor-v2' and manifest.get('domain') == 'battle',
            f'Expected lod-hd-actor-v2 battle actor in {actor_path}')
    actor_id = manifest.get('id')
    require(isinstance(actor_id, str) and ACTOR_ID.fullmatch(actor_id), f'Invalid actor id in {actor_path}')

    target = manifest.get('target')
    require(isinstance(target, dict) and set(target) == {'dragoon', 'native_parts', 'native_fingerprint', 'native_model_sha256'},
            f'Invalid Dragoon target in {actor_path}')
    form = target['dragoon']
    require(form not in EXCLUDED_DRAGOON_FORMS, f'Excluded Dragoon form {form!r} in {actor_path}')
    require(form in SHIPPED_DRAGOON_FORMS, f'Unknown Dragoon form {form!r} in {actor_path}')
    parts = target['native_parts']
    require(isinstance(parts, int) and not isinstance(parts, bool) and 1 <= parts <= 64,
            f'Invalid native_parts in {actor_path}')
    require_sha(target['native_fingerprint'], f'{actor_path} native_fingerprint')
    require_sha(target['native_model_sha256'], f'{actor_path} native_model_sha256')

    mesh = manifest.get('mesh')
    require(isinstance(mesh, dict) and set(mesh) == {'glb', 'glb_sha256', 'pbr', 'backface_culling'},
            f'Invalid mesh block in {actor_path}')
    glb_name = mesh['glb']
    require_file_name(glb_name, str(actor_path))
    require_sha(mesh['glb_sha256'], f'{actor_path} glb_sha256')
    require(isinstance(mesh['pbr'], bool) and isinstance(mesh['backface_culling'], bool),
            f'Invalid mesh flags in {actor_path}')

    driver = manifest.get('driver')
    require(isinstance(driver, dict) and set(driver) == {'tier', 'rig_file', 'rig_sha256'},
            f'Invalid driver block in {actor_path}')
    tier = driver['tier']
    require(tier in ('flat_parts', 'live_rig'), f'Invalid driver tier in {actor_path}')
    rig_name = driver['rig_file']
    require_file_name(rig_name, str(actor_path))
    require_sha(driver['rig_sha256'], f'{actor_path} rig_sha256')

    expected_files = {'actor.json': sha(actor_raw)}
    glb_path = package_dir / glb_name
    check_glb(glb_path, mesh['glb_sha256'], str(glb_path))
    expected_files[glb_name] = mesh['glb_sha256']

    rig_path = package_dir / rig_name
    check_ordinary_file(rig_path, MAX_RIG_BYTES, str(rig_path))
    rig_raw = rig_path.read_bytes()
    require(sha(rig_raw) == driver['rig_sha256'], f'SHA-256 mismatch for {rig_path}')
    check_no_local_path(rig_raw, str(rig_path))
    rig = parse_strict_json(rig_raw, str(rig_path))
    require(rig.get('mode') == f'{tier}_v1' and rig.get('native_parts') == parts,
            f'Rig metadata disagrees with actor.json in {rig_path}')
    expected_files[rig_name] = driver['rig_sha256']

    sockets = manifest.get('sockets', [])
    require(isinstance(sockets, list), f'Invalid sockets list in {actor_path}')
    for socket in sockets:
        require(isinstance(socket, dict), f'Invalid socket entry in {actor_path}')
        prop_name = socket.get('prop_glb')
        prop_sha = socket.get('prop_sha256')
        require_file_name(prop_name, str(actor_path))
        require_sha(prop_sha, f'{actor_path} prop_sha256')
        prop_path = package_dir / prop_name
        check_glb(prop_path, prop_sha, str(prop_path))
        expected_files[prop_name] = prop_sha

    scenes_path = package_dir / 'dragoon-scenes.json'
    if scenes_path.exists() or scenes_path.is_symlink():
        expected_files['dragoon-scenes.json'] = check_scenes(scenes_path, parts, str(scenes_path))

    actual_entries = sorted(entry.name for entry in package_dir.iterdir())
    require(actual_entries == sorted(expected_files),
            f'Unexpected or missing files in {package_dir}: got {actual_entries}, expected {sorted(expected_files)}')

    return {
        'form': form,
        'id': actor_id,
        'folder_name': f'{form}-dragoon',
        'source': package_dir,
        'files': expected_files,
    }


def matches_destination(target_dir, expected_files):
    if not target_dir.is_dir() or target_dir.is_symlink():
        return False
    actual = sorted(entry.name for entry in target_dir.iterdir())
    if actual != sorted(expected_files):
        return False
    for name, expected_sha in expected_files.items():
        path = target_dir / name
        if path.is_symlink() or not path.is_file() or sha(path) != expected_sha:
            return False
    return True


def write_catalog_atomic(catalog_path, catalog):
    payload = (json.dumps(catalog, indent=2) + '\n').encode('utf-8')
    fd, tmp_name = tempfile.mkstemp(prefix=f'.{catalog_path.name}.', suffix='.tmp', dir=catalog_path.parent)
    tmp_path = Path(tmp_name)
    try:
        with os.fdopen(fd, 'wb') as stream:
            stream.write(payload)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(tmp_path, catalog_path)
    except BaseException:
        if tmp_path.exists():
            try:
                tmp_path.unlink()
            except OSError:
                pass
        raise


def stage_actor_folder(package, actors_root):
    target = actors_root / package['folder_name']
    if target.exists() and target.resolve() == package['source'].resolve():
        require(matches_destination(target, package['files']), f'In-place verification failed: {target}')
        return None
    if matches_destination(target, package['files']):
        return None
    if target.exists() or target.is_symlink():
        require(not target.is_symlink() and target.is_dir(), f'Refusing non-directory destination: {target}')
    actors_root.mkdir(parents=True, exist_ok=True)
    stage = Path(tempfile.mkdtemp(prefix=f".{package['folder_name']}-", dir=actors_root))
    try:
        for name, expected_sha in sorted(package['files'].items()):
            src = package['source'] / name
            dst = stage / name
            shutil.copyfile(src, dst)
            require(sha(dst) == expected_sha, f'Copied file hash mismatch: {dst}')
    except BaseException:
        shutil.rmtree(stage, ignore_errors=True)
        raise
    return stage


def add_dragoons(actors_root, package_folders, catalog_path, replace_set=False):
    require(bool(package_folders), 'Give at least one Dragoon package folder.')
    packages = {}
    for folder in package_folders:
        package = read_dragoon_package(folder)
        form = package['form']
        require(form not in packages,
                f'Two packages target the same Dragoon ({form}): {packages[form]["source"]} and {package["source"]}'
                if form in packages else '')
        packages[form] = package

    catalog = parse_strict_json(catalog_path.read_bytes(), str(catalog_path))
    existing_actors = catalog.get('hd_actors', [])
    require(isinstance(existing_actors, list) and all(isinstance(entry, str) for entry in existing_actors),
            f'Invalid hd_actors in {catalog_path}')
    new_actor_dirs = {f"{ACTOR_PREFIX}{pkg['folder_name']}" for pkg in packages.values()}
    dropped = sorted(set(existing_actors) - new_actor_dirs)
    require(replace_set or not dropped,
            f'Refusing to drop existing Dragoon(s) from catalog without --replace-set: {", ".join(dropped)}')

    # Stage all changed folders first so a staging error never leaves partial folder updates.
    staged = {}
    try:
        for form in sorted(packages):
            staged[form] = stage_actor_folder(packages[form], actors_root)
    except BaseException:
        for stage in staged.values():
            if stage is not None and stage.exists():
                shutil.rmtree(stage, ignore_errors=True)
        raise

    swapped = []
    statuses = {}
    try:
        for form in sorted(packages):
            package = packages[form]
            stage = staged[form]
            if stage is None:
                statuses[form] = 'unchanged'
                continue
            target = actors_root / package['folder_name']
            backup = None
            if target.exists() or target.is_symlink():
                require(not target.is_symlink() and target.is_dir(), f'Refusing non-directory destination: {target}')
                backup = actors_root / f".{package['folder_name']}.old-{stage.name.split('-')[-1]}"
                target.rename(backup)
            swapped.append((target, backup))
            stage.rename(target)
            require(matches_destination(target, package['files']), f'Post-copy verification failed: {target}')
            statuses[form] = 'updated'

        assets = {path: digest for path, digest in catalog['assets'].items() if not path.startswith(ACTOR_PREFIX)}
        hd_actors = []
        for form in sorted(packages):
            package = packages[form]
            rel_dir = f"{ACTOR_PREFIX}{package['folder_name']}"
            hd_actors.append(rel_dir)
            for name, digest in sorted(package['files'].items()):
                assets[f'{rel_dir}/{name}'] = digest

        catalog['assets'] = dict(sorted(assets.items()))
        catalog['hd_actors'] = sorted(hd_actors)
        write_catalog_atomic(catalog_path, catalog)
    except BaseException:
        for stage in staged.values():
            if stage is not None and stage.exists():
                shutil.rmtree(stage, ignore_errors=True)
        for target, backup in reversed(swapped):
            if target.exists():
                shutil.rmtree(target, ignore_errors=True)
            if backup is not None and backup.exists():
                backup.rename(target)
        raise

    for _, backup in swapped:
        if backup is not None and backup.exists():
            shutil.rmtree(backup)

    return packages, statuses


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('actors_folder', type=Path, help='destination folder for shipped actors (e.g. AI_Models/Actors)')
    parser.add_argument('packages', nargs='+', type=Path, help='Dragoon package folders')
    parser.add_argument('--catalog', type=Path, default=CATALOG)
    parser.add_argument('--replace-set', action='store_true',
                        help='allow dropping Dragoon actors already listed in the catalog')
    arguments = parser.parse_args()
    packages, statuses = add_dragoons(arguments.actors_folder.resolve(),
                                      [p.resolve() for p in arguments.packages],
                                      arguments.catalog,
                                      replace_set=arguments.replace_set)
    for form in sorted(packages):
        pkg = packages[form]
        print(f"DRAGOON_ACTOR form={form} id={pkg['id']} files={len(pkg['files'])} status={statuses[form]}")
    print(f'DRAGOONS_OK count={len(packages)}')
