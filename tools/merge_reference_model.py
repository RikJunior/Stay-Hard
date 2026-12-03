"""
Reference model of the stage-3.1 merge algorithm (Python + real SQLite), used to check the DESIGN on the same
scenarios as BackupEngineTest. It is a re-implementation, NOT the Kotlin code: it proves the rules are coherent,
it does not prove the Kotlin compiles or behaves identically.
Run: python3 tools/merge_reference_model.py
"""
import hashlib, json, sqlite3, uuid

NS = uuid.UUID("6f1c2a52-7a1e-4b5e-9d0b-5a1d2f7c9e11")
def for_key(table, *parts): return str(uuid.uuid5(NS, table + "".join("\x1f" + str(p) for p in parts)))

SCHEMA = """
PRAGMA foreign_keys=ON;
CREATE TABLE habit(id TEXT PRIMARY KEY, archivedAt INT, createdAt INT NOT NULL, updatedAt INT NOT NULL);
CREATE TABLE habit_revision(id TEXT PRIMARY KEY, habitId TEXT NOT NULL REFERENCES habit(id) ON DELETE CASCADE, effectiveFrom TEXT NOT NULL, name TEXT NOT NULL, createdAt INT NOT NULL, updatedAt INT NOT NULL);
CREATE UNIQUE INDEX u_hr ON habit_revision(habitId, effectiveFrom);
CREATE TABLE habit_entry(id TEXT PRIMARY KEY, habitId TEXT NOT NULL REFERENCES habit(id) ON DELETE RESTRICT, date TEXT NOT NULL, value REAL NOT NULL, createdAt INT NOT NULL, updatedAt INT NOT NULL);
CREATE UNIQUE INDEX u_he ON habit_entry(habitId, date);
CREATE TABLE exercise(id TEXT PRIMARY KEY, archivedAt INT, createdAt INT NOT NULL, updatedAt INT NOT NULL);
CREATE TABLE planned_workout(id TEXT PRIMARY KEY, date TEXT NOT NULL, createdAt INT NOT NULL, updatedAt INT NOT NULL);
CREATE TABLE workout(id TEXT PRIMARY KEY, date TEXT NOT NULL, plannedWorkoutId TEXT REFERENCES planned_workout(id) ON DELETE SET NULL, createdAt INT NOT NULL, updatedAt INT NOT NULL);
CREATE UNIQUE INDEX u_w ON workout(plannedWorkoutId);
CREATE TABLE strength_set(id TEXT PRIMARY KEY, workoutId TEXT NOT NULL REFERENCES workout(id) ON DELETE CASCADE, exerciseId TEXT NOT NULL REFERENCES exercise(id) ON DELETE RESTRICT, setIndex INT NOT NULL, reps INT, createdAt INT NOT NULL, updatedAt INT NOT NULL);
CREATE INDEX i_ss ON strength_set(workoutId, setIndex);
CREATE TABLE app_setting(id TEXT PRIMARY KEY, value TEXT NOT NULL, createdAt INT NOT NULL, updatedAt INT NOT NULL);
CREATE TABLE tombstone(tableName TEXT NOT NULL, entityId TEXT NOT NULL, deletedAt INT NOT NULL, PRIMARY KEY(tableName, entityId));
"""
# name, fks[(col,parent,action)], identityKey, archivable
REG = [
 ("habit", [], None, True),
 ("habit_revision", [("habitId","habit","CASCADE")], ["habitId","effectiveFrom"], False),
 ("habit_entry", [("habitId","habit","RESTRICT")], ["habitId","date"], False),
 ("exercise", [], None, True),
 ("planned_workout", [], None, False),
 ("workout", [("plannedWorkoutId","planned_workout","SET_NULL")], None, False),
 ("strength_set", [("workoutId","workout","CASCADE"),("exerciseId","exercise","RESTRICT")], None, False),
 ("app_setting", [], None, False),
]
SPEC = {r[0]: r for r in REG}

class Clock:
    FLOOR = 1_795_996_800_000
    def __init__(self, wall, floor=0): self.wall = wall; self.last = 0; self.skew = 24*3600_000; self.floor = floor
    def valid(self): return self.wall >= self.floor
    def now(self):
        self.last = self.wall if self.wall > self.last else self.last + 1
        return self.last
    def is_future(self, ts): return self.valid() and ts > self.wall + self.skew
    def observe(self, ts):
        if not self.is_future(ts) and ts > self.last: self.last = ts

