package com.atakmap.android.sitrep;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.atakmap.android.importexport.send.SendDialog;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.missionpackage.api.MissionPackageApi;
import com.atakmap.android.missionpackage.file.MissionPackageManifest;
import com.atakmap.android.sitrep.plugin.R;
import com.atakmap.coremap.log.Log;
import com.atakmap.coremap.maps.coords.Ellipsoid;
import com.atakmap.coremap.maps.coords.MGRSPoint;

import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Share a saved report as a PDF (takwerx/sit-rep#1, ops#786): a read-only snapshot
 * of one area at one time, in an ATAK data package, handed to ATAK's own send
 * dialog (contacts, teams, servers). Nothing here sends anything itself.
 *
 * <p>The report is copied on main, where its sections change, and everything after
 * that (layout, drawing, writing) runs on the manager's share worker, with a
 * dialog saying how far it has got. No network is used.
 */
public final class ReportShare {

    private static final String TAG = "SitRep";
    /** Old PDFs and packages in the share folder are removed after this long. */
    private static final long KEEP_MS = 7L * 24 * 3600 * 1000;

    private final MapView mapView;
    private final Context plugin;
    private final SitRepManager manager;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean busy;

    public ReportShare(MapView mapView, Context plugin, SitRepManager manager) {
        this.mapView = mapView;
        this.plugin = plugin;
        this.manager = manager;
    }

    /** Live sections older than this get a "Refresh first?" before the share. */
    private static final long STALE_MS = 3600_000L;

    /** Starts the share; call on main. */
    public void share(final Report r) {
        if (busy)
            return;
        final long oldest = oldestLive(r);
        if (oldest > 0 && System.currentTimeMillis() - oldest > STALE_MS) {
            new AlertDialog.Builder(mapView.getContext()).setTitle("Share as PDF")
                    .setMessage("Live sections (alerts, weather, fires, roads, calls) are "
                            + age(oldest) + " old. Refresh first, or share as is?")
                    .setPositiveButton("Refresh", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int which) {
                            manager.refresh(r);
                        }
                    })
                    .setNeutralButton("Share as is", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int which) {
                            shareNow(r);
                        }
                    })
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        shareNow(r);
    }

    /** The oldest fetch time among the live sections that answered; 0 when none did. */
    private static long oldestLive(Report r) {
        long oldest = 0;
        for (com.atakmap.android.sitrep.section.Section s : com.atakmap.android.sitrep.section.Sections.all()) {
            final Report.Answer a = r.answer(s.key);
            if (!s.live || a == null || a.at <= 0
                    || (a.state != Report.State.OK && a.state != Report.State.NOT_HERE))
                continue;
            if (oldest == 0 || a.at < oldest)
                oldest = a.at;
        }
        return oldest;
    }

    /** {@code 14 days}, {@code 3 hours}. */
    private static String age(long at) {
        final long min = Math.max(0, (System.currentTimeMillis() - at) / 60_000L);
        if (min < 120)
            return min + " minutes";
        if (min < 48 * 60)
            return (min / 60) + " hours";
        return (min / (24 * 60)) + " days";
    }

    private void shareNow(final Report r) {
        if (busy)
            return;
        if (r.loading() > 0) {
            new AlertDialog.Builder(mapView.getContext()).setTitle("Share as PDF")
                    .setMessage(r.loading() + " section" + (r.loading() == 1 ? " is" : "s are")
                            + " still loading. Share what the report has now, or wait for them?")
                    .setPositiveButton("Share now", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int which) {
                            start(r);
                        }
                    })
                    .setNegativeButton("Wait", null).show();
            return;
        }
        start(r);
    }

    private void start(Report r) {
        final String json;
        final ReportDoc.Facts f;
        try {
            json = r.toJson().toString();
            f = facts(r);
        } catch (Exception e) {
            Log.w(TAG, "could not copy the report for a PDF", e);
            failed();
            return;
        }
        final String base = ReportDoc.fileName(r.label != null ? r.label : r.place, f.now, f.zone);
        final File dir = new File(manager.folder(), "share");
        final File pdf = new File(dir, base);

        final TextView say = new TextView(mapView.getContext());
        say.setText("Making the PDF...");
        say.setTextSize(15);
        final ProgressBar bar = new ProgressBar(mapView.getContext());
        bar.setIndeterminate(true);
        final LinearLayout box = new LinearLayout(mapView.getContext());
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(android.view.Gravity.CENTER_VERTICAL);
        final int pad = (int) (16 * mapView.getContext().getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        box.addView(bar);
        say.setPadding(pad, 0, 0, 0);
        box.addView(say);
        final AlertDialog progress = new AlertDialog.Builder(mapView.getContext()).setTitle("Share as PDF")
                .setView(box).setCancelable(false).create();
        progress.show();
        busy = true;

        final boolean queued = manager.shareWork(new Runnable() {
            @Override
            public void run() {
                Throwable error = null;
                int pageCount = 0;
                try {
                    sweep(dir);
                    final Report copy = Report.fromJson(new JSONObject(json));
                    if (copy == null)
                        throw new IllegalStateException("the report copy did not read back");
                    final ReportDoc doc = ReportDoc.build(copy, f);
                    final List<PdfLayout.Page> pages = PdfLayout.layout(doc, new ReportPdf.AndroidMeasure());
                    ReportPdf.write(pages, pdf, new ReportPdf.Progress() {
                        @Override
                        public void page(final int done, final int of) {
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    say.setText("Drawing page " + done + " of " + of + "...");
                                }
                            });
                        }
                    });
                    pageCount = pages.size();
                    Log.d(TAG, "PDF made: " + pages.size() + " pages, " + pdf.length() + " bytes, "
                            + doc.cuiLeftOut + " CUI rows and " + doc.contactsLeftOut + " shelter contact details left out");
                } catch (Throwable e) {
                    error = e;
                    Log.w(TAG, "could not make the PDF", e);
                }
                final boolean ok = error == null;
                final int made = pageCount;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        try {
                            progress.dismiss();
                        } catch (RuntimeException e) {
                            // the pane was closed under it
                        }
                        if (ok)
                            ready(pdf, base.substring(0, base.length() - 4), made);
                        else
                            failed();
                    }
                });
            }
        });
        if (!queued) {
            busy = false;
            progress.dismiss();
        }
    }

    /**
     * The PDF is made: read it first, send it, or stop. Read it opens the PDF in the
     * device's PDF viewer and leaves this window up for when the user comes back.
     */
    private void ready(final File pdf, final String name, int pages) {
        final AlertDialog d = new AlertDialog.Builder(mapView.getContext()).setTitle("Share as PDF")
                .setMessage("The PDF is ready: " + pages + (pages == 1 ? " page." : " pages.")
                        + " Read it first, or send it.")
                .setNeutralButton("Read it", null)
                .setPositiveButton("Send", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        send(pdf, name);
                    }
                })
                .setNegativeButton("Cancel", null).create();
        d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override
            public void onShow(android.content.DialogInterface di) {
                // Set here so the tap does not close the window.
                d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new android.view.View.OnClickListener() {
                    @Override
                    public void onClick(android.view.View v) {
                        read(pdf);
                    }
                });
            }
        });
        d.show();
    }

    /** Opens the PDF in the device's PDF viewer, as ATAK opens one from a data package. */
    private void read(File pdf) {
        try {
            final android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
            com.atakmap.android.util.FileProviderHelper.setDataAndType(mapView.getContext(), i, pdf,
                    "application/pdf");
            i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            mapView.getContext().startActivity(i);
        } catch (RuntimeException e) {
            Log.w(TAG, "no PDF viewer", e);
            new AlertDialog.Builder(mapView.getContext()).setTitle("Share as PDF")
                    .setMessage("This device has no app that opens a PDF. You can still send it.")
                    .setPositiveButton("OK", null).show();
        }
    }

    /** The PDF in a data package, to ATAK's own send dialog. */
    private void send(File pdf, String name) {
        try {
            final MissionPackageManifest mpm = MissionPackageApi.CreateTempManifest(name, true, false, null);
            mpm.setPath(new File(pdf.getParentFile(), name + ".zip").getAbsolutePath());
            if (!mpm.addFile(pdf, null))
                throw new IllegalStateException("the data package did not take the PDF");
            Drawable icon = null;
            try {
                icon = plugin.getResources().getDrawable(R.drawable.ic_launcher);
            } catch (RuntimeException e) {
                // no icon then
            }
            final SendDialog.Builder b = new SendDialog.Builder(mapView).setName(name).setMissionPackage(mpm);
            if (icon != null)
                b.setIcon(icon);
            b.show();
        } catch (RuntimeException e) {
            Log.w(TAG, "could not open the send dialog", e);
            failed();
        }
    }

    private void failed() {
        new AlertDialog.Builder(mapView.getContext()).setTitle("Share as PDF")
                .setMessage("The PDF could not be made. Try again; if it happens again, report it from the plugin's page.")
                .setPositiveButton("OK", null).show();
    }

    /** The values only ATAK knows, as text; on main. */
    private ReportDoc.Facts facts(Report r) {
        final ReportDoc.Facts f = new ReportDoc.Facts();
        f.now = System.currentTimeMillis();
        f.zone = TimeZone.getDefault();
        final double lat = (r.area.south + r.area.north) / 2, lon = (r.area.west + r.area.east) / 2;
        f.latLon = String.format(Locale.US, "%.5f, %.5f", lat, lon);
        try {
            final MGRSPoint m = MGRSPoint.fromLatLng(Ellipsoid.WGS_84, lat, lon, null);
            f.mgrs = m.getZoneDescriptor() + " " + m.getGridDescriptor() + " " + m.getEastingDescriptor() + " "
                    + m.getNorthingDescriptor();
            // Plain spaces only: ATAK's own MGRS string carries invisible marks.
            f.mgrs = f.mgrs.replaceAll("[^0-9A-Za-z ]", "").trim();
        } catch (RuntimeException e) {
            f.mgrs = null;
        }
        f.size = Units.area(r.area.squareMeters());
        f.radius = Units.distance(ReportDoc.radiusMeters(r.area.ring, lat, lon));
        f.callsign = mapView.getDeviceCallsign();
        f.version = version();
        return f;
    }

    /** {@code 0.9}: the plugin's version name up to its first space. */
    private String version() {
        try {
            final String v = plugin.getPackageManager().getPackageInfo(plugin.getPackageName(), 0).versionName;
            if (v == null)
                return "";
            final int sp = v.indexOf(' ');
            return sp > 0 ? v.substring(0, sp) : v;
        } catch (Exception e) {
            return "";
        }
    }

    /** Shares older than a week go, so the folder does not grow. */
    private static void sweep(File dir) {
        final File[] files = dir.listFiles();
        if (files == null)
            return;
        final long cut = System.currentTimeMillis() - KEEP_MS;
        for (File f : files) {
            final String n = f.getName();
            if (f.isFile() && n.startsWith("SitRep_") && f.lastModified() < cut
                    && (n.endsWith(".pdf") || n.endsWith(".zip") || n.endsWith(".tmp")))
                f.delete();
        }
    }
}
