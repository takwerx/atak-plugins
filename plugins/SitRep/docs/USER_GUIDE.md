**Download Sit Rep 0.11** (pick the one matching your ATAK-CIV version, sideload, then load it in ATAK's Plugins manager):

- **ATAK-CIV 5.6:** https://github.com/takwerx/sit-rep/releases/download/v0.11/ATAK-Plugin-SitRep-0.11--5.6.0-civ-release.apk
- **ATAK-CIV 5.7:** https://github.com/takwerx/sit-rep/releases/download/v0.11/ATAK-Plugin-SitRep-0.11--5.7.0-civ-release.apk
- **ATAK-CIV 5.8:** https://github.com/takwerx/sit-rep/releases/download/v0.11/ATAK-Plugin-SitRep-0.11--5.8.0-civ-release.apk
- **ATAK-CIV 5.9:** https://github.com/takwerx/sit-rep/releases/download/v0.11/ATAK-Plugin-SitRep-0.11--5.9.0-civ-release.apk

All releases: https://github.com/takwerx/sit-rep/releases

# Sit Rep 0.2: User Guide

Sit Rep makes a situation report for any area you choose. It asks the public
agency sources for that area and writes a read-only report that you can save,
refresh and open again with no network.

- **What is happening now:** weather, alerts, 911 calls where an agency
  publishes them, wildfires, evacuations, road events, airspace, cameras,
  disaster declarations.
- **Who and what is here:** jurisdiction, people, hazard ratings, flood zones,
  structures, terrain, radio sites.
- **Places that matter:** hospitals, schools, care homes, shelters, stations,
  power, dams and more, each one a switch to put them on the map.
- **History:** past wildfires, firefighter fatalities and entrapments.

## Before you start

- **Match the plugin to your ATAK version.** Sit Rep 0.2 is published for
  ATAK-CIV 5.6, 5.7 and 5.8. Pick the download for the version on your device.
- **A network connection makes the report.** A saved report opens with no
  network. Live sections (alerts, fires, weather) show their age.
- **Facts, not judgments.** Every line is what an agency published. Where a
  source does not cover a place, the report says "Not published here".
- **The other takwerx plugins are the detail.** Each section ends with an Open
  or Get button for the plugin that shows the same data in full.

Load Sit Rep from ATAK's Plugins manager, then open it from the toolbar with
the SITREP icon (a clipboard, binoculars and a radio).

![The SITREP icon in the toolbar](screenshots/07_toolbar.png)

## The main screen

![The main screen](screenshots/01_main.png)

- **New area** makes a report.
- **Settings** holds the Nearby distance, the zoom at which places show, and
  the map key.
- **All ON / OFF** turns every report's Map switch on or off at once. When
  only some are on, it shows how many (All: 2 of 5); a tap turns them all on.
- The arrows button makes the pane wide or half width.
- **Reports** lists every saved report, newest first, with its main numbers.
  **Map ON / OFF** on a row shows or hides that report on the map: its
  outline and its places.
- Tap a report to read it.

## Make a report

![New area](screenshots/02_new_area.png)

Tap **New area** and choose how to give the area:

- **Draw an area:** tap each corner on the map, then tap the first point to
  close it.
- **Use a shape:** tap a polygon, circle or rectangle already on the map.
- **Search:** type a city, town, community or county and pick it from the list.
- **Tap on map:** tap a point and choose the county or city there.

![Search results, nearest to the map first](screenshots/09_search.png)

![Tap on map: the city or the county at that point](screenshots/10_tap_on_map.png)

The report fills in section by section. The status line counts the sections
still loading.

![A drawn area and its report filling in](screenshots/08_draw_area.png)

## Read a report

![A report](screenshots/03_report.png)

The buttons across the top:

- **Back** to the list. **Go to** puts the area in view.
- **Refresh** runs the live sections again for the same area.
- **Share** sends the report as a PDF (see "Share a report as PDF" below).
- **Delete** removes the report. **Rename** (the pencil) changes its name.
- **Settings** (the gear). **Wide or half width** (the arrows).

Each section is one row. Its head is the short answer. Tap the row to open it.

**Go to** puts the report's area in view, its outline drawn on the map:

![The report's area on the map](screenshots/11_outline.png)

## Open a section

![An open section](screenshots/04_section_open.png)

An open section shows its detail. Groups inside it (here "Next 24 hours") open
the same way.

- Live sections show their age, for example "(8 min ago)".
- A source that did not answer says "Not available". Tap **Refresh** to try it
  again. The rest of the report stays.
- "Not published here" means no agency publishes this for the place. It is not
  the same as "none".
- A line with a web page opens it in the device's browser.

## Places on the map

![Places](screenshots/05_places.png)

In the **Places** section, each category is a switch with its count: **OFF**
in red, **ON** in green. Tap the name to put that category on the map. Tap the
arrow to list the places, nearest first.

![Hospitals and schools on the map](screenshots/12_places_on_map.png)

Tap a place on the map for its radial: **Details** (opens it in the report),
**Bloodhound**, **Range and Bearing** and **polar coordinates**.

![The radial on a hospital](screenshots/13_radial.png)

**Details** opens the report at that place, its row marked:

![Details: the place's row in the report](screenshots/14_details.png)

A nuclear plant within 50 mi of the area is listed, and on the map it carries
its two NRC planning zones: the 10 mile plume zone (red) and the 50 mile
ingestion zone (amber).

![A nuclear plant and its 10 mile zone](screenshots/15_nuclear_rings.png)

Where a city publishes its list of cooling or warming centers, Places shows
them within Nearby, as **Cooling centers** and **Warming centers**. Chicago is
the first city. Each center shows its type, hours, address and phone number.
The list is the city's sites, not a statement that a site is open now: call
ahead before you send people.

## 911 calls

Where a city or county publishes its 911 calls, the **911 calls** section
lists the last 2 hours inside the area, by agency. **Calls on map** puts them
on the map; while it is on, they are fetched again every 5 minutes. Medical
calls are shown to the block in the text. Where no agency publishes calls, the
section says "No public call feed here".

![911 calls on the map](screenshots/16_calls.png)

Places show only at the zoom you set in Settings, so the map stays readable.
The status line says when places are hidden.

## Earthquakes

The **Earthquakes** section lists quakes from the USGS catalog:

![The Earthquakes section, last 48 hours](screenshots/20_quakes.png)

- **Last 48 hours:** every quake that counts here, newest first.
- **Last 30 days, M2.5 and up:** how many, and the 10 largest.
![Shaking here: what a recent quake did to this area](screenshots/21_pager.png)

- **Shaking here:** for the biggest recent quakes, how hard the area shook,
  the damage that shaking does to buildings, the USGS PAGER alert, how many
  people were exposed, and the landslide and liquefaction alerts.
- **Hardest shaking here since 1900:** up to 5 quakes, ranked by the shaking
  each most likely gave this area, with how many people reported feeling it.

A quake counts where it can be felt, so a big quake counts from farther away:
M3 within 30 mi, M4 within 60 mi, M5 within 120 mi, M6 within 250 mi, M7 and up
within 400 mi. Smaller quakes count within the Nearby distance. Tap a quake to
open its USGS page. **Open in Atmosphere** shows them on the map.

## Tsunami, tornadoes, hurricanes, volcanoes, drought

Each hazard section says what is going on here now and what has gone on here
before. Sit Rep reports these in words; Atmosphere and Feature Layer draw maps.

![Tsunami: the state evacuation zone and the highest run-up on record](screenshots/22_tsunami.png)

- **Tsunami:** NWS tsunami warnings, advisories and watches for the area;
  whether part of the area is in the state's tsunami evacuation zone
  (California, Oregon, Hawaii; Washington and Alaska do not publish one Sit Rep
  can read yet); the highest run-ups NOAA has on record nearby. An inland area
  says "No tsunami hazard here".
- **Tornadoes:** SPC's severe risk and tornado probability today and
  tomorrow; tornadoes NWS surveyed since 2025; the strongest and deadliest
  since 1950 within 10 mi, with deaths, injuries and path. Tornado warnings
  are under Alerts.
- **Hurricanes:** active storms within 1,000 mi; the strongest storms that
  passed within 60 mi (Atlantic since 1851, Pacific since 1949), with their
  strength at the closest pass.
- **Volcanoes:** each US volcano within 100 mi with its USGS alert level and
  threat rating, and its last and largest eruptions.
- **Drought:** this week's US Drought Monitor level for each county of the
  area, the worst drought since 2000, and how many weeks it has been in
  drought.

## Share a report as PDF

Tap **Share** (the PDF icon) on a report to send it to your team as a PDF.

- When the live sections (alerts, weather, fires, roads, calls) are more than
  an hour old, Share says how old and offers **Refresh**, **Share as is** or
  **Cancel**. Refresh, wait for the sections, then tap Share again.
- Sit Rep makes a PDF of the report as it is now: the area, its center
  (latitude, longitude and MGRS), its size, the time, your callsign, and every
  section with the same answers the report shows.
- When it is ready: **Read it** opens the PDF in the device's PDF viewer (come
  back and the choice is still there), **Send** sends it, **Cancel** stops.

  ![The PDF is ready: Read it, Send or Cancel](screenshots/23_ready.png)
- The PDF is a snapshot. It does not update. Every page says when it was made.

![ATAK's send window with a Sit Rep PDF](screenshots/19_share.png)

- ATAK's own send window opens. Pick **Contact** for people or teams,
  **Select Server** or **Data Sync** for a TAK server, or **Export** to keep a
  copy on this device.
- The PDF goes as an ATAK data package. Your teammate finds it in
  **Overlay Manager, Data Packages**, opens the package, and taps the open
  button beside the PDF. It opens read-only in the device's PDF viewer.
- Making the PDF needs no network. Sending needs whatever link the contact or
  server needs.
- Shelter contact details and anything marked CUI never go in the PDF.
- A large report takes a few seconds. A window shows which page Sit Rep is
  drawing. The PDFs stay in `atak/tools/sitrep/share` for a week.

## Settings

![Settings](screenshots/06_settings.png)

- **Nearby:** how far around the area Sit Rep looks for hospitals, shelters,
  fires, history and other things outside the area itself.
- **Places show at:** the scale bar distance at which places appear on the
  map. Pick a value, **Always**, or **Use this zoom** for the zoom you have now.
- **Map key:** what each map symbol means.

![The map key](screenshots/17_map_key.png)

This guide is also in ATAK as a PDF: **Settings > Tool Preferences > Sit Rep >
Plugin Documentation**.

![Sit Rep in Tool Preferences](screenshots/18_tool_preferences.png)
