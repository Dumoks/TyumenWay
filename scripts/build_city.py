"""Run with osmium 4.4: python scripts/build_city.py ural-fed-district-latest.osm.pbf
https://download.geofabrik.de/russia/ural-fed-district.html
Derived databases © OpenStreetMap contributors, ODbL 1.0.
"""
import gzip
import struct
import sys
from collections import defaultdict, deque
from pathlib import Path
import osmium as osm

assets = Path("app/src/main/assets")
roads = set("footway path steps pedestrian living_street residential service unclassified track tertiary tertiary_link".split())
pois = ("amenity", "shop", "tourism", "leisure", "office", "railway")
edges = defaultdict(dict)
coords = {}
places = set()
blocked = set()


def inside(p):
    return p.valid() and 57 <= p.lat <= 57.30 and 65.25 <= p.lon <= 65.90


def record(kind, title, x, y, detail=""):
    places.add((kind, title, round(x * 1e6), round(y * 1e6), detail))


source = osm.FileProcessor(sys.argv[1], osm.osm.NODE | osm.osm.WAY).with_locations()
for obj in source.with_filter(osm.filter.KeyFilter("highway", "addr:housenumber", "name", "barrier")):
    if obj.is_node():
        if not inside(obj.location):
            continue
        x, y = obj.lat, obj.lon
    else:
        if not obj.nodes or not inside(obj.nodes[0].location):
            continue
        nodes = [n for n in obj.nodes if inside(n.location)]
        ring = nodes[:-1] if len(nodes) > 1 and nodes[0].ref == nodes[-1].ref else nodes
        x = sum(n.lat for n in ring) / len(ring)
        y = sum(n.lon for n in ring) / len(ring)
    t = obj.tags
    name = t.get("name:ru") or t.get("name")
    street = t.get("addr:street")
    house = t.get("addr:housenumber")
    address = ""
    if street and house and house[0].isdigit():
        address = f"{street}, {house}"
        record("H", address, x, y)
    if name and any(k in t for k in pois):
        record("P", name, x, y, address)
    denied = t.get("foot", t.get("access")) in ("private", "no", "customers", "military")
    if obj.is_node():
        if denied or t.get("barrier") in ("wall", "fence", "block", "retaining_wall"):
            blocked.add(obj.id)
        continue
    road = t.get("highway")
    if not road:
        continue
    if name and road in (roads | {"primary", "secondary"}) and road not in ("path", "steps", "footway", "service"):
        for n in nodes:
            record("S", name, n.lat, n.lon)
    if denied or t.get("area") == "yes" or t.get("sidewalk") == "separate":
        continue
    if road not in roads and t.get("foot") not in ("yes", "designated", "permissive"):
        continue
    penalty = 0 if road in ("footway", "path", "pedestrian", "steps") else 1
    for a, b in zip(obj.nodes, list(obj.nodes)[1:]):
        if not inside(a.location) or not inside(b.location) or a.ref in blocked or b.ref in blocked:
            continue
        for n in (a, b):
            coords[n.ref] = (round(n.lat * 1e6), round(n.lon * 1e6))
        edges[a.ref][b.ref] = edges[b.ref][a.ref] = penalty

# Keep one connected network so snapping never chooses an isolated courtyard.
remaining = set(edges)
network = []
while remaining:
    queue = deque([remaining.pop()])
    component = []
    while queue:
        node = queue.popleft()
        component.append(node)
        for other in edges[node]:
            if other in remaining:
                remaining.remove(other)
                queue.append(other)
    if len(component) > len(network):
        network = component
ids = {node: i for i, node in enumerate(network)}
graph = bytearray(struct.pack(">I", len(ids)))
for node, i in ids.items():
    neighbors = edges[node]
    graph.extend(struct.pack(">iiB", *coords[node], len(neighbors)))
    for other, penalty in neighbors.items():
        graph.extend(struct.pack(">i", (ids[other] - i) * 2 + penalty))
print(len(network), "connected nodes of", len(edges), len(places), "records")
data = gzip.compress(graph, mtime=0)
assert len(data) <= 5_000_000 and len(ids) > 10000, len(data)
(assets / "tyumen_walk_graph.bin").write_bytes(data)
rows = ["\t".join(str(v).replace("\t", " ").replace("\n", " ") for v in row) for row in sorted(places)]
(assets / "tyumen_places.bin").write_bytes(gzip.compress("\n".join(rows).encode(), mtime=0))
