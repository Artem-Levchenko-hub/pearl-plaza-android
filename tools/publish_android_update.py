#!/usr/bin/env python3
"""Check or publish a signed APK on Pearl Plaza's public Android update channel."""

import argparse
from dataclasses import dataclass
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
from urllib.error import HTTPError
from urllib.request import HTTPRedirectHandler, Request, build_opener


REPO = 'Artem-Levchenko-hub/pearl-plaza-android'
RAW_HOST = 'raw.githubusercontent.com'
RAW_MARKER = '<!-- pearl-android-apk'
PARTS_MARKER = '<!-- pearl-android-parts'
PACKAGE = 'ru.pearl.walk'
SIGNER = 'b8d38a11730412d80a34a1a6f9b05601d0e9b069ae3d6ac0faee34d617157ab4'
ROOT = Path(__file__).resolve().parents[1]
COMMIT = re.compile(r'[0-9a-f]{40}', re.ASCII)
NUMBER = r'(?:0|[1-9][0-9]*)'
PRERELEASE = rf'(?:{NUMBER}|[0-9A-Za-z-]*[A-Za-z-][0-9A-Za-z-]*)'
SEMVER = (rf'{NUMBER}\.{NUMBER}\.{NUMBER}'
          rf'(?:-{PRERELEASE}(?:\.{PRERELEASE})*)?(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?')
APK_NAME = re.compile(rf'Pearl-Plaza-({SEMVER})-Android\.apk')
MAX_APK_SIZE = 2 * 1024 ** 3
MAX_RAW_APK_SIZE = 100 * 1024 ** 2
RAW_PART_BYTES = 72 * 1024 ** 2


class PublishError(Exception):
    def __init__(self, message, status=None):
        super().__init__(message)
        self.status = status


@dataclass(frozen=True)
class Apk:
    path: Path
    code: int
    version: str
    size: int
    sha256: str

    @property
    def tag(self):
        return f'plaza-android-{self.code}'

    @property
    def url(self):
        return f'https://github.com/{REPO}/releases/download/{self.tag}/{self.path.name}'

    def raw_url(self, commit):
        return f'https://{RAW_HOST}/{REPO}/{commit}/{self.path.name}'


def execute(args, *, description, env=None, cwd=None, body=None, timeout=90):
    try:
        result = subprocess.run(args, env=env, cwd=cwd, input=body, capture_output=True,
                                encoding='utf-8', errors='replace', timeout=timeout, check=False)
    except OSError as error:
        raise PublishError(f'{description}: could not start {Path(args[0]).name}') from error
    except subprocess.TimeoutExpired as error:
        raise PublishError(f'{description}: timed out') from error
    if result.returncode:
        # Keep raw CLI output out of logs, including authorization diagnostics.
        match = re.search(r'\bHTTP (\d{3})\b', result.stderr)
        status = int(match[1]) if match else None
        reason = f'HTTP {status}' if status else f'exit status {result.returncode}'
        raise PublishError(f'{description}: {reason}', status)
    return result.stdout


def build_tool(name, directory):
    if directory:
        executable = directory / (name + ('.bat' if os.name == 'nt' and name == 'apksigner'
                                           else '.exe' if os.name == 'nt' else ''))
        if executable.is_file():
            return str(executable)
    elif executable := shutil.which(name):
        return executable
    raise PublishError(f'{name} not found. Supply --build-tools with the Android SDK build-tools directory.')


def file_identity(path):
    info = path.stat()
    return info.st_dev, info.st_ino, info.st_size, info.st_mtime_ns


