ATAK Plugin — Evac Zone

**Download Evac Zone 0.10** (pick the one matching your ATAK-CIV version, sideload, then load it in ATAK's Plugins manager):

- **ATAK-CIV 5.6:** https://github.com/takwerx/evac-zone/releases/download/v0.8/ATAK-Plugin-EvacZone-0.8--5.6.0-civ-release.apk
- **ATAK-CIV 5.7:** https://github.com/takwerx/evac-zone/releases/download/v0.10/ATAK-Plugin-EvacZone-0.10--5.7.0-civ-release.apk
- **ATAK-CIV 5.8:** https://github.com/takwerx/evac-zone/releases/download/v0.10/ATAK-Plugin-EvacZone-0.10--5.8.0-civ-release.apk
- **ATAK-CIV 5.9:** https://github.com/takwerx/evac-zone/releases/download/v0.10/ATAK-Plugin-EvacZone-0.10--5.9.0-civ-release.apk

All releases: https://github.com/takwerx/evac-zone/releases

**User guide with screenshots: [docs/USER_GUIDE.md](docs/USER_GUIDE.md)**
(https://github.com/takwerx/evac-zone/blob/main/docs/USER_GUIDE.md)

_________________________________________________________________
PURPOSE AND CAPABILITIES

Evacuation zones on the ATAK map, from the services that publish them:
Genasys Protect (licensed to TAKWERX), state emergency management agencies,
CAL FIRE, and the counties and cities that run their own zone maps. Browsed by state, then by county, the way Cam Depot
browses cameras, and drawn in one color language whatever the source calls a
status: Order red, Warning yellow, Advisory blue, Shelter in Place purple,
Lifted green, Normal faint.

Capabilities:

  - A catalog of evacuation services, read from a hosted file so sources can
    be added, corrected or retired without a plugin release. Every entry is
    probed by the catalog builder before it is published.
  - Pick a state; its statewide feeds are always listed. Pick one or many
    counties; each shows its share of the statewide feeds ("Monterey in Active
    Evacuation Zones: Order 8, Warning 4") and the county's own sources.
  - Every county of a state is in the picker, from the Census, whether or not
    anyone publishes a layer for it, with a box to frame it.
  - Zones are ATAK feature layers: tap one for its full attributes, and the
    zone's name is drawn at its center. Live sources refresh on their own
    interval and survive an ATAK restart from their cached store.
  - Cam Depot's visibility tools: a radius from the operator or the map
    center, in the operator's own units, and a zoom threshold quoted in
    scale-bar terms.
  - A zone list: search by id, name or county, narrow by status with counts,
    nearest first with distances, Go to and details per zone.
  - Each row says what it costs before it is used (feature counts, lag notes)
    and what is not shown (outside the radius, hidden by the zoom threshold).

Coverage grows the way Cam Depot's did: built and tested in California, with
Oregon, British Columbia, two Florida counties and North Carolina's coastal
counties from public data. If your
state or county publishes evacuation zones and they are not here, point us at
the data through the issue tracker below and they go into the catalog without
a plugin release.

A step-by-step user guide lives at docs/USER_GUIDE.md in the repository
(excluded from the source submission zip).

_________________________________________________________________
STATUS

Version 0.10, for ATAK-CIV 5.7, 5.8 and 5.9: with ATAK's scale bar turned off,
distance readings now measure the ground under the bar, so they match the bar.
Zoomed out to the whole globe, the zoom line says "hidden" one time, not two.
The "Drawn at" distance no longer moves when you zoom, unless ATAK's
"Enable Map Scale Rounding" is on. A zoom button pressed at globe zoom saves the
correct distance.

Version 0.9, for ATAK-CIV 5.7, 5.8 and 5.9: zoomed out to the whole globe, where ATAK
hides its scale bar, the panel says the scale bar is "hidden" instead of
"NaN". Nothing else changed.

Version 0.8: rebuilt for ATAK-CIV 5.9, next to the 5.6, 5.7 and 5.8 builds.
The same plugin as 0.7; nothing else changed.

Version 0.7: Genasys Protect zones, under a data license between Genasys and
TAKWERX. Genasys is the first source for California and Oregon, with the state
and county feeds adding what Genasys does not have, and a new "Other states"
entry carries Genasys zones in every other state, so a zone shows the day an
agency issues it. The zones reach devices through the takwerx server, which
holds the Genasys login; the plugin itself carries none. The same change
reached 0.6 through the catalog on 2026-11-19; 0.7 carries it in the built-in
copy used when the catalog cannot be read.

Version 0.6: North Carolina's coastal evacuation zones (21 counties, zones A to E),
and a drawing fix: zones made of several separate parts now draw every part, and
static maps keep every piece of a zone letter (Hillsborough County, Florida draws
all 834 of its zones instead of 5). Tapping a zone on the map opens its details in
the pane, with no radial menu in between.

Version 0.5: one versionCode per APK. The same plugin as 0.4, rebuilt so that
each ATAK target's APK carries its own versionCode, the plugin version and the
ATAK version folded into one integer, which lets an MDM hold all three builds
and push each one as an update. Nothing else changed.

Version 0.4. Verified on ATAK-CIV 5.8.0.3 (Samsung Galaxy XCover Pro), release
build with proguard. Compiles against the 5.6, 5.7 and 5.8 SDKs.

Feeds at release: California (Genasys with Cal OES, CAL FIRE and the county
feeds folded in), Oregon (Genasys with OEM and Deschutes), every other US state
Genasys covers, British Columbia, hurricane zones for two Florida counties, and
North Carolina's coastal zones. More states arrive through the catalog, by request.

Prepared for tak.gov third-party submission.

_________________________________________________________________
POINT OF CONTACTS

Andreas Johansson, takwerx
https://github.com/takwerx/evac-zone/issues

_________________________________________________________________
PORTS REQUIRED

(This is important for ATO, networking, and other security concerns)

  Outbound TCP 443 (HTTPS) only. Read-only GET requests, no credentials, no
  cookies, a static User-Agent. Nothing about the device or the operator is
  sent: no location, no callsign, no identifiers.

  Hosts:

  - mapdepot.takwerx.org, for the catalog (one small JSON file, read at
    plugin start). If it is unreachable the copy built into the APK is used.
  - cams.takwerx.org, for Genasys Protect zones (path /evaczone/genasys/).
    The takwerx server holds the Genasys login and answers like a public
    ArcGIS FeatureServer; the device sends no credentials.
  - The public ArcGIS FeatureServers the catalog lists, only for sources the
    operator turns on: services.arcgis.com and services1 through services9
    .arcgis.com (state and county ArcGIS Online organizations), and
    gis.napacounty.gov. Each is polled on its own interval, five minutes for
    live sources, daily for static zone boundaries. Plaintext (http) catalog
    entries are refused.

  No inbound ports. No listening sockets. No traffic to or from the TAK
  server, and no CoT is generated or consumed. With no network the plugin
  draws what it last fetched and says how old it is.

_________________________________________________________________
EQUIPMENT REQUIRED

  Android device supported by ATAK-CIV 5.6, 5.7, 5.8 or 5.9, with internet access
  for the sources that are on. Storage is a few megabytes per source.

_________________________________________________________________
EQUIPMENT SUPPORTED

  Any Android device supported by ATAK. No additional or external hardware, no
  sensors, no peripherals.

_________________________________________________________________
COMPILATION

  Standard ATAK plugin build. Set sdk.path in local.properties to an unpacked
  ATAK CIV SDK, then:

      ./gradlew assembleCivDebug
      ./gradlew assembleCivRelease

  ext.ATAK_VERSION in app/build.gradle selects the ATAK release to target.

  The catalog is built off-device by a Python 3 script (standard library
  only) that probes every source and refuses one that does not answer, lacks
  the fields it names, is too large for a phone, or has not been edited in
  half a year while claiming to be live. Its output is app/src/main/assets/
  catalog.json and the hosted copy the plugin reads first.

_________________________________________________________________
DEVELOPER NOTES

  Sources are ArcGIS FeatureServer layers, fetched as Esri JSON in WGS84 with
  server-side generalization (maxAllowableOffset), and written into a
  file-backed FeatureSetDatabase2 drawn by a FeatureLayer3 on the vector
  overlays stack. A refresh writes the new set, then drops the old one, so
  the map never goes blank between fetches. The layer object is never
  recreated: ATAK keeps the labels of layers that are thrown away.

  A zone is one feature whose geometry is the polygon plus its center point in
  a collection, with a label style carrying no text: the point child draws the
  feature's name, the polygon child (which labels only from a style's own
  text) stays silent. A separate label feature was tried first and ATAK's tap
  chooser listed it beside its zone.

  Status is normalized from the field the catalog names (StatusColors.java):
  counties do not agree on words, and Cal OES ships a simple renderer that
  draws every status the same. Sources without a status field keep the
  service's own renderer, translated from drawingInfo; points always do.

  The zoom threshold is the feature set's own resolution limit, changed in
  place. The radius rewrites the store from the memory copy when the point
  has moved a tenth of the radius, coalesced off the GL-thread map-moved
  callback (never touch a view or a map item there).

  Genasys Protect is a source under a data license with TAKWERX (2026-11).
  Its ArcGIS service needs a login, and this source tree is public, so the
  login stays on the takwerx server: a relay at
  https://cams.takwerx.org/evaczone/genasys/FeatureServer/0 adds the token,
  allows only a state filter, drops test and Training zones, and caches one
  answer a minute for every device. The plugin reads it like any other
  catalog entry. Genasys's public WFS is still not used; its terms forbid
  automated access.

LICENSE

Copyright (C) 2026 Andreas Johansson (TAKWERX).

Evac Zone is free software, licensed under the
**[GNU Affero General Public License v3.0 or later](LICENSE)**
(AGPL-3.0-or-later), with an
**[additional permission for the TAK Software](LICENSE-EXCEPTION.md)** so that
this plugin may be built against the TAK SDK, loaded into ATAK and distributed
without the AGPL reaching into ATAK itself.

You may run it, study it, modify it, and share it -- for any purpose, commercial
or not, with no fee and no per-seat license. What the AGPL adds over a permissive
license is a guarantee that it **stays** free: modify Evac Zone and pass it on,
and the people you pass it to are owed the complete corresponding source of your
version under the same license. Nobody can take this, close it, and sell it back
to the emergency-services community.

**If you only install and use Evac Zone, this obligation never touches you.**
Running it, in any agency, on any number of devices, triggers nothing.

**Scope.** The AGPL covers Evac Zone's own code. It does not change the license
of the TAK Software, which stays under the TAK Software License Agreement, and it
does not cover the parts of this repository scaffolded from the TAK-SDK plugin
template -- those are listed under Provenance in
[LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md). No SDK binary is distributed here.

Contributions are welcome -- see [CONTRIBUTING.md](CONTRIBUTING.md) for the
contribution terms and the [Contributor License Agreement](CLA.md).
