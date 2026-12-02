import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from uuid import uuid4

spec = importlib.util.spec_from_file_location('migration', Path(__file__).with_name('migrate-content-media.py'))
migration = importlib.util.module_from_spec(spec)
spec.loader.exec_module(migration)


class MigrationTest(unittest.TestCase):
    def test_rejects_missing_files_and_path_escape(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / 'source'; root.mkdir()
            (Path(directory) / 'private').write_text('private')
            for name in ('missing', '../private'):
                with self.assertRaises(ValueError):
                    migration.source_file(root, name)

    def test_failed_attachment_resumes_without_reupload_or_source_deletion(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); source = root / 'old-key'; source.write_bytes(b'old media')
            journal = root / 'journal.json'; file_id = str(uuid4()); content_id = str(uuid4())
            class Gateway:
                uploads = 0
                attachments = 0
                fail = True
                def upload(self, *args):
                    self.uploads += 1
                    return file_id
                def attach(self, content, draft, file):
                    self.attachments += 1
                    if self.fail:
                        raise RuntimeError('unavailable')
            gateway = Gateway()
            rows = [dict(contentId=content_id, storageKey='old-key', name='old.png', contentType='image/png', draft={})]
            with self.assertRaises(RuntimeError):
                migration.migrate(rows, root, journal, gateway)
            self.assertEqual(json.loads(journal.read_text())[content_id]['fileId'], file_id)
            gateway.fail = False
            migration.migrate(rows, root, journal, gateway)
            migration.migrate(rows, root, journal, gateway)
            self.assertEqual(gateway.uploads, 1)
            self.assertEqual(gateway.attachments, 2)
            self.assertEqual(source.read_bytes(), b'old media')

    def test_rejects_non_origin_gateway_urls(self):
        for origin in ('file:///private', 'http://user:password@localhost', 'https://example.com/prefix'):
            with self.assertRaises(ValueError):
                migration.Gateway(origin, 'test')


if __name__ == '__main__':
    unittest.main()