def inspect_apk(path, directory):
    path = path.absolute()
    if not path.is_file():
        raise PublishError('The APK path does not name a regular file.')
    before = file_identity(path)
    if not 0 < before[2] < MAX_APK_SIZE:
        raise PublishError('The APK exceeds the release asset size limit or is empty.')
    metadata = execute([build_tool('aapt', directory), 'dump', 'badging', str(path)],
                       description='Read APK manifest')
    match = re.search(r"(?m)^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", metadata)
    if not match or match[1] != PACKAGE:
        raise PublishError(f'Expected an APK for {PACKAGE}.')
    code, version = int(match[2]), match[3]
    if not 1 <= code <= 2_147_483_647 or not re.fullmatch(SEMVER, version):
        raise PublishError('Invalid Android versionCode or versionName.')
    name = APK_NAME.fullmatch(path.name)
    if not name or not (version == name[1] or version.startswith(name[1] + '-')):
        raise PublishError('Use Pearl-Plaza-<version>-Android.apk with the APK version or its base release version.')
    output = execute([build_tool('apksigner', directory), 'verify', '--print-certs', str(path)],
                     description='Verify APK signing')
    signers = re.findall(r'(?m)^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]+)\s*$', output)
    if [entry.lower() for entry in signers] != [SIGNER]:
        raise PublishError('The APK must have exactly one signer, matching the existing Android builds.')
    digest = hashlib.sha256()
    with path.open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(block)
    if file_identity(path) != before:
        raise PublishError('The APK changed while being checked.')
    return Apk(path, code, version, before[2], digest.hexdigest())


def check_source(apk, commit):
    if not COMMIT.fullmatch(commit):
        raise PublishError('--commit must be a full lowercase Git commit ID.')
    source = execute(['git', '-C', str(ROOT), 'show', f'{commit}:app/build.gradle'],
                     description='Read app version at the source commit')
    code = re.search(r'(?m)^\s*versionCode\s+([0-9]+)\s*$', source)
    name = re.search(r"""(?m)^\s*versionName\s+(['"])([^'"]+)\1\s*$""", source)
    if not code or not name or int(code[1]) != apk.code or name[2] != apk.version:
        raise PublishError('The APK versionCode/versionName disagree with app/build.gradle at the source commit.')


class GitHub:
    def __init__(self):
        self.env = os.environ.copy()
        self.env.pop('GH_DEBUG', None)
        self.env.update(GH_PROMPT_DISABLED='1', GH_PAGER='cat', GH_NO_UPDATE_NOTIFIER='1')

    def api(self, endpoint, *, method='GET', data=None, missing=False, jq=None):
        command = ['gh', 'api', '--hostname', 'github.com', '--method', method,
                   '-H', 'Accept: application/vnd.github+json',
                   '-H', 'X-GitHub-Api-Version: 2022-11-28', f'repos/{REPO}/{endpoint}']
        # Repository metadata resolves at /repos/{owner}/{repo} without a trailing slash.
        command[-1] = command[-1].rstrip('/')
        if data is not None:
            command.extend(('--input', '-'))
        if jq is not None:
            command.extend(('--paginate', '--jq', jq))
        try:
            output = execute(command, env=self.env, body=None if data is None else json.dumps(data),
                             description=f'GitHub {method} {endpoint or "repository"}')
        except PublishError as error:
            if missing and error.status == 404:
                return None
            raise
        if jq is not None:
            return output
        response = json.loads(output)
        if not isinstance(response, dict):
            raise PublishError('GitHub returned unexpected metadata.')
        return response

    def matching_id(self, endpoint, key, value):
        expression = f'.[] | select(.{key} == {json.dumps(value)}) | .id'
        ids = self.api(f'{endpoint}?per_page=100', jq=expression).splitlines()
        if len(ids) > 1 or any(not re.fullmatch(r'[1-9][0-9]*', item) for item in ids):
            raise PublishError(f'GitHub returned ambiguous IDs for {value}.')
        return int(ids[0]) if ids else None

    def tag_commit(self, tag):
        ref = self.api(f'git/ref/tags/{tag}', missing=True)
        if ref is None:
            return None
        target = ref['object']
        for _ in range(5):
            if target['type'] == 'commit':
                return target['sha']
            if target['type'] != 'tag' or not COMMIT.fullmatch(target.get('sha', '')):
                break
            target = self.api(f'git/tags/{target["sha"]}')['object']
        raise PublishError(f'Cannot resolve {tag} to one Git commit.')

    def upload(self, apk):
        execute(['gh', 'release', 'upload', apk.tag, apk.path.name, '--repo', f'github.com/{REPO}'],
                env=self.env, cwd=apk.path.parent, description='Upload APK to the draft', timeout=900)