class Dev:
    def __init__(self, wall):
        self.db = sqlite3.connect(":memory:"); self.db.row_factory = sqlite3.Row
        self.db.executescript(SCHEMA); self.clock = Clock(wall); self.snapshots = []
    def x(self, sql, *a): return self.db.execute(sql, a)
    def row(self, t, id_): r = self.x(f"SELECT * FROM {t} WHERE id=?", id_).fetchone(); return dict(r) if r else None
    def tombstone_at(self, t, i):
        r = self.x("SELECT deletedAt FROM tombstone WHERE tableName=? AND entityId=?", t, i).fetchone(); return r[0] if r else None
    def count(self, t, where="1=1"): return self.x(f"SELECT COUNT(*) FROM {t} WHERE {where}").fetchone()[0]
    def insert(self, t, **r):
        r.setdefault("createdAt", 1000); r.setdefault("updatedAt", 1000)
        self.x(f"INSERT INTO {t} ({','.join(r)}) VALUES ({','.join('?'*len(r))})", *r.values())
    def update(self, t, id_, **r): self.x(f"UPDATE {t} SET {','.join(k+'=?' for k in r)} WHERE id=?", *r.values(), id_)
    def delete(self, t, id_): self.x(f"DELETE FROM {t} WHERE id=?", id_)
    def tomb(self, t, id_, at): self.x("INSERT OR REPLACE INTO tombstone VALUES(?,?,?)", t, id_, at)
    def export(self):
        out = {}
        for name, *_ in REG: out[name] = [dict(r) for r in self.x(f"SELECT * FROM {name} ORDER BY id")]
        out["tombstone"] = [dict(r) for r in self.x("SELECT * FROM tombstone ORDER BY tableName, entityId")]
        return json.loads(json.dumps(out))
    def checksum(self): return hashlib.sha256(json.dumps(self.export(), sort_keys=True).encode()).hexdigest()

def fingerprint(row):
    def canon(v):
        if v is None: return "~"
        if isinstance(v, (int, float)): return "n:" + (str(int(v)) if float(v) == int(v) else str(float(v)))
        return "s:" + str(v)
    s = "".join(f"{k}={canon(row[k])}\n" for k in sorted(row) if k not in ("createdAt", "updatedAt"))
    return hashlib.sha256(s.encode()).hexdigest()

def decide(lu, iu, lfp, ifp, tomb):
    if lu is None: return "SKIP_DELETED" if tomb is not None and tomb >= iu else "INSERT"
    if lfp == ifp: return "SKIP_IDENTICAL"
    if iu > lu: return "UPDATE"
    if iu < lu: return "KEEP_LOCAL"
    return "TIE_INCOMING_WINS" if ifp > lfp else "TIE_LOCAL_WINS"

