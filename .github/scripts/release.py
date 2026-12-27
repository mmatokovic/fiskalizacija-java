import base64
import json
import re
import subprocess
import sys
import time
from os import environ as env
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import UUID
from zipfile import ZipFile

GROUP = 'io.github.mmatokovic.fiskalizacija'
MODULES = ('fiskalizacija-core', 'fiskalizacija-eracun', 'fiskalizacija-spring-boot-starter')
BUNDLE = 'target/central-publishing/central-bundle.zip'
NUMBER = r'(?:0|[1-9][0-9]*)'
IDENTIFIER = rf'(?:{NUMBER}|[0-9]*[A-Za-z-][A-Za-z0-9-]*)'
TAG = re.compile(rf'v{NUMBER}\.{NUMBER}\.{NUMBER}(-{IDENTIFIER}(\.{IDENTIFIER})*)?')


def release_notes(tag, changelog):
    if not TAG.fullmatch(tag) or tag.upper().endswith('-SNAPSHOT'):
        raise ValueError(f'Invalid release tag {tag}')
    version = tag[1:]
    sections = re.split(r'^## ', changelog, flags=re.MULTILINE)[1:]
    matches = [s.partition('\n')[2].strip() for s in sections if s.startswith(f'[{version}]')]
    if len(matches) != 1 or not matches[0]:
        raise ValueError(f'Expected one non-empty changelog section for {version}')
    base = f'https://central.sonatype.com/artifact/{GROUP}'
    links = ', '.join(f'[{m}]({base}/{m}/{version})' for m in MODULES)
    return f'{matches[0]}\n\nMaven Central: {links}'


def artifacts(version):
    for module in ('fiskalizacija-parent', *MODULES):
        prefix = f"{GROUP.replace('.', '/')}/{module}/{version}/{module}-{version}"
        yield prefix + '.pom'
        if module in MODULES:
            for suffix in ('.jar', '-sources.jar', '-javadoc.jar'):
                yield prefix + suffix


def verify_bundle(version):
    with ZipFile(BUNDLE) as bundle, TemporaryDirectory() as tmp:
        files = {f for f in bundle.namelist() if f.endswith(('.jar', '.pom'))}
        if difference := files ^ set(artifacts(version)):
            raise ValueError(f'Unexpected or missing artifacts: {difference}')
        for name in sorted(files):
            signature = Path(tmp) / 'artifact.asc'
            signature.write_bytes(bundle.read(name + '.asc'))
            subprocess.run(['gpg', '--batch', '--verify', signature, '-'], input=bundle.read(name), check=True)


def fetch(url, headers=None):
    try:
        with urlopen(Request(url, headers=headers or {}), timeout=30) as response:
            return response.read()
    except HTTPError as error:
        if error.code != 404:
            raise
        return None


def published(version):
    expected = list(artifacts(version))
    missing = []
    with ZipFile(BUNDLE) as bundle:
        for name in expected:
            data = fetch(f'https://repo.maven.apache.org/maven2/{name}')
            if data is None:
                missing.append(name)
            elif data != bundle.read(name):
                raise ValueError(f'Central artifact differs: {name}')
        if missing and len(missing) != len(expected):
            raise ValueError(f'Partial Central publication, missing: {missing}')
    return not missing


def portal(endpoint, *args):
    credentials = f"{env['CENTRAL_USERNAME']}:{env['CENTRAL_TOKEN']}".encode()
    header = 'Authorization: Bearer ' + base64.b64encode(credentials).decode()
    return subprocess.check_output(
        ['curl', '-fsS', '--max-time', '120', '-X', 'POST', '-H', '@-', *args,
         'https://central.sonatype.com/api/v1/publisher/' + endpoint],
        input=header + '\n', text=True).strip()


def confirm(deployment):
    if deployment == 'verified':
        return
    deployment = UUID(deployment)
    print(f'Checking Central deployment {deployment}', flush=True)
    for _ in range(120):
        state = json.loads(portal(f'status?id={deployment}'))['deploymentState']
        if state == 'PUBLISHED':
            return
        if state not in ('PENDING', 'VALIDATING', 'VALIDATED', 'PUBLISHING'):
            raise RuntimeError(f'Central deployment {deployment}: {state}')
        time.sleep(15)
    raise TimeoutError(f'Check Central deployment {deployment} and rerun the confirmation job')


def github_release(tag, notes, create=False):
    url = f"https://api.github.com/repos/{env['GITHUB_REPOSITORY']}/releases/tags/{tag}"
    data = fetch(url, {'Authorization': 'Bearer ' + env['GH_TOKEN']})
    prerelease = '-' in tag
    if data is not None:
        release = json.loads(data)
        if (release['draft'] or release['prerelease'] != prerelease or release['name'] != tag[1:]
                or (release['body'] or '').replace('\r\n', '\n').strip() != notes):
            raise ValueError(f'Conflicting GitHub release for {tag}')
        return True
    if create:
        flags = ['--prerelease'] if prerelease else []
        subprocess.run(['gh', 'release', 'create', tag, '--verify-tag', '--title', tag[1:],
                        '--notes-file', '-', *flags], input=notes, text=True, check=True)
    return False


def upload(tag, notes):
    exists = github_release(tag, notes)
    if published(tag[1:]):
        return 'verified'
    if exists:
        raise ValueError('GitHub release exists without Central artifacts')
    deployment = portal(f'upload?name={tag}&publishingType=AUTOMATIC',
                        '-F', f'bundle=@{BUNDLE};type=application/octet-stream')
    return str(UUID(deployment))


def main(command):
    if command == 'bundle':
        return verify_bundle(env['VERSION'])
    if command == 'confirm':
        return confirm(env['DEPLOYMENT'])

    tag = env['GITHUB_REF_NAME']
    notes = release_notes(tag, Path('CHANGELOG.md').read_text())
    if command == 'validate':
        print(f'version={tag[1:]}')
    elif command == 'upload':
        print(f'deployment={upload(tag, notes)}')
    elif command == 'github':
        github_release(tag, notes, create=True)
    else:
        raise ValueError(command)


if __name__ == '__main__':
    main(sys.argv[1])