def release_state(github, release, tag, commit):
    if (release.get('tag_name') != tag or release.get('prerelease') is not True
            or type(release.get('draft')) is not bool or type(release.get('id')) is not int):
        raise PublishError('The existing release is not an Android channel prerelease.')
    tagged = github.tag_commit(tag)
    if tagged is not None:
        if tagged != commit:
            raise PublishError('The release tag points to a different source commit.')
    elif not release['draft'] or release.get('target_commitish') != commit:
        raise PublishError('The release does not target the requested source commit.')
    return release


def find_asset(github, release_id, apk):
    asset_id = github.matching_id(f'releases/{release_id}/assets', 'name', apk.path.name)
    return github.api(f'releases/assets/{asset_id}') if asset_id is not None else None


def check_asset(github, release_id, apk, *, visible=False):
    for delay in (0., 1., 2.):
        if delay:
            time.sleep(delay)
        asset = find_asset(github, release_id, apk)
        if asset and asset.get('state') == 'uploaded' and asset.get('digest'):
            if (asset.get('name') != apk.path.name or asset.get('size') != apk.size
                    or asset['digest'] != f'sha256:{apk.sha256}'):
                raise PublishError('The GitHub APK size or SHA-256 differs from the verified local APK.')
            names = github.api(f'releases/{release_id}/assets?per_page=100',
                               jq='.[] | select(.state == "uploaded") | .name').splitlines()
            if [name for name in names if APK_NAME.fullmatch(name)] != [apk.path.name]:
                raise PublishError('The release must contain exactly one Android update APK.')
            if visible and asset.get('browser_download_url') != apk.url:
                raise PublishError('The uploaded APK does not have the expected public download URL.')
            return
    raise PublishError('GitHub has not reported an uploaded APK with a SHA-256 digest. Retry when it has.')


class RejectRawRedirects(HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, new_url):
        return None


def verify_raw_apk(apk, commit):
    if not 0 < apk.size <= MAX_RAW_APK_SIZE:
        raise PublishError('Raw APK delivery requires a file of at most 100 MiB.')
    verify_raw_download(apk, [(apk.raw_url(commit), apk.size)])


def verify_raw_parts(apk, commit):
    if apk.size <= RAW_PART_BYTES:
        raise PublishError('Use --raw-commit for an APK that fits in one part.')
    prefix = apk.raw_url(commit)
    parts = [(f'{prefix}.part{number:02}', min(RAW_PART_BYTES, apk.size - offset))
             for number, offset in enumerate(range(0, apk.size, RAW_PART_BYTES), 1)]
    verify_raw_download(apk, parts)


def verify_raw_download(apk, sources):
    opener = build_opener(RejectRawRedirects)
    digest = hashlib.sha256()
    for url, size in sources:
        request = Request(url, headers={
            'Accept-Encoding': 'identity', 'User-Agent': 'PearlPlaza-Android-Publisher/1',
        })
        try:
            with opener.open(request, timeout=60) as response:
                if response.status != 200 or response.geturl() != url:
                    raise PublishError('APK data did not return HTTP 200 at its pinned URL.')
                length = response.headers.get('Content-Length')
                if length is not None and length != str(size):
                    raise PublishError('APK data did not report its expected size.')
                remaining = size
                while remaining:
                    block = response.read(min(remaining, 1024 * 1024))
                    if not block:
                        raise PublishError('APK data ended before its expected size.')
                    digest.update(block)
                    remaining -= len(block)
                if response.read(1):
                    raise PublishError('APK data exceeded its expected size.')
        except HTTPError as error:
            raise PublishError(f'Public APK data could not be read (HTTP {error.code}).') from error
        except (OSError, http.client.HTTPException) as error:
            raise PublishError('Could not stream the public APK data for verification.') from error
    if digest.hexdigest() != apk.sha256:
        raise PublishError('The complete download does not match the verified APK SHA-256.')


def parts_archive_url(commit):
    return f'https://codeload.github.com/{REPO}/zip/{commit}'