class Merge:
    def __init__(self, dev, file):
        self.d, self.file, self.log = dev, file, []
        self.idx = {t: {r["id"]: r for r in file.get(t, [])} for t, *_ in REG}
        self.tombs = {}
        for t in file.get("tombstone", []):
            at = t["deletedAt"]
            if dev.clock.is_future(at): self.log.append(("FUTURE_CLAMP", t["tableName"], t["entityId"])); at = dev.clock.wall
            self.tombs.setdefault(t["tableName"], {})[t["entityId"]] = at
    def add(self, kind, t, i, **kw): self.log.append((kind, t, i, kw))
    def kinds(self): return [l[0] for l in self.log]
    def tombstone_at(self, t, i):
        r = self.d.x("SELECT deletedAt FROM tombstone WHERE tableName=? AND entityId=?", t, i).fetchone(); return r[0] if r else None
    def put_tomb(self, t, i, at):
        e = self.tombstone_at(t, i)
        if e is None or e < at: self.d.tomb(t, i, at)
    def children(self, parent):
        return [(c[0], fk) for c in REG for fk in c[1] if fk[1] == parent and fk[2] == "CASCADE"]
    def blockers(self, parent, id_):
        out = []
        for child, fk in self.children(parent):
            for r in self.d.x(f"SELECT id, updatedAt FROM {child} WHERE {fk[0]}=?", id_).fetchall():
                da = self.tombs.get(child, {}).get(r["id"]); present = r["id"] in self.idx[child]
                if da is None and not present: out.append(f"{child}/{r['id']} unknown")
                elif da is not None and r["updatedAt"] > da: out.append(f"{child}/{r['id']} newer")
        return out
    def run(self):
        for name, *_ in reversed(REG):
            for id_, at in list(self.tombs.get(name, {}).items()):
                inc = self.idx[name].get(id_)
                if inc is not None and min(inc["updatedAt"], self.d.clock.wall if self.d.clock.is_future(inc["updatedAt"]) else inc["updatedAt"]) > at:
                    self.add("TOMB_SUPERSEDED", name, id_); continue
                loc = self.d.row(name, id_)
                if loc:
                    if loc["updatedAt"] > at: self.add("TOMB_IGNORED_NEWER_LOCAL", name, id_); continue
                    b = self.blockers(name, id_)
                    if b: self.add("DELETE_SKIPPED_CHILD", name, id_, why=b); continue
                    kids = [(c, r["id"]) for c, fk in self.children(name) for r in self.d.x(f"SELECT id FROM {c} WHERE {fk[0]}=?", id_)]
                    try: self.d.delete(name, id_)
                    except sqlite3.IntegrityError: self.add("DELETE_BLOCKED", name, id_); continue
                    self.add("DELETED", name, id_)
                    for c, cid in kids: self.put_tomb(c, cid, at)
                self.put_tomb(name, id_, at)
        for name, fks, ik, arch in REG:
            for inc in self.file.get(name, []): self.row(name, dict(inc))
        return self
    def canonical(self, name, row):
        ik = SPEC[name][2]; return for_key(name, *[row[c] for c in ik]) if ik else None
    def row(self, name, inc):
        _, fks, ik, arch = SPEC[name]; d = self.d
        id_ = inc["id"]; iu = inc["updatedAt"]
        if d.clock.is_future(iu): iu = d.clock.wall; inc["updatedAt"] = iu; self.add("FUTURE_CLAMP", name, id_)
        c = self.canonical(name, inc)
        if c and c != id_: self.add("ID_NORMALIZED", name, id_); inc["id"] = id_ = c
        for col, parent, act in fks:
            v = inc[col]
            if act == "SET_NULL" and v is not None and d.row(parent, v) is None:
                inc[col] = None; self.add("REF_CLEARED", name, id_)
        loc = d.row(name, id_)
        if loc is None and ik:
            m = d.x(f"SELECT * FROM {name} WHERE " + " AND ".join(k+"=?" for k in ik), *[inc[k] for k in ik]).fetchone()
            if m: loc = dict(m); inc["id"] = id_ = loc["id"]; self.add("IDENTITY_MATCH", name, id_)
        tomb = self.tombstone_at(name, id_)
        act = decide(loc["updatedAt"] if loc else None, iu, fingerprint(loc) if loc else None, fingerprint(inc), tomb)
        if act in ("SKIP_IDENTICAL",): return
        if act in ("KEEP_LOCAL", "TIE_LOCAL_WINS", "SKIP_DELETED"): self.add(act, name, id_, loser=dict(inc)); return
        resurrected = False
        for col, parent, a in fks:
            v = inc[col]
            if a == "SET_NULL" or v is None or d.row(parent, v): continue
            if not self.resurrect(parent, v, name, id_): self.add("ORPHAN_SKIPPED", name, id_, loser=dict(inc)); return
            resurrected = True
        if resurrected and loc is None and d.row(name, id_): return
        w = dict(inc)
        if loc: w["createdAt"] = min(loc["createdAt"], inc["createdAt"])
        try:
            if loc is None: d.insert(name, **w)
            else: d.update(name, id_, **{k: v for k, v in w.items() if k != "id"})
        except sqlite3.IntegrityError:
            if name == "workout" and w.get("plannedWorkoutId"):
                w["plannedWorkoutId"] = None
                try:
                    d.insert(name, **w) if loc is None else d.update(name, id_, **{k: v for k, v in w.items() if k != "id"})
                    self.add("PLAN_LINK_DROPPED", name, id_); return
                except sqlite3.IntegrityError: pass
            self.add("CONSTRAINT_SKIPPED", name, id_, loser=dict(inc)); return
        if tomb is not None: d.x("DELETE FROM tombstone WHERE tableName=? AND entityId=?", name, id_)
        self.add({"UPDATE": "UPDATED", "TIE_INCOMING_WINS": "TIE_INCOMING_WON"}.get(act, act), name, id_, loser=loc)
    def resurrect(self, table, id_, ct, cid):
        raw = self.idx[table].get(id_)
        if not raw: return False
        row = dict(raw); _, fks, ik, arch = SPEC[table]
        for col, parent, a in fks:
            v = row[col]
            if v is None or self.d.row(parent, v): continue
            if a == "SET_NULL": row[col] = None; continue
            if not self.resurrect(parent, v, table, id_): return False
        now = self.d.clock.now()
        if arch and row.get("archivedAt") is None: row["archivedAt"] = now
        row["updatedAt"] = now
        try: self.d.insert(table, **row)
        except sqlite3.IntegrityError: return False
        self.d.x("DELETE FROM tombstone WHERE tableName=? AND entityId=?", table, id_)
        self.add("PARENT_RESURRECTED", table, id_)
        for child, fk in self.children(table):
            for r in self.idx[child].values():
                if r[fk[0]] != id_ or self.d.row(child, r["id"]): continue
                ok = all(o[0] == fk[0] or o[2] == "SET_NULL" or r[o[0]] is None or self.d.row(o[1], r[o[0]]) or self.resurrect(o[1], r[o[0]], child, r["id"]) for o in SPEC[child][1])
                if not ok: continue
                try: self.d.insert(child, **r); self.d.x("DELETE FROM tombstone WHERE tableName=? AND entityId=?", child, r["id"]); self.add("CHILD_RESTORED", child, r["id"])
                except sqlite3.IntegrityError: pass
        return True

