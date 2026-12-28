"""Generate a psql transaction on stdout. No connection or credentials here."""
import argparse
import hashlib
from pathlib import Path

HERE = Path(__file__).resolve().parent
MIGRATIONS = HERE.parent / "migrations"


def generate(verify=False):
    scripts = sorted(MIGRATIONS.glob("*.sql"))
    expected = {
        "V001__baseline.sql": "43337647a58b54996dd73a164c872cccf1133dc6a3b057de763ddd3fd5747cbf",
        "V002__runtime_permissions.sql": "626e658bffc21cd4cf9407546f4ba36cbd7da514d6c127928604d118b69c8d4f",
    }
    if [p.name for p in scripts] != list(expected):
        raise ValueError("Review new migration versions and update the schema contract first")
    chunks = [r"""\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '10s';
SELECT pg_advisory_xact_lock(70631001);
DO $guard$
BEGIN
    IF current_user <> 'raktsetu_migrator' OR current_database() <> 'raktsetu_demo'
        OR current_setting('server_version_num')::int / 10000 <> 18
        OR NOT EXISTS (SELECT FROM raktsetu_meta.environment WHERE purpose='synthetic-demo')
        OR NOT EXISTS (SELECT FROM pg_extension WHERE extname='pgcrypto'
                       AND extnamespace='public'::regnamespace) THEN
        RAISE EXCEPTION 'Invalid migration target, role, extension or version';
    END IF;
END $guard$;
"""]
    if verify:
        chunks[0] = chunks[0].replace("BEGIN;", "BEGIN READ ONLY;").replace(
            "current_database() <> 'raktsetu_demo'",
            "current_database() NOT IN ('raktsetu_demo','raktsetu_restore')")
    else:
        chunks.append("""
CREATE TABLE IF NOT EXISTS raktsetu_meta.migrations (
    version integer PRIMARY KEY, sha256 text NOT NULL, applied_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS raktsetu_meta.initial_setup (
    singleton boolean PRIMARY KEY CHECK (singleton), completed_at timestamptz NOT NULL DEFAULT now()
);
""")
    chunks.append("""
DO $history$
BEGIN
    IF EXISTS (SELECT FROM raktsetu_meta.migrations WHERE version NOT IN (1,2))
       OR (SELECT count(*) FROM raktsetu_meta.migrations) <>
          (SELECT coalesce(max(version),0) FROM raktsetu_meta.migrations)
       OR (NOT EXISTS (SELECT FROM raktsetu_meta.migrations)
           AND EXISTS (SELECT FROM pg_class WHERE relnamespace='public'::regnamespace)) THEN
        RAISE EXCEPTION 'Unexpected migration history or nonempty target';
    END IF;
END $history$;
""")
    for version, source in enumerate(scripts, 1):
        text = source.read_text(encoding="utf-8")
        digest = hashlib.sha256(text.encode("utf-8")).hexdigest()
        if digest != expected[source.name]:
            raise ValueError(f"Unreviewed migration content: {source.name}")
        chunks.append(f"""
DO $checksum$
BEGIN
    IF EXISTS (SELECT FROM raktsetu_meta.migrations WHERE version={version}
               AND sha256 <> '{digest}') THEN
        RAISE EXCEPTION 'V{version:03d} checksum mismatch';
    END IF;
END $checksum$;
""")
        if not verify:
            chunks.append(f"""SELECT NOT EXISTS (SELECT FROM raktsetu_meta.migrations
    WHERE version={version}) AS pending \\gset
\\if :pending
{text}
SET LOCAL search_path = pg_catalog, public;
SET LOCAL lock_timeout = '10s';
INSERT INTO raktsetu_meta.migrations(version,sha256) VALUES ({version},'{digest}');
\\endif
""")
    chunks.extend([(HERE / "verify.sql").read_text(encoding="utf-8"), "COMMIT;\n"])
    return "\n".join(chunks)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--verify", action="store_true", help="emit read-only checks")
    print(generate(parser.parse_args().verify))
