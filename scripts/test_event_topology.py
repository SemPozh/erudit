"""Mutation tests for the architectural guard used by Gradle and CI."""
import copy
import tempfile
import unittest
from pathlib import Path

import event_topology as topology


class CatalogTests(unittest.TestCase):
    def setUp(self):
        self.catalog = topology.read_catalog()

    def rejects(self, change, message):
        change(self.catalog)
        with self.assertRaisesRegex(topology.InvalidTopology, message):
            topology.validate(self.catalog)

    def test_repository_catalog_and_sources_agree(self):
        topology.validate(self.catalog)
        topology.check_sources(self.catalog)

    def test_duplicate_topic(self):
        self.rejects(lambda c: c['topics'].append(copy.deepcopy(c['topics'][0])), 'duplicate topic')

    def test_duplicate_service(self):
        self.rejects(lambda c: c['services'].append(c['services'][0]), 'duplicate service')

    def test_unknown_owner(self):
        self.rejects(lambda c: c['topics'][0].update(owner='erudit-unknown'), 'unknown owner')

    def test_unauthorized_producer(self):
        self.rejects(lambda c: c['topics'][0].update(producers=['erudit-admin']), 'sole producer')

    def test_unknown_consumer(self):
        self.rejects(lambda c: c['topics'][0].update(consumers=['erudit-unknown']), 'unknown consumer')

    def test_duplicate_consumer(self):
        self.rejects(lambda c: c['topics'][0].update(consumers=['erudit-quiz'] * 2), 'duplicate consumer')

    def test_missing_consumer(self):
        self.rejects(lambda c: c['topics'][0].update(consumers=[]), 'no consumers')

    def test_weak_replication(self):
        self.rejects(lambda c: c['topics'][0].update(replicationFactor=1), 'RF must be 3')

    def test_weak_isr(self):
        self.rejects(lambda c: c['topics'][0].update(minInSyncReplicas=1), 'ISR must be 2')

    def test_partition_policy(self):
        for value in (0, 1, True, '3'):
            with self.subTest(value=value):
                self.setUp()
                self.rejects(lambda c: c['topics'][0].update(partitions=value), 'partitions required')

    def test_retention_bounds(self):
        for value in (0, 23, 721, '168'):
            with self.subTest(value=value):
                self.setUp()
                self.rejects(lambda c: c['topics'][0].update(retentionHours=value), 'retention outside')

    def test_partition_ordering(self):
        self.rejects(lambda c: c['topics'][0].update(key='random'), 'aggregate ordering')

    def test_unversioned_event(self):
        self.rejects(lambda c: c['topics'][0].update(events=['UserCreated']), 'unversioned event')

    def test_duplicate_canonical_event(self):
        self.rejects(lambda c: c['topics'][1]['events'].append(c['topics'][0]['events'][0]), 'duplicate canonical event')

    def test_unknown_retry(self):
        self.rejects(lambda c: c['topics'][0].update(retry='missing.retry'), 'missing retry topic')

    def test_dlt_cannot_point_to_domain_topic(self):
        self.rejects(lambda c: c['topics'][0].update(dlt='content.events'), 'invalid dlt destination')

    def test_retry_must_allow_source_events(self):
        retry = next(t for t in self.catalog['topics'] if t['name'] == 'notifications.retry')
        self.rejects(lambda c: retry['events'].remove('UserCreatedV1'), 'retry omits events')

    def test_orphan_retry_event(self):
        retry = next(t for t in self.catalog['topics'] if t['kind'] == 'retry')
        self.rejects(lambda c: retry['events'].append('UnknownV1'), 'orphan retry')

    def test_envelope_is_complete(self):
        self.rejects(lambda c: c['envelope'].remove('eventId'), 'invalid envelope')

    def test_delivery_guarantee(self):
        self.rejects(lambda c: c.update(delivery='exactly-once'), 'delivery guarantee')

    def test_dependency_has_declared_producer(self):
        self.rejects(lambda c: c['dependencies'][0].update(source='erudit-admin'), 'undeclared producer')

    def test_dependency_has_declared_consumer(self):
        self.rejects(lambda c: c['dependencies'][0].update(target='erudit-file'), 'undeclared consumer')

    def test_unknown_job_event(self):
        self.rejects(lambda c: c['jobs'][0]['events'].append('UnknownV1'), 'unknown job event')


class SourceGuardTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.catalog = topology.read_catalog()
        for field in ('httpOperations', 'clientImports', 'legacyHttp', 'jobs'):
            self.catalog[field] = []

    def write(self, name, source):
        path = self.root / 'services/erudit-quiz/src/main/java/com/erudit/quiz' / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source, encoding='utf-8')
        return path.relative_to(self.root).as_posix()

    def rejects(self, message):
        with self.assertRaisesRegex(topology.InvalidTopology, message):
            topology.check_sources(self.catalog, self.root)

    def test_new_direct_url(self):
        self.write('Bad.java', 'String url = "http://payment:8080";')
        self.rejects('direct URL forbidden')

    def test_new_client_import_bypassing_ports(self):
        self.write('Bad.java', 'import com.erudit.payment.client.EntitlementClient;')
        self.rejects('client imports changed')

    def test_undeclared_scheduled_job(self):
        self.write('Job.java', '@Scheduled(fixedDelay = 1000) void run() {}')
        self.rejects('scheduled job inventory changed')

    def test_kafka_cannot_leak_into_application(self):
        self.write('application/UseCase.java', 'private KafkaTemplate<String, Object> kafka;')
        self.rejects('Kafka must be behind adapter ports')

    def test_kafka_adapter_is_allowed(self):
        self.write('adapter/out/kafka/Publisher.java', 'private KafkaTemplate<String, Object> kafka;')
        topology.check_sources(self.catalog, self.root)

    def test_new_feign_operation_requires_decision(self):
        self.write('client/NewClient.java', '''
@FeignClient(name = "erudit-user", contextId = "newClient")
interface NewClient {
    @GetMapping("/internal/new") Object get();
}
''')
        self.rejects('Feign inventory changed')

    def test_removed_feign_operation_requires_inventory_update(self):
        self.catalog['httpOperations'] = topology.read_catalog()['httpOperations'][:1]
        self.rejects('Feign inventory changed')

    def test_stale_url_exemption(self):
        self.catalog['legacyHttp'] = [{'path': 'missing.java', 'urls': []}]
        self.rejects('stale legacy URL exemption')

    def test_changed_legacy_url(self):
        path = self.write('client/Legacy.java', 'String url = "http://new-host:8080";')
        self.catalog['legacyHttp'] = [{'path': path, 'urls': ['http://old-host:8080']}]
        self.rejects('legacy URL changed')

    def test_discovery_separates_nested_client_contexts(self):
        self.write('client/Clients.java', '''
@FeignClient(name = "erudit-user", contextId = "users")
interface Users { @GetMapping("/users") Object get(); }
@FeignClient(name = "erudit-content", contextId = "content")
interface Content { @PostMapping("/content") Object create(); }
''')
        rows = topology.discover_feign(self.root)
        self.assertEqual([(r['context'], r['method'], r['route']) for r in rows],
                         [('users', 'GET', '/users'), ('content', 'POST', '/content')])

    def test_multiline_feign_and_named_path_are_discovered(self):
        self.write('client/Client.java', '''
@FeignClient(
    name = "erudit-user",
    contextId = "users")
interface Users { @GetMapping(path = "/users") Object get(); }
''')
        self.assertEqual(topology.discover_feign(self.root)[0]['route'], '/users')

    def test_unsupported_mapping_cannot_silently_escape_inventory(self):
        self.write('client/Client.java', '''
@FeignClient(name = "erudit-user", contextId = "users")
interface Users { @RequestMapping("/users") Object get(); }
''')
        self.rejects('unsupported Feign mapping')


if __name__ == '__main__':
    unittest.main()
