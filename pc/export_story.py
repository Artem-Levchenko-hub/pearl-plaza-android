#!/usr/bin/env python3
"""Export the live Android story and collision data without writing to its checkout."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile


HERE = Path(__file__).resolve().parent
JSON_SHA = '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed'
JAVA = ('GroundRelief', 'World', 'IndoorSupport', 'Runner', 'FenceClimb', 'StrideDynamics',
        'FootPlacement', 'GaitPose', 'RideSystem', 'BikeRig', 'WaterSystem', 'SwimPose', 'ImpactEffects', 'NpcSystem', 'NpcRagdoll',
        'TerritorySystem', 'CourierCyclist', 'CourierTerritories', 'MarkEncounter', 'VladCrowd', 'LiveCutscene',
        'BirthdayStageData', 'BirthdayScenario')
COLLISION = ('play', 'obstacles', 'raised', 'supports', 'water', 'interior')


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def revision_at(repo):
    if not (repo / '.git').exists():
        return None
    try:
        return subprocess.check_output(['git', '-C', repo, 'rev-parse', 'HEAD'],
                                       stderr=subprocess.DEVNULL, text=True).strip()
    except (OSError, subprocess.CalledProcessError):
        return None


def jdk(tool):
    home = os.environ.get('JAVA_HOME')
    if home:
        return Path(home) / 'bin' / (tool + ('.exe' if os.name == 'nt' else ''))
    return shutil.which(tool) or tool


def json_file(path, payload, pretty=False):
    options = {'indent': 2} if pretty else {'separators': (',', ':')}
    path.write_text(json.dumps(payload, ensure_ascii=False, sort_keys=True, **options) + '\n',
                    encoding='utf-8')


def terrain_script(source, source_hash):
    # GroundRelief's production method is scalar arithmetic. Reject new constructs
    # rather than silently generating an invalid terrain function.
    source = re.sub(r'//[^\n]*', '', source)
    start = re.search(r'static\s+float\s+height\s*\(\s*float\s+x\s*,\s*float\s+z\s*\)\s*\{', source)
    if not start:
        raise ValueError('GroundRelief.height signature changed')
    stack = 1
    offset = start.end()
    while stack and offset < len(source):
        stack += (source[offset] == '{') - (source[offset] == '}')
        offset += 1
    if stack:
        raise ValueError('Unbalanced GroundRelief.height')
    body = source[start.end():offset - 1]
    body = body.replace('(float)', '')
    body = re.sub(r'(?<=\d)f\b', '', body)
    body = re.sub(r'\bfloat\s+', 'let ', body)
    if re.search(r'[^a-zA-Z0-9_+*/.(),;=<>\s{}&|!\-]', body):
        raise ValueError('Unsupported GroundRelief expression')
    names = set(re.findall(r'[A-Za-z_]\w*', body))
    vars_used = set(re.findall(r'\blet\s+([a-zA-Z_]\w*)\s*=', body))
    if names - vars_used - {'x', 'z', 'if', 'return', 'let', 'unit', 'Math', 'floor', 'min', 'max', 'e'}:
        raise ValueError('Unsupported GroundRelief identifier')
    return (
        f'// GroundRelief.java SHA-256 {source_hash}\n'
        '(() => {\n'
        '  const unit = value => Math.max(0, Math.min(1, value));\n'
        '  function height(x, z) {\n'
        '    x = Math.fround(x); z = Math.fround(z);\n'
        + body.rstrip() + '\n'
        '  }\n'
        '  globalThis.PearlGroundRelief = {height};\n'
        '})();\n'
    )


def extract(repo, output, json_jar):
    revision = revision_at(repo)
    if digest(json_jar) != JSON_SHA:
        raise ValueError('Expected a local copy of org.json:json:20240303')
    java = repo / 'app/src/main/java/ru/pearl/walk'
    selected = {name: java / (name + '.java') for name in JAVA}
    stubs = sorted((repo / 'validation/android').rglob('*.java'))
    world_file = repo / 'app/src/main/assets/world.json'
    wake_file = repo / 'app/src/main/assets/story/artem_wakes.bin'
    relevant = {*selected.values(), *stubs, world_file, wake_file}
    hashes = {path: digest(path) for path in relevant}
    world = json.loads(world_file.read_text(encoding='utf-8'))
    relief = terrain_script(selected['GroundRelief'].read_text(encoding='utf-8'), hashes[selected['GroundRelief']])
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='offline-story-', dir=output) as cache_dir:
        cache = Path(cache_dir)
        subprocess.run([jdk('javac'), '--release', '17', '-encoding', 'UTF-8',
                        '-cp', json_jar, '-d', cache, *selected.values(), *stubs, HERE / 'OfflineStoryWitness.java'],
                       check=True, cwd=HERE)
        snapshot = subprocess.check_output([jdk('java'), '-Duser.home=' + str(cache),
                                            '-cp', str(cache) + os.pathsep + str(json_jar),
                                            'ru.pearl.walk.OfflineStoryWitness'], cwd=repo, text=True)
    if any(digest(path) != old for path, old in hashes.items()) or revision_at(repo) != revision:
        raise RuntimeError('Source changed during extraction. Retry after the integrated files settle.')
    story = json.loads(snapshot)
    story.update(schema=1, revision=revision, collisionFile='plaza-collision.json', inputHashes={
        name + '.java': hashes[path] for name, path in selected.items()
    } | {'world.json': hashes[world_file], 'story/artem_wakes.bin': hashes[wake_file]})
    collision = {name: world[name] for name in COLLISION}
    collision.update(schema=1, revision=revision, worldSha256=hashes[world_file], rules=story.pop('collisionRules'))
    json_file(output / 'plaza-story.json', story, pretty=True)
    json_file(output / 'plaza-collision.json', collision)
    (output / 'ground-relief.js').write_text(relief, encoding='utf-8')
    (output / 'collision.js').write_bytes((HERE / 'collision.js').read_bytes())
    print(f'{revision or "Source archive"} — {len(story["stages"])} stages, {len(story["clips"])} in-game scenes, '
          f'{len(story["territories"]["requiredSites"])} required territory sites')
    print(f'{output}/plaza-story.json')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repo', type=Path, required=True, help='Android source tree')
    parser.add_argument('--out', type=Path, required=True, help='output directory')
    parser.add_argument('--json-jar', type=Path, required=True, help='local org.json 20240303 jar')
    args = parser.parse_args()
    extract(args.repo.resolve(), args.out.resolve(), args.json_jar.resolve())


if __name__ == '__main__':
    main()