def raw_body(body, apk, commit, *, multipart=False, published=False):
    suffix = f' {RAW_PART_BYTES}' if multipart else ''
    prefix = PARTS_MARKER if multipart else RAW_MARKER
    marker = f'{prefix} {commit} {apk.size} {apk.sha256} {apk.path.name}{suffix} -->'
    link = (f'[Скачать архив с частями APK]({parts_archive_url(commit)})' if multipart
            else f'[Скачать APK]({apk.raw_url(commit)})')
    count = body.count(RAW_MARKER) + body.count(PARTS_MARKER)
    has_marker = count == 1 and marker in body.splitlines()
    if count and not has_marker:
        raise PublishError('The release has conflicting raw APK metadata.')
    if published:
        if not has_marker or link not in body.splitlines():
            raise PublishError('The published release is missing the expected raw APK marker or link.')
        return body
    lines = body.splitlines()
    additions = [line for line in (link, marker) if line not in lines]
    return '\n\n'.join(part for part in (body.rstrip(), *additions) if part)


def publish_raw(github, apk, release, source_commit, raw_commit, *, multipart=False):
    release_id = release['id']
    endpoint = f'releases/{release_id}'
    release = release_state(github, github.api(endpoint), apk.tag, source_commit)
    assets = f'{endpoint}/assets?per_page=100'
    if github.api(assets, jq='.[].id').strip():
        raise PublishError('Raw APK delivery requires a release without attached assets.')
    body = raw_body(release.get('body') or '', apk, raw_commit, multipart=multipart, published=not release['draft'])
    if not release['draft']:
        return 'already-published'
    github.api(endpoint, method='PATCH', data={
        'tag_name': apk.tag, 'target_commitish': source_commit,
        'draft': False, 'prerelease': True, 'make_latest': 'false', 'body': body,
    })
    published = release_state(github, github.api(endpoint), apk.tag, source_commit)
    if published['draft'] or github.api(assets, jq='.[].id').strip():
        raise PublishError('GitHub did not confirm the public raw APK release.')
    raw_body(published.get('body') or '', apk, raw_commit, multipart=multipart, published=True)
    return 'published'


