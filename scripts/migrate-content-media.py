"""Resume an explicit legacy media manifest through Gateway; never deletes source files."""
import argparse
import http.client
import json
import os
from pathlib import Path
from urllib.parse import urlsplit
from uuid import UUID, uuid4


def source_file(root, key):
    root = Path(root).resolve()
    source = (root / key).resolve()
    if not source.is_relative_to(root) or not source.is_file():
        raise ValueError("Missing or unsafe legacy storage key")
    return source


class Gateway:
    def __init__(self, base, token):
        url = urlsplit(base)
        if url.scheme not in ("http", "https") or not url.hostname or url.path not in ("", "/") or url.username:
            raise ValueError("Gateway must be an HTTP(S) origin")
        self.url, self.token = url, token

    def connection(self):
        cls = http.client.HTTPSConnection if self.url.scheme == "https" else http.client.HTTPConnection
        return cls(self.url.hostname, self.url.port, timeout=60)

    def finish(self, connection):
        response = connection.getresponse()
        body = response.read(1024 * 1024)
        if response.status not in (200, 201):
            raise RuntimeError(f"Gateway returned {response.status}; source and journal retained")
        return json.loads(body)

    def upload(self, path, name, mime):
        boundary = "migration-" + uuid4().hex
        name = name.replace('"', '_').replace('\r', '_').replace('\n', '_')
        if any(c in mime for c in '\r\n'):
            raise ValueError("Invalid MIME")
        prefix = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{name}"\r\n'
                  f'Content-Type: {mime}\r\n\r\n').encode('utf-8')
        suffix = f'\r\n--{boundary}--\r\n'.encode()
        connection = self.connection()
        try:
            connection.putrequest("POST", "/api/v1/files")
            connection.putheader("Authorization", "Bearer " + self.token)
            connection.putheader("Content-Type", "multipart/form-data; boundary=" + boundary)
            connection.putheader("Content-Length", str(len(prefix) + path.stat().st_size + len(suffix)))
            connection.endheaders()
            connection.send(prefix)
            with path.open('rb') as stream:
                while chunk := stream.read(64 * 1024):
                    connection.send(chunk)
            connection.send(suffix)
            return self.finish(connection)["id"]
        finally:
            connection.close()

    def attach(self, content_id, draft, file_id):
        draft = dict(draft, fileId=file_id)
        connection = self.connection()
        try:
            connection.request("PUT", "/api/v1/content/" + str(UUID(content_id)), json.dumps(draft),
                               {"Authorization": "Bearer " + self.token, "Content-Type": "application/json"})
            self.finish(connection)
        finally:
            connection.close()


def migrate(manifest, root, journal_path, gateway):
    journal_path = Path(journal_path)
    journal = json.loads(journal_path.read_text(encoding='utf-8')) if journal_path.exists() else {}
    def save():
        temporary = journal_path.with_suffix('.tmp')
        temporary.write_text(json.dumps(journal, indent=2), encoding='utf-8')
        temporary.replace(journal_path)
    for row in manifest:
        content_id = str(UUID(row['contentId']))
        source = source_file(root, row['storageKey'])
        progress = journal.setdefault(content_id, {})
        if progress.get('attached'):
            continue
        if 'fileId' not in progress:
            progress['fileId'] = gateway.upload(source, row['name'], row['contentType'])
            save()  # A failed content update resumes without uploading another object.
        gateway.attach(content_id, row['draft'], progress['fileId'])
        progress['attached'] = True
        save()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--manifest', required=True)
    parser.add_argument('--root', required=True)
    parser.add_argument('--journal', required=True)
    parser.add_argument('--gateway', default='http://localhost:8089')
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args()
    manifest = json.loads(Path(args.manifest).read_text(encoding='utf-8'))
    for row in manifest:
        UUID(row['contentId']); source_file(args.root, row['storageKey'])
    if args.dry_run:
        print(f"Validated {len(manifest)} source files; no uploads or content updates")
    else:
        migrate(manifest, args.root, args.journal, Gateway(args.gateway, os.environ['MIGRATION_AUTHOR_JWT']))
        print("Migration complete; review content moderation and retain source backup")
