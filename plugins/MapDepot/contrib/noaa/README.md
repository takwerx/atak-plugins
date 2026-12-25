# NOAA marine charts (base maps and aids to navigation)

Three live WMS sources from NOAA. No key. Proposed by Eric Muehlstein (map-depot#11, PR 12).

| File | Row kind | Shows |
|---|---|---|
| `noaa-noaa-marine-paper.xml` | Nautical base map | NOAA paper chart (NOAAChartDisplay) |
| `noaa-noaa-marine-enc.xml` | Nautical base map | ENC in ECDIS symbology (ENCOnline) |
| `grg-noaa-aids-to-navigation.xml` | Overlay, group Nautical | Buoys, beacons, lights, fog signals (ENCOnline layer 6) |

Checked with real GetMap tiles (EPSG:3857, transparent=true):
- The two charts return full chart pixels near US coasts from zoom 5 to 20. They are blank inland, so the catalog text says so.
- The aids overlay is transparent. It has content from zoom 3 to 16 and is empty from zoom 18.

Publishing (done by hand, never from this repo): put the XML files in an ingest input folder.
The ingest builds the id as `folder-stem`. The file names here already include the id prefix, so copy them into the `noaa` folder as `noaa-marine-paper.xml`, `noaa-marine-enc.xml` and `noaa-aids-to-navigation.xml`. The ids then become `noaa-noaa-marine-paper`, `noaa-noaa-marine-enc` and `noaa-noaa-aids-to-navigation`. The XML content stays unchanged.
A folder named `grg` would set rights to unverified. NOAA is open, so use `noaa`.
`tools/ingest_basemaps.py` rebuilds the whole section on every run. Add the new folder to the input list, or the rows drop out.
The Nautical group on an Overlay row shows under "Other" until the plugin lists it in `OVERLAY_GROUPS`.