def publish(github, apk, commit, notes, raw_commit=None, parts_commit=None):
    info = github.api('')
    if info.get('full_name', '').casefold() != REPO.casefold() or info.get('visibility') != 'public':
        raise PublishError('The authorized update repository is not public.')
    if info.get('permissions', {}).get('push') is not True:
        raise PublishError('gh needs authenticated release write access to the update repository.')
    if github.api(f'commits/{commit}').get('sha') != commit:
        raise PublishError('GitHub did not resolve the requested source commit.')
    tagged = github.tag_commit(apk.tag)
    if tagged is not None and tagged != commit:
        raise PublishError('The release tag already points to a different source commit.')
    if parts_commit is not None:
        verify_raw_parts(apk, parts_commit)
        notes = raw_body(notes, apk, parts_commit, multipart=True)
    elif raw_commit is not None:
        verify_raw_apk(apk, raw_commit)
        notes = raw_body(notes, apk, raw_commit)
    elif RAW_MARKER in notes or PARTS_MARKER in notes:
        raise PublishError('Use --raw-commit or --parts-commit for release notes carrying raw APK metadata.')

    release_id = github.matching_id('releases', 'tag_name', apk.tag)
    if release_id is None:
        try:
            release = github.api('releases', method='POST', data={
                'tag_name': apk.tag, 'target_commitish': commit, 'name': f'Pearl Plaza Android {apk.version}',
                'body': notes, 'draft': True, 'prerelease': True, 'make_latest': 'false',
            })
        except PublishError:
            # A concurrent publisher may have already created the same draft.
            release_id = github.matching_id('releases', 'tag_name', apk.tag)
            if release_id is None:
                raise
            release = github.api(f'releases/{release_id}')
    else:
        release = github.api(f'releases/{release_id}')
    release = release_state(github, release, apk.tag, commit)
    if parts_commit is not None:
        return publish_raw(github, apk, release, commit, parts_commit, multipart=True)
    if raw_commit is not None:
        return publish_raw(github, apk, release, commit, raw_commit)
    body = release.get('body') or ''
    if RAW_MARKER in body or PARTS_MARKER in body:
        raise PublishError('An existing release uses raw APK delivery. Supply the matching artifact commit.')
    release_id = release['id']

    if release['draft'] and find_asset(github, release_id, apk) is None:
        try:
            github.upload(apk)
        except PublishError:
            # If the server finished the upload anyway, the same digest check still applies.
            if find_asset(github, release_id, apk) is None:
                raise
    check_asset(github, release_id, apk)
    release = release_state(github, github.api(f'releases/{release_id}'), apk.tag, commit)
    body = release.get('body') or ''
    if RAW_MARKER in body or PARTS_MARKER in body:
        raise PublishError('The release acquired raw APK metadata while preparing an attached APK.')
    if not release['draft']:
        check_asset(github, release_id, apk, visible=True)
        return 'already-published'
    github.api(f'releases/{release_id}', method='PATCH', data={
        'tag_name': apk.tag, 'target_commitish': commit,
        'draft': False, 'prerelease': True, 'make_latest': 'false',
    })
    published = release_state(github, github.api(f'releases/{release_id}'), apk.tag, commit)
    if published['draft']:
        raise PublishError('GitHub did not confirm the release is public.')
    check_asset(github, release_id, apk, visible=True)
    return 'published'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('--build-tools', type=Path, help='Android SDK directory containing aapt and apksigner')
    parser.add_argument('--commit', help='Full source commit, required when publishing')
    artifact = parser.add_mutually_exclusive_group()
    artifact.add_argument('--raw-commit', help='Publish a verified raw APK from this full artifact commit instead of uploading an asset')
    artifact.add_argument('--parts-commit', help='Publish a verified APK from 72 MiB parts in this full artifact commit')
    parser.add_argument('--expected-sha256', help='Require this exact local APK digest')
    parser.add_argument('--notes-file', type=Path, help='Read optional release notes from a UTF-8 file')
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument('--check', action='store_true', help='Verify the local APK without contacting GitHub')
    mode.add_argument('--publish', action='store_true', help='Publish the verified APK to the Android channel')
    args = parser.parse_args()
    if args.publish and args.commit is None:
        parser.error('--publish requires --commit')
    artifact_commit = args.raw_commit if args.raw_commit is not None else args.parts_commit
    if artifact_commit is not None and not (args.publish and COMMIT.fullmatch(artifact_commit)):
        parser.error('The artifact commit requires --publish and a full lowercase Git commit ID')
    try:
        apk = inspect_apk(args.apk, args.build_tools)
        if args.expected_sha256 is not None and args.expected_sha256.lower() != apk.sha256:
            raise PublishError('The checked APK does not match --expected-sha256.')
        if args.commit is not None:
            check_source(apk, args.commit)
        status = 'checked'
        if args.publish:
            notes = (args.notes_file.read_text(encoding='utf-8') if args.notes_file
                     else f'Android {apk.version} (versionCode {apk.code}).\n\nSource: `{args.commit}`.')
            status = publish(GitHub(), apk, args.commit, notes, args.raw_commit, args.parts_commit)
    except (PublishError, OSError, ValueError, KeyError, TypeError) as error:
        parser.exit(1, f'{error if isinstance(error, PublishError) else "Could not read the APK, notes or GitHub metadata."}\n')
    download_url = apk.url
    if args.parts_commit:
        download_url = parts_archive_url(args.parts_commit)
    elif args.raw_commit:
        download_url = apk.raw_url(args.raw_commit)
    print(json.dumps({
        'status': status, 'repository': REPO, 'tag': apk.tag, 'source_commit': args.commit,
        'package': PACKAGE, 'version_code': apk.code, 'version_name': apk.version, 'signer_sha256': SIGNER,
        'asset': apk.path.name, 'size': apk.size, 'sha256': apk.sha256,
        'download_url': download_url,
    }, sort_keys=True))


if __name__ == '__main__':
    main()
