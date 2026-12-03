#!/usr/bin/env python3
"""Repository-wide dependency guard for Clean Architecture source sets."""
from pathlib import Path
import re, sys
ROOT = Path(__file__).resolve().parents[1]
FORBIDDEN = ("org.springframework", "java.sql", "javax.sql", "io.r2dbc", "io.minio", "org.apache.kafka", "feign.", ".openapi.", ".adapter.")
BUSINESS = [p for p in (ROOT / "services").glob("erudit-*")]
def violations():
    errors=[]
    for service in BUSINESS:
        for file in (service / "src/main/java").rglob("*.java"):
            path=file.as_posix()
            if "/domain/" not in path and "/application/" not in path: continue
            for value in re.findall(r"^import\s+([^;]+);",file.read_text(encoding="utf-8"),re.MULTILINE):
                if any(token in value for token in FORBIDDEN): errors.append(f"{file.relative_to(ROOT)}: forbidden inward dependency {value}")
    return errors
if __name__ == "__main__":
    found=violations()
    if found: print("\n".join(found),file=sys.stderr);raise SystemExit(1)
    print(f"Clean Architecture guard passed for {len(BUSINESS)} business services")