def merge(dst, src): m = Merge(dst, src.export()).run(); dst.db.commit(); dst.clock.observe(max([r["updatedAt"] for t, *_ in REG for r in dst.export()[t]] + [0])); return m

W = 1_800_000_000_000
def pair(): return Dev(W), Dev(W)
def seed(d):
    d.insert("habit", id="h1"); d.insert("habit_revision", id=for_key("habit_revision", "h1", "2026-12-01"), habitId="h1", effectiveFrom="2026-12-01", name="Run")
    d.insert("habit_entry", id=for_key("habit_entry", "h1", "2026-12-02"), habitId="h1", date="2026-12-02", value=3.5)
    d.insert("exercise", id="x1"); d.insert("planned_workout", id="p1", date="2026-12-03")
    d.insert("workout", id="w1", date="2026-12-03"); d.insert("strength_set", id="sA1", workoutId="w1", exerciseId="x1", setIndex=0, reps=5)
def synced(): a, b = pair(); seed(a); merge(b, a); return a, b
E = for_key("habit_entry", "h1", "2026-12-02")

results = []
def check(name, cond, extra=""): results.append((name, bool(cond))); print(("PASS " if cond else "FAIL ") + name + (" " + str(extra) if not cond else ""))

# 1. merge into empty copies everything, idempotent
a, b = pair(); seed(a); merge(b, a); check("empty device gets identical data", a.checksum() == b.checksum())
m = merge(b, a); check("second merge changes nothing", not any(k in m.kinds() for k in ("INSERT","UPDATED","TIE_INCOMING_WON","CONSTRAINT_SKIPPED")))
# 2. newer wins, loser reported
a, b = synced(); a.update("habit_entry", E, value=9.0, updatedAt=5000); m = merge(b, a)
check("newer incoming wins + loser in report", b.row("habit_entry", E)["value"] == 9.0 and any(l[0]=="UPDATED" and l[3]["loser"]["value"]==3.5 for l in m.log))
a, b = synced(); b.update("habit_entry", E, value=1.0, updatedAt=9000); a.update("habit_entry", E, value=7.0, updatedAt=5000); m = merge(b, a)
check("older incoming loses, content kept in report", b.row("habit_entry", E)["value"] == 1.0 and any(l[0]=="KEEP_LOCAL" and l[3]["loser"]["value"]==7.0 for l in m.log))
# 3. tie convergence
a, b = synced(); a.update("habit_entry", E, value=3.0, updatedAt=7000); b.update("habit_entry", E, value=4.0, updatedAt=7000)
merge(a, b); merge(b, a); check("tie: both devices converge", a.row("habit_entry", E)["value"] == b.row("habit_entry", E)["value"] and a.checksum() == b.checksum())
# 4. clock behind still produces newer edits
fast, slow = Dev(5_000_000), Dev(4_999_000)
fast.insert("habit", id="h1"); fast.insert("habit_revision", id=for_key("habit_revision","h1","2026-12-01"), habitId="h1", effectiveFrom="2026-12-01", name="Run")
fast.insert("habit_entry", id=E, habitId="h1", date="2026-12-02", value=1.0, updatedAt=5_000_000)
merge(slow, fast); st = slow.clock.now(); slow.update("habit_entry", E, value=2.0, updatedAt=st); merge(fast, slow)
check("device with slow clock: edit after sync still wins", st > 5_000_000 and fast.row("habit_entry", E)["value"] == 2.0)
# 5. far-future stamp clamped, later edit wins
a, b = synced(); a.update("habit_entry", E, value=6.0, updatedAt=9_000_000_000_000_000); m = merge(b, a)
check("future stamp clamped", b.row("habit_entry", E)["updatedAt"] <= W + 86_400_000 and "FUTURE_CLAMP" in m.kinds())
b.update("habit_entry", E, value=8.0, updatedAt=b.clock.now()); merge(b, a)
check("later local edit not overridden by poisoned row", b.row("habit_entry", E)["value"] == 8.0)
# 6. deterministic ids: tombstone reaches same logical row; legacy id normalised
a, b = synced(); a.delete("habit_entry", E); a.tomb("habit_entry", E, 5000); merge(b, a); check("tombstone deletes same logical row", b.row("habit_entry", E) is None)
a, b = synced(); a.delete("habit_entry", E); a.insert("habit_entry", id="legacy-1", habitId="h1", date="2026-12-02", value=3.5); m = merge(b, a)
check("legacy random id normalised", b.row("habit_entry", E) is not None and "ID_NORMALIZED" in m.kinds())
# 7. independent objects never merged by name/date
a, b = pair()
for d, h in ((a, "hA"), (b, "hB")):
    d.insert("habit", id=h); d.insert("habit_revision", id=for_key("habit_revision", h, "2026-12-01"), habitId=h, effectiveFrom="2026-12-01", name="Cold shower")
