import os
import re
import unittest
from io import BytesIO
from pathlib import Path
from unittest.mock import patch
from xml.etree import ElementTree
from zipfile import ZipFile

import release

TAG = 'v1.0.0-rc.1'
LOG = '## [1.0.0-rc.1] - 2026-12-01\nNew feature\n## [0.2.0]\nOlder'
ID = '28570f16-da32-4c14-bd2e-c1acc0782365'


class ReleaseTest(unittest.TestCase):
    def test_readmes_match_latest_stable_release(self):
        changelog = Path('CHANGELOG.md').read_text()
        version = re.search(r'^## \[([0-9]+\.[0-9]+\.[0-9]+)\]', changelog, re.MULTILINE)[1]
        for path in ('README.md', 'README-HR.md'):
            with self.subTest(path=path):
                text = Path(path).read_text()
                dependencies = re.findall(r'```xml\n(.*?)\n```', text, re.DOTALL)
                self.assertEqual(len(dependencies), len(release.MODULES))
                modules = set()
                for block in dependencies:
                    dep = ElementTree.fromstring(block)
                    self.assertEqual(dep.findtext('groupId'), release.GROUP)
                    self.assertEqual(dep.findtext('version'), version)
                    modules.add(dep.findtext('artifactId'))
                self.assertEqual(modules, set(release.MODULES))
                self.assertIn(f'[`{version}`](https://github.com/mmatokovic/fiskalizacija-java/releases/tag/v{version})', text)
                for module in modules:
                    self.assertIn(f'/{module}/{version}/{module}-{version}-javadoc.jar', text)

    def test_notes(self):
        for tag in ('v0.3.0', 'v1.0.0-beta.2', TAG):
            notes = release.release_notes(tag, LOG.replace(TAG[1:], tag[1:]))
            self.assertTrue(notes.startswith('New feature\n'))
            self.assertNotIn('Older', notes)
            self.assertEqual(notes.count('https://central.sonatype.com/'), 3)

    def test_invalid_tags(self):
        for tag in ('v01.0.0', 'v1.0.0-SNAPSHOT', 'v1.0.0-rc..1', 'v1.0.0-01', '1.0.0'):
            with self.assertRaises(ValueError, msg=tag):
                release.release_notes(tag, f'## [{tag.removeprefix("v")}]\nNotes')

    def test_invalid_changelog(self):
        for log in ('', LOG.replace('rc.1', 'rc01'), LOG.replace('New feature', ' '), LOG + '\n' + LOG):
            with self.assertRaises(ValueError):
                release.release_notes(TAG, log)

    @patch('release.fetch')
    def test_central_requires_all_artifacts_to_match(self, fetch):
        archive = BytesIO()
        with ZipFile(archive, 'w') as bundle:
            for name in release.artifacts(TAG[1:]):
                bundle.writestr(name, b'ok')
        with patch.object(release, 'BUNDLE', archive):
            fetch.return_value = None
            self.assertFalse(release.published(TAG[1:]))
            fetch.return_value = b'ok'
            self.assertTrue(release.published(TAG[1:]))
            fetch.return_value = b'conflict'
            with self.assertRaisesRegex(ValueError, 'differs'):
                release.published(TAG[1:])
            fetch.side_effect = [None] + [b'ok'] * 12
            with self.assertRaisesRegex(ValueError, 'Partial'):
                release.published(TAG[1:])

    @patch('release.github_release', return_value=False)
    @patch('release.published', side_effect=[False, True])
    @patch('release.portal', side_effect=[ID, TimeoutError, '{"deploymentState":"PUBLISHED"}'])
    def test_retry_confirmation_without_upload(self, portal, published, github):
        deployment = release.upload(TAG, 'notes')
        with self.assertRaises(TimeoutError):
            release.confirm(deployment)
        release.confirm(deployment)
        release.confirm(release.upload(TAG, 'notes'))
        self.assertEqual([call.args[0].split('?')[0] for call in portal.call_args_list],
                         ['upload', 'status', 'status'])

    @patch.dict(os.environ, GITHUB_REPOSITORY='a/b', GH_TOKEN='test')
    @patch('release.fetch')
    @patch('release.subprocess.run')
    def test_github_retry_and_conflict(self, run, fetch):
        fetch.side_effect = [None, b'{"draft":false,"prerelease":true,"name":"1.0.0-rc.1","body":"notes"}',
                             b'{"draft":true}']
        run.side_effect = TimeoutError
        with self.assertRaises(TimeoutError):
            release.github_release(TAG, 'notes', create=True)
        self.assertTrue(release.github_release(TAG, 'notes', create=True))
        with self.assertRaisesRegex(ValueError, 'Conflicting'):
            release.github_release(TAG, 'notes', create=True)
        run.assert_called_once()
        self.assertIn('--prerelease', run.call_args.args[0])


if __name__ == '__main__':
    unittest.main()
