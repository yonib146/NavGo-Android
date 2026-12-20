#!/usr/bin/env python3
"""Validate a generated Nav&Go transit DB and print a compact QA report."""
import datetime, sqlite3, sys
p=sys.argv[1]
db=sqlite3.connect(f'file:{p}?mode=ro',uri=True)
required={'stops','routes','trips','calendar','stop_times','trip_id_to_date','shapes'}
found={r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table'")}
missing=required-found
if missing: raise SystemExit(f'Missing required tables: {sorted(missing)}')
counts={t:db.execute(f'SELECT COUNT(*) FROM {t}').fetchone()[0] for t in sorted(required)}
exact=db.execute('''SELECT COUNT(DISTINCT x.rowid) FROM trip_id_to_date x
 JOIN routes r ON r.routeDesc=x.routeKey
 JOIN trips t ON t.tripBaseId=x.tripBaseId AND t.routeId=r.routeId''').fetchone()[0]
# Confirm that each stop-time trip is represented and that stop sequences are sane.
orphans=db.execute('''SELECT COUNT(*) FROM stop_times st LEFT JOIN trips t ON t.tripId=st.tripId
 WHERE t.tripId IS NULL''').fetchone()[0]
invalid=db.execute('''SELECT COUNT(*) FROM stop_times WHERE stopSequence < 0
 OR arrivalMinutesFromMidnight < 0 OR departureMinutesFromMidnight < 0''').fetchone()[0]
print('counts:',counts)
print('exact_trip_id_to_date_matches:',exact)
print('unmatched_trip_id_to_date_rows:',counts['trip_id_to_date']-exact)
print('orphan_stop_times:',orphans)
print('invalid_stop_times:',invalid)
print('shape_points:',db.execute('SELECT COUNT(*) FROM shapes').fetchone()[0])
print('trips_with_shapes:',db.execute("SELECT COUNT(*) FROM trips t WHERE t.shapeId != '' AND EXISTS(SELECT 1 FROM shapes s WHERE s.shapeId=t.shapeId)").fetchone()[0])
print('indexes:',[r[1] for r in db.execute("PRAGMA index_list('stop_times')")])
if orphans or invalid: raise SystemExit('DB validation failed')
print('VALIDATION: PASS')
