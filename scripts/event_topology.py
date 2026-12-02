"""Validate the Lab 4 migration contract without third-party dependencies."""
import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CATALOG = Path("docs/events/topology.json")
ENVELOPE = {
    "eventId", "eventType", "eventVersion", "occurredAt", "producer",
    "correlationId", "actorId", "payload",
}
FEIGN = re.compile(r'@FeignClient\s*\((.*?)\)', re.DOTALL)
MAPPING = re.compile(r'@(Get|Post|Put|Delete|Patch)Mapping\(\s*(?:(?:value|path)\s*=\s*)?"([^"\n]+)"\s*\)')
URL = re.compile(r'https?://[^\s"\'}]+')


class InvalidTopology(ValueError):
    pass


def require(condition, message):
    if not condition:
        raise InvalidTopology(message)


def unique(values, label):
    require(len(values) == len(set(values)), f"duplicate {label}")


def read_catalog(root=ROOT):
    return json.loads((root / CATALOG).read_text(encoding="utf-8"))


def validate(catalog):
    require(catalog.get("version") == 1, "unsupported catalog version")
    services = catalog["services"]
    unique(services, "service")
    require(all(re.fullmatch(r"erudit-[a-z-]+", s) for s in services), "invalid service")
    require(set(catalog["envelope"]) == ENVELOPE, "invalid envelope fields")
    unique(catalog["envelope"], "envelope field")
    require(catalog["delivery"] == "at-least-once", "unsupported delivery guarantee")
    topics = catalog["topics"]
    require(bool(topics), "empty topic catalog")
    unique([t["name"] for t in topics], "topic")
    names = {t["name"] for t in topics}
    event_owner = {}
    for topic in topics:
        name = topic["name"]
        require(bool(re.fullmatch(r"[a-z][a-z0-9.-]+", name)), f"invalid topic {name}")
        owner = topic["owner"]
        require(owner in services, f"unknown owner: {name}")
        require(topic["producers"] == [owner], f"owner must be sole producer: {name}")
        consumers = topic["consumers"]
        require(bool(consumers), f"no consumers: {name}")
        unique(consumers, f"consumer in {name}")
        require(set(consumers) <= set(services), f"unknown consumer: {name}")
        require(topic["replicationFactor"] == 3, f"RF must be 3: {name}")
        require(topic["minInSyncReplicas"] == 2, f"min ISR must be 2: {name}")
        require(type(topic["partitions"]) is int and topic["partitions"] >= 3,
                f"at least 3 partitions required: {name}")
        require(type(topic["retentionHours"]) is int and 24 <= topic["retentionHours"] <= 720,
                f"retention outside 24..720 hours: {name}")
        require(topic["key"] == "aggregateId", f"aggregate ordering required: {name}")
        require(topic["kind"] in {"domain", "command", "retry", "dlt"}, f"invalid kind: {name}")
        events = topic["events"]
        require(bool(events), f"no events: {name}")
        unique(events, f"event in {name}")
        for event in events:
            require(bool(re.fullmatch(r"[A-Z][A-Za-z]+V[1-9][0-9]*", event)), f"unversioned event: {event}")
            if topic["kind"] not in {"retry", "dlt"}:
                require(event not in event_owner, f"duplicate canonical event: {event}")
                event_owner[event] = name
        if topic["kind"] in {"domain", "command"}:
            require(topic.get("retry") in names, f"missing retry topic: {name}")
            require(topic.get("dlt") in names, f"missing DLT topic: {name}")
    indexed = {t["name"]: t for t in topics}
    for topic in topics:
        if topic["kind"] in {"domain", "command"}:
            for kind in ("retry", "dlt"):
                destination = indexed[topic[kind]]
                require(destination["kind"] == kind, f"invalid {kind} destination: {topic['name']}")
                require(set(topic["events"]) <= set(destination["events"]),
                        f"{kind} omits events: {topic['name']}")
                require(set(topic["consumers"]) <= set(destination["producers"]),
                        f"{kind} producer does not match consumer: {topic['name']}")
        else:
            require(set(topic["events"]) <= set(event_owner), f"orphan retry/DLT events: {topic['name']}")
    dependencies = catalog["dependencies"]
    unique([d["id"] for d in dependencies], "dependency id")
    for dependency in dependencies:
        require(dependency["source"] in services and dependency["target"] in services,
                f"unknown dependency service: {dependency['id']}")
        require(dependency["source"] != dependency["target"], "self dependency")
        require(dependency["mode"] in {"sync", "async"}, "invalid dependency mode")
        require(bool(dependency["reason"].strip()), "dependency needs rationale")
        if dependency["mode"] == "async":
            require(dependency.get("topic") in names, "async dependency needs topic")
            topic = indexed[dependency["topic"]]
            require(dependency["source"] in topic["producers"], "undeclared producer")
            require(dependency["target"] in topic["consumers"], "undeclared consumer")
    for job in catalog["jobs"]:
        require(job["service"] in services, "unknown job service")
        require(set(job["events"]) <= set(event_owner), "unknown job event")
    return catalog


