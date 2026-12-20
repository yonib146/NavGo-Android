#!/usr/bin/env python3
"""Build Nav&Go's offline SQLite database from Israeli GTFS + TripIdToDate.

Usage:
  python tools/build_gtfs_database.py israel-public-transportation.zip TripIdToDate.zip offline_transit_db.db

The official GTFS feed remains authoritative for stop order, stop times and service
calendar. TripIdToDate is preserved as a separate supplemental source and is linked
only where the route descriptor and base trip ID match exactly.
"""
from __future__ import annotations
import csv, datetime as dt, os, sqlite3, sys, zipfile
from contextlib import contextmanager

BATCH = 20000

def open_csv(zf: zipfile.ZipFile, name: str):
    return csv.DictReader(__import__('io').TextIOWrapper(zf.open(name), encoding='utf-8-sig', newline=''))

def minutes(value: str) -> int:
    if not value:
        return -1
    parts = value.split(':')
    if len(parts) not in (2, 3):
        return -1
    try:
        return int(parts[0]) * 60 + int(parts[1])
    except ValueError:
        return -1

def iso_date(value: str) -> str:
    return dt.datetime.strptime(value.strip(), '%d/%m/%Y %H:%M:%S').date().isoformat()

def route_type(value: str) -> str:
    return {'0':'LIGHT_RAIL','1':'SUBWAY','2':'TRAIN','3':'BUS','4':'FERRY','5':'CABLE_TRAM','6':'AERIAL','7':'FUNICULAR'}.get(value, 'OTHER')

def create_schema(db: sqlite3.Connection):
    db.executescript('''
    PRAGMA journal_mode=OFF;
    PRAGMA synchronous=OFF;
    PRAGMA temp_store=MEMORY;
    PRAGMA cache_size=-256000;
    PRAGMA locking_mode=EXCLUSIVE;
    CREATE TABLE stops(
      stopId TEXT PRIMARY KEY NOT NULL, stopCode TEXT NOT NULL DEFAULT '',
      stopName TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL,
      isTrainStation INTEGER NOT NULL DEFAULT 0, locationType INTEGER NOT NULL DEFAULT 0,
      parentStation TEXT NOT NULL DEFAULT '', stopDesc TEXT NOT NULL DEFAULT ''
    ) WITHOUT ROWID;
    CREATE TABLE routes(
      routeId TEXT PRIMARY KEY NOT NULL, lineNumber TEXT NOT NULL,
      operatorName TEXT NOT NULL, routeType TEXT NOT NULL,
      routeDesc TEXT NOT NULL DEFAULT '', agencyId TEXT NOT NULL DEFAULT ''
    ) WITHOUT ROWID;
    CREATE TABLE trips(
      tripId TEXT PRIMARY KEY NOT NULL, routeId TEXT NOT NULL,
      serviceId TEXT NOT NULL, tripBaseId TEXT NOT NULL,
      tripDateSuffix TEXT NOT NULL DEFAULT '', headsign TEXT NOT NULL DEFAULT '',
      directionId TEXT NOT NULL DEFAULT '', shapeId TEXT NOT NULL DEFAULT ''
    ) WITHOUT ROWID;
    CREATE TABLE shapes(
      shapeId TEXT NOT NULL, shapePtSequence INTEGER NOT NULL,
      shapePtLat REAL NOT NULL, shapePtLon REAL NOT NULL,
      PRIMARY KEY(shapeId, shapePtSequence)
    ) WITHOUT ROWID;
    CREATE TABLE calendar(
      serviceId TEXT PRIMARY KEY NOT NULL, sunday INTEGER NOT NULL,
      monday INTEGER NOT NULL, tuesday INTEGER NOT NULL, wednesday INTEGER NOT NULL,
      thursday INTEGER NOT NULL, friday INTEGER NOT NULL, saturday INTEGER NOT NULL,
      startDate TEXT NOT NULL, endDate TEXT NOT NULL
    ) WITHOUT ROWID;
    CREATE TABLE stop_times(
      id INTEGER PRIMARY KEY, tripId TEXT NOT NULL, routeId TEXT NOT NULL,
      stopId TEXT NOT NULL, stopSequence INTEGER NOT NULL,
      arrivalMinutesFromMidnight INTEGER NOT NULL,
      departureMinutesFromMidnight INTEGER NOT NULL
    );
    CREATE TABLE trip_id_to_date(
      lineDetailRecordId TEXT NOT NULL, officeLineId TEXT NOT NULL,
      direction TEXT NOT NULL, lineAlternative TEXT NOT NULL,
      routeKey TEXT NOT NULL, fromDate TEXT NOT NULL, toDate TEXT NOT NULL,
      tripBaseId TEXT NOT NULL, dayInWeek INTEGER NOT NULL,
      departureMinutesFromMidnight INTEGER NOT NULL
    );
    ''')

