"""Review name-only legacy saves in a disposable dedicated server."""
from contextlib import closing
import json
import sqlite3
import uuid

from forge import require


def approve_import(db, review, expected=("WaFirst", "WaStable")):
    plan = json.loads(review.read_text())
    require(not plan["approved"] and not plan["players"], "expected unapproved name-only review")
    names = plan["legacyNames"]
    require(sorted(row["name"] for row in names) == sorted(expected), f"unexpected owners {names}")
    require(all(row["source"] and not row["uuid"] and not row["provider"] and not row["original"] for row in names),
            "owner must be reviewed")
    # Identify only WaFirst and leave any other names on hold.
    profile = str(uuid.UUID(int=1))
    user = str(uuid.UUID(int=101))
    with closing(sqlite3.connect(db.as_uri() + "?mode=rw", uri=True)) as connection, connection:
        connection.execute("INSERT INTO users(uuid, username, password_hash, password_salt, created_at) "
                           "VALUES (?, 'WaFirst', '', '', 0)", (user,))
        connection.execute("INSERT INTO profiles(uuid, name, owner_uuid, created_at) VALUES (?, 'WaFirst', ?, 0)",
                           (profile, user))
    owner = next(row for row in names if row["name"] == "WaFirst")
    owner.update(uuid=profile, provider="local", original="WaFirst")
    plan["approved"] = True
    review.write_text(json.dumps(plan))