def java_sources(root):
    for directory in ("services", "platform", "infrastructure"):
        for file in sorted((root / directory).glob("*/src/main/java/**/*.java")):
            yield file.relative_to(root).as_posix(), file.read_text(encoding="utf-8")


def discover_feign(root):
    """Record every operation, including client contracts without active callers."""
    found = []
    for path, source in java_sources(root):
        matches = list(FEIGN.finditer(source))
        for index, match in enumerate(matches):
            annotation = match.group(1)
            target = re.search(r'name\s*=\s*"([^"]+)"', annotation)
            context = re.search(r'contextId\s*=\s*"([^"]+)"', annotation)
            require(target is not None and context is not None, f"explicit Feign identity required: {path}")
            end = matches[index + 1].start() if index + 1 < len(matches) else len(source)
            body = source[match.end():end]
            operations = list(MAPPING.finditer(body))
            annotations = re.findall(r'@(?:Get|Post|Put|Delete|Patch|Request)Mapping\b', body)
            require(len(operations) == len(annotations), f"unsupported Feign mapping; extend inventory parser: {path}")
            for operation in operations:
                found.append({"path": path, "context": context[1], "target": target[1],
                              "method": operation[1].upper(), "route": operation[2]})
    return found


def check_sources(catalog, root=ROOT):
    expected = catalog["httpOperations"]
    identity = lambda row: (row["path"], row["context"], row["target"], row["method"], row["route"])
    unique([identity(row) for row in expected], "HTTP operation")
    actual = {identity(row) for row in discover_feign(root)}
    approved = {identity(row) for row in expected}
    require(actual == approved,
            f"Feign inventory changed; added={actual - approved}, removed={approved - actual}")
    topics = {t["name"] for t in catalog["topics"]}
    for row in expected:
        require(row["decision"] in {"sync", "async", "unused"}, "HTTP decision required")
        require(bool(row["reason"].strip()), "HTTP rationale required")
        if row["decision"] == "async":
            require(row.get("topic") in topics, "HTTP migration needs declared topic")
    exemptions = {row["path"]: row for row in catalog["legacyHttp"]}
    seen_exemptions = set()
    schedules = {}
    approved_imports = {row["path"]: set(row["imports"]) for row in catalog["clientImports"]}
    seen_imports = {}
    for path, source in java_sources(root):
        urls = URL.findall(source)
        if urls and path.startswith("services/"):
            require(path in exemptions, f"direct URL forbidden: {path}")
            require(urls == exemptions[path]["urls"], f"legacy URL changed: {path}")
            seen_exemptions.add(path)
        if "@Scheduled(" in source:
            schedules[path] = source.count("@Scheduled(")
        imports = set(re.findall(r'import (com\.erudit\.[\w.]+\.client\.[\w.]+);', source))
        # Service-local client interfaces also occur in their owner's code.
        if imports:
            seen_imports[path] = imports
        if "@KafkaListener" in source or "KafkaTemplate" in source:
            require("/adapter/" in path, f"Kafka must be behind adapter ports: {path}")
    require(seen_exemptions == set(exemptions), "stale legacy URL exemption")
    require(seen_imports == approved_imports, "client imports changed; review ports and topology")
    require(schedules == {j["path"]: j["count"] for j in catalog["jobs"]}, "scheduled job inventory changed")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT)
    args = parser.parse_args()
    try:
        catalog = validate(read_catalog(args.root))
        check_sources(catalog, args.root)
    except (InvalidTopology, KeyError, TypeError, json.JSONDecodeError) as error:
        parser.exit(1, f"Invalid event topology: {error}\n")
    print(f"Event topology valid: {len(catalog['topics'])} topics, "
          f"{len(catalog['httpOperations'])} HTTP operations")


if __name__ == "__main__":
    main()