a.insert("workout", id="wA", date="2026-12-02"); b.insert("workout", id="wB", date="2026-12-02"); merge(a, b)
check("same-name habits and same-day workouts stay distinct", a.count("habit") == 2 and a.count("workout") == 2)
# 8. plan link conflict & duplicate set index
a = Dev(W); a.insert("planned_workout", id="p1", date="2026-12-03"); b = Dev(W); merge(b, a)
a.insert("workout", id="wA", date="2026-12-03", plannedWorkoutId="p1"); b.insert("workout", id="wB", date="2026-12-03", plannedWorkoutId="p1"); m = merge(a, b)
check("plan-link conflict keeps both workouts", a.count("workout") == 2 and a.row("workout","wB")["plannedWorkoutId"] is None and "PLAN_LINK_DROPPED" in m.kinds())
a, b = synced(); a.insert("strength_set", id="sX", workoutId="w1", exerciseId="x1", setIndex=3); b.insert("strength_set", id="sY", workoutId="w1", exerciseId="x1", setIndex=3); merge(a, b)
check("duplicate set index from two devices both kept", a.count("strength_set", "setIndex=3") == 2)
# 9. stale backup does not resurrect
a, b = synced(); old = a.export(); a.delete("habit_entry", E); a.tomb("habit_entry", E, 5000); merge(b, a)
class F: pass
oldsrc = F(); oldsrc.export = lambda: old; m = Merge(b, old).run(); check("stale backup does not resurrect deleted row", b.row("habit_entry", E) is None and "SKIP_DELETED" in m.kinds())
# 10. tombstone + newer copy in the same file keeps local-only child
a, b = synced(); a.delete("workout", "w1"); a.tomb("workout", "w1", 5000); a.tomb("strength_set", "sA1", 5000)
a.insert("workout", id="w1", date="2026-12-03", updatedAt=6000); b.insert("strength_set", id="sB1", workoutId="w1", exerciseId="x1", setIndex=1)
m = merge(b, a); check("tombstone superseded by newer row; local-only child survives", b.count("strength_set", "id='sB1'") == 1 and "TOMB_SUPERSEDED" in m.kinds())
# 11. parent deleted on A, child added on B (T7)
a, b = pair(); a.insert("habit", id="h1"); a.insert("habit_revision", id=for_key("habit_revision","h1","2026-12-01"), habitId="h1", effectiveFrom="2026-12-01", name="Run"); merge(b, a)
a.delete("habit", "h1"); a.tomb("habit", "h1", 5000); a.tomb("habit_revision", for_key("habit_revision","h1","2026-12-01"), 5000)
b.insert("habit_entry", id=E, habitId="h1", date="2026-12-02", value=2.0, updatedAt=6000); m = merge(a, b)
h = a.row("habit", "h1")
check("deleted parent resurrected (archived) for child, revision restored", h and h["archivedAt"] and a.row("habit_entry", E) and a.count("habit_revision") == 1 and a.tombstone_at("habit","h1") is None and "PARENT_RESURRECTED" in m.kinds())
merge(b, a); check("both devices converge after parent resurrection", b.row("habit","h1")["archivedAt"] == h["archivedAt"] and a.checksum() == b.checksum())
# 12. cascade child unknown to deleting device blocks parent deletion; then deleter gets parent back
a, b = synced(); a.delete("workout", "w1"); a.tomb("workout", "w1", 5000); a.tomb("strength_set", "sA1", 5000)
b.insert("strength_set", id="sB1", workoutId="w1", exerciseId="x1", setIndex=1); m = merge(b, a)
check("parent kept when a child is unknown to deleter", b.count("workout","id='w1'")==1 and b.count("strength_set","id='sB1'")==1 and b.count("strength_set","id='sA1'")==0 and "DELETE_SKIPPED_CHILD" in m.kinds())
merge(a, b); check("deleting device gets workout + new set back", a.count("workout","id='w1'")==1 and a.count("strength_set","id='sB1'")==1)
# 13. SET_NULL child keeps existing
a = Dev(W); a.insert("planned_workout", id="p1", date="2026-12-03"); b = Dev(W); merge(b, a)
b.insert("workout", id="wB", date="2026-12-03", plannedWorkoutId="p1"); a.delete("planned_workout", "p1"); a.tomb("planned_workout", "p1", 5000); m = merge(a, b)
check("workout survives deletion of its plan (reference cleared)", a.row("workout","wB") and a.row("workout","wB")["plannedWorkoutId"] is None and "REF_CLEARED" in m.kinds())
# 14. local edit newer than delete wins
a, b = synced(); b.update("habit_entry", E, value=4.0, updatedAt=9000); a.delete("habit_entry", E); a.tomb("habit_entry", E, 5000); m = merge(b, a)
check("local edit newer than deletion beats tombstone", b.row("habit_entry", E)["value"] == 4.0 and "TOMB_IGNORED_NEWER_LOCAL" in m.kinds())
# 15. settings LWW per key
a, b = pair(); a.insert("app_setting", id="dashboard.layout", value="A", updatedAt=5000); a.insert("app_setting", id="day.startHour", value="4", updatedAt=9000)
b.insert("app_setting", id="dashboard.layout", value="B", updatedAt=6000); b.insert("app_setting", id="day.startHour", value="0", updatedAt=1000); merge(b, a)
check("settings: newest wins per key", b.row("app_setting","dashboard.layout")["value"]=="B" and b.row("app_setting","day.startHour")["value"]=="4")

# 16. wrong (old) system clock does not make real stamps look like future
d = Dev(946_684_800_000); d.clock.floor = Clock.FLOOR
real = Clock.FLOOR + 5_000
check("old system clock: nothing is judged future", not d.clock.is_future(real))
d.clock.observe(real); check("old system clock: new stamps still sort after stored ones", d.clock.now() > real)

failed = [n for n, ok in results if not ok]
print(f"\n{len(results)-len(failed)}/{len(results)} model checks passed"); raise SystemExit(1 if failed else 0)