def main(gtfs_path: str, map_path: str, output: str):
    if os.path.exists(output): os.remove(output)
    db = sqlite3.connect(output)
    create_schema(db)
    with zipfile.ZipFile(gtfs_path) as gz:
      agencies = {r['agency_id']: r.get('agency_name','') for r in open_csv(gz, 'agency.txt')}
      route_by_id = {}
      for r in open_csv(gz, 'routes.txt'):
        agency = agencies.get(r.get('agency_id',''), r.get('agency_id',''))
        desc = r.get('route_desc','') or ''
        route_by_id[r['route_id']] = desc
        db.execute('INSERT INTO routes(routeId,lineNumber,operatorName,routeType,routeDesc,agencyId) VALUES(?,?,?,?,?,?)',
          (r['route_id'], r.get('route_short_name','') or '', agency, route_type(r.get('route_type','')), desc, r.get('agency_id','')))
      for s in open_csv(gz, 'stops.txt'):
        try: lat, lon = float(s['stop_lat']), float(s['stop_lon'])
        except (ValueError, KeyError): continue
        if not (-90 <= lat <= 90 and -180 <= lon <= 180): continue
        db.execute('INSERT OR REPLACE INTO stops(stopId,stopCode,stopName,lat,lon,isTrainStation,locationType,parentStation,stopDesc) VALUES(?,?,?,?,?,?,?,?,?)',
          (s['stop_id'], s.get('stop_code','') or '', s.get('stop_name','') or '', lat, lon,
           int(s.get('location_type','0') == '1'), int(s.get('location_type','0') or 0), s.get('parent_station','') or '', s.get('stop_desc','') or ''))
      db.commit()
      batch=[]; trip_base_by_id={}; trip_route_by_id={}
      for t in open_csv(gz, 'trips.txt'):
        tid=t['trip_id']; base, sep, suffix = tid.rpartition('_')
        if not sep or len(suffix) != 6: base, suffix = tid, ''
        trip_base_by_id[tid] = base; trip_route_by_id[tid] = t['route_id']
        batch.append((tid,t['route_id'],t['service_id'],base,suffix,t.get('trip_headsign','') or '',t.get('direction_id','') or '',t.get('shape_id','') or ''))
        if len(batch)>=BATCH:
          db.executemany('INSERT OR REPLACE INTO trips VALUES(?,?,?,?,?,?,?,?)',batch); batch.clear()
      if batch: db.executemany('INSERT OR REPLACE INTO trips VALUES(?,?,?,?,?,?,?,?)',batch)
      db.commit()
      # Preserve the GTFS route geometry. Shapes are stored as ordered points so
      # the Android app can clip each trip to its boarding/alighting segment.
      if 'shapes.txt' in gz.namelist():
        batch=[]; shape_rows=0
        for point in open_csv(gz, 'shapes.txt'):
          try:
            shape_id = point['shape_id']
            sequence = int(point['shape_pt_sequence'])
            lat = float(point['shape_pt_lat']); lon = float(point['shape_pt_lon'])
            if not (-90 <= lat <= 90 and -180 <= lon <= 180): continue
            batch.append((shape_id, sequence, lat, lon))
            shape_rows += 1
          except (KeyError, ValueError):
            continue
          if len(batch) >= BATCH:
            db.executemany('INSERT OR REPLACE INTO shapes VALUES(?,?,?,?)', batch)
            batch.clear()
        if batch:
          db.executemany('INSERT OR REPLACE INTO shapes VALUES(?,?,?,?)', batch)
        db.commit()
      else:
        shape_rows=0
      for c in open_csv(gz, 'calendar.txt'):
        db.execute('INSERT OR REPLACE INTO calendar VALUES(?,?,?,?,?,?,?,?,?,?)',
          (c['service_id'], *(int(c[k]) for k in ('sunday','monday','tuesday','wednesday','thursday','friday','saturday')),
           dt.datetime.strptime(c['start_date'],'%Y%m%d').date().isoformat(), dt.datetime.strptime(c['end_date'],'%Y%m%d').date().isoformat()))
      db.commit()
      batch=[]; missing_stop=0; invalid_time=0
      for st in open_csv(gz, 'stop_times.txt'):
        tid=st['trip_id']; route_id = ''
        # Route ID is resolved once through the trip table below; it is indexed in trips.
        a, d = minutes(st.get('arrival_time','')), minutes(st.get('departure_time',''))
        if a < 0 and d < 0: invalid_time += 1; continue
        if a < 0: a=d
        if d < 0: d=a
        batch.append((tid, trip_route_by_id.get(tid, ''), st['stop_id'], int(st['stop_sequence']), a, d))
        if len(batch)>=BATCH:
          db.executemany('INSERT INTO stop_times(tripId,routeId,stopId,stopSequence,arrivalMinutesFromMidnight,departureMinutesFromMidnight) VALUES(?,?,?,?,?,?)',batch); batch.clear()
      if batch: db.executemany('INSERT INTO stop_times(tripId,routeId,stopId,stopSequence,arrivalMinutesFromMidnight,departureMinutesFromMidnight) VALUES(?,?,?,?,?,?)',batch)
      db.commit()
      # Import supplemental TripIdToDate exactly as published. No inferred ID joins.
      with zipfile.ZipFile(map_path) as tz:
        name=tz.namelist()[0]
        reader=csv.DictReader(__import__('io').TextIOWrapper(tz.open(name),encoding='utf-8-sig',newline=''))
        batch=[]; source_rows=0
        for x in reader:
          try:
            key=f"{x['OfficeLineId']}-{x['Direction']}-{x['LineAlternative']}"
            dep=minutes(x['DepartureTime'])
            if dep < 0: continue
            batch.append((x['LineDetailRecordId'],x['OfficeLineId'],x['Direction'],x['LineAlternative'],key,
              iso_date(x['FromDate']),iso_date(x['ToDate']),x['TripId'],int(x['DayInWeek']),dep))
            source_rows += 1
          except (KeyError,ValueError): continue
          if len(batch)>=BATCH:
            db.executemany('INSERT INTO trip_id_to_date VALUES(?,?,?,?,?,?,?,?,?,?)',batch); batch.clear()
        if batch: db.executemany('INSERT INTO trip_id_to_date VALUES(?,?,?,?,?,?,?,?,?,?)',batch)
      db.commit()
    # Summary and match audit: route_desc exact + numeric base trip ID exact.
    stats = {}
    for table in ('stops','routes','trips','calendar','stop_times','trip_id_to_date','shapes'):
      stats[table]=db.execute(f'SELECT COUNT(*) FROM {table}').fetchone()[0]
    stats['exact_trip_mapping_rows'] = db.execute('''SELECT COUNT(DISTINCT x.rowid) FROM trip_id_to_date x
      JOIN routes r ON r.routeDesc=x.routeKey
      JOIN trips t ON t.tripBaseId=x.tripBaseId AND t.routeId=r.routeId''').fetchone()[0]
    stats['unmatched_trip_mapping_rows'] = stats['trip_id_to_date'] - stats['exact_trip_mapping_rows']
    stats['shape_points_imported'] = shape_rows
    stats['invalid_time_rows_skipped'] = invalid_time
    db.executescript('''CREATE INDEX index_stop_times_stopId ON stop_times(stopId); CREATE INDEX index_stop_times_routeId ON stop_times(routeId); CREATE INDEX index_stop_times_tripId ON stop_times(tripId, stopSequence); CREATE INDEX index_stop_times_stop_departure ON stop_times(stopId, departureMinutesFromMidnight); CREATE INDEX index_trips_route_service ON trips(routeId, serviceId); CREATE INDEX index_trips_base_route ON trips(tripBaseId, routeId); CREATE INDEX index_routes_routeDesc ON routes(routeDesc); CREATE INDEX index_trip_date_lookup ON trip_id_to_date(routeKey, tripBaseId, fromDate, toDate, dayInWeek); CREATE INDEX index_stops_stopCode ON stops(stopCode); CREATE INDEX index_stops_stopName ON stops(stopName);'''); db.execute('ANALYZE'); db.commit(); db.close()
    print(stats)
    print('database_bytes',os.path.getsize(output))

if __name__ == '__main__':
    if len(sys.argv)!=4:
      raise SystemExit('usage: build_gtfs_database.py GTFS.zip TripIdToDate.zip output.db')
    main(*sys.argv[1:])
