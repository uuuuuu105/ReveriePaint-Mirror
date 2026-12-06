package com.uuuuuu105.rpupdater;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {

    private static final String PKG = "com.reverie.paint";
    private static final String REPO_PAGE = "https://github.com/uuuuuu105/ReveriePaint-Mirror";
    private static final String WEB_PAGE = "https://uuuuuu105.github.io/ReveriePaint-Mirror/";

    private static final String[] VERSION_SOURCES = new String[]{
            "https://aka.doubaocdn.com/s/AITW2q0bHA",
            "https://fastly.jsdelivr.net/gh/uuuuuu105/ReveriePaint-Mirror@main/version.json",
            "https://cdn.jsdelivr.net/gh/uuuuuu105/ReveriePaint-Mirror@main/version.json",
            "https://raw.githubusercontent.com/uuuuuu105/ReveriePaint-Mirror/main/version.json",
            "https://uuuuuu105.github.io/ReveriePaint-Mirror/version.json",
            "https://gh-proxy.com/https://raw.githubusercontent.com/uuuuuu105/ReveriePaint-Mirror/main/version.json"
    };
    private static final String API_URL =
            "https://api.github.com/repos/uuuuuu105/ReveriePaint-Mirror/releases/latest";
    private static final String UPSTREAM_API =
            "https://api.github.com/repos/LanRhyme/ReveriePaint/releases/latest";

    private TextView tvAbi, tvInstalled, tvLatest, tvStatus, tvNotes, tvUpstream;
    private Button btnCheck, btnDownload, btnRepo;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private String deviceAbi = "arm64-v8a";
    private String installedVersion = null;
    private long installedCode = -1;

    private String latestVersion = null;
    private long latestCode = 0;
    private String notes = "";
    private String pickedName = null;
    private String pickedUrl = null;
    private long pickedSize = 0;

    private long downloadId = -1;
    private boolean checking = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvAbi = (TextView) findViewById(R.id.tv_abi);
        tvInstalled = (TextView) findViewById(R.id.tv_installed);
        tvLatest = (TextView) findViewById(R.id.tv_latest);
        tvStatus = (TextView) findViewById(R.id.tv_status);
        tvNotes = (TextView) findViewById(R.id.tv_notes);
        tvUpstream = (TextView) findViewById(R.id.tv_upstream);
        btnCheck = (Button) findViewById(R.id.btn_check);
        btnDownload = (Button) findViewById(R.id.btn_download);
        btnRepo = (Button) findViewById(R.id.btn_repo);

        deviceAbi = detectAbi();
        tvAbi.setText(prettyAbi(deviceAbi));
        refreshInstalled();

        btnCheck.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                checkUpdates();
            }
        });

        btnDownload.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startDownload();
            }
        });

        btnRepo.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openUrl(REPO_PAGE);
            }
        });

        checkUpdates();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshInstalled();
        if (latestVersion != null) renderLatest();
    }

    // ---------------------------------------------------------------- device

    private String detectAbi() {
        String[] abis = Build.SUPPORTED_ABIS;
        if (abis != null) {
            for (String abi : abis) {
                if ("arm64-v8a".equals(abi)) return "arm64-v8a";
            }
            for (String abi : abis) {
                if ("armeabi-v7a".equals(abi) || "armeabi".equals(abi)) return "armeabi-v7a";
            }
            if (abis.length > 0) return abis[0];
        }
        return "arm64-v8a";
    }

    private String prettyAbi(String abi) {
        if ("arm64-v8a".equals(abi)) return "arm64-v8a（64 位）";
        if ("armeabi-v7a".equals(abi)) return "armeabi-v7a（32 位）";
        return abi;
    }

    private void refreshInstalled() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(PKG, 0);
            installedVersion = pi.versionName;
            if (Build.VERSION.SDK_INT >= 28) {
                installedCode = pi.getLongVersionCode();
            } else {
                installedCode = pi.versionCode;
            }
            tvInstalled.setText(installedVersion + "  (vc " + installedCode + ")");
        } catch (PackageManager.NameNotFoundException e) {
            installedVersion = null;
            installedCode = -1;
            tvInstalled.setText("未安装");
        }
    }

    // ---------------------------------------------------------------- check

    private static class Ver {
        String version;
        long code;
        String notes;
        String name;
        String url;
        long size;
    }

    private void checkUpdates() {
        if (checking) return;
        checking = true;
        btnCheck.setEnabled(false);
        btnCheck.setText("检查中…");
        setStatus("正在检查更新…", "dim");

        new Thread(new Runnable() {
            public void run() {
                final java.util.List<Ver> found =
                        java.util.Collections.synchronizedList(new java.util.ArrayList<Ver>());
                Thread[] workers = new Thread[VERSION_SOURCES.length];
                for (int i = 0; i < VERSION_SOURCES.length; i++) {
                    final String base = VERSION_SOURCES[i];
                    workers[i] = new Thread(new Runnable() {
                        public void run() {
                            try {
                                found.add(parseVersionJson(httpGet(withBust(base))));
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                    workers[i].start();
                }
                for (int i = 0; i < workers.length; i++) {
                    try {
                        workers[i].join(12000);
                    } catch (InterruptedException ignored) {
                    }
                }

                Ver best = null;
                for (int i = 0; i < found.size(); i++) {
                    Ver v = found.get(i);
                    if (best == null) {
                        best = v;
                        continue;
                    }
                    int cmp = compareVersion(v.version, best.version);
                    if (cmp > 0 || (cmp == 0 && v.code > best.code)) best = v;
                }

                boolean ok = false;
                String err = "所有镜像源都连不上";
                if (best != null) {
                    latestVersion = best.version;
                    latestCode = best.code;
                    notes = best.notes;
                    pickedName = best.name;
                    pickedUrl = best.url;
                    pickedSize = best.size;
                    ok = true;
                } else {
                    try {
                        Ver viaApi = parseReleaseApi(httpGet(API_URL));
                        latestVersion = viaApi.version;
                        latestCode = viaApi.code;
                        notes = viaApi.notes;
                        pickedName = viaApi.name;
                        pickedUrl = viaApi.url;
                        pickedSize = viaApi.size;
                        ok = true;
                    } catch (Throwable t) {
                        err = shortError(t);
                    }
                }

                final boolean success = ok;
                final String lastError = err;
                runOnUiThread(new Runnable() {
                    public void run() {
                        checking = false;
                        btnCheck.setEnabled(true);
                        btnCheck.setText(getString(R.string.btn_check));
                        if (success) {
                            renderLatest();
                            checkUpstream();
                        } else {
                            setStatus("检查失败：" + lastError + "\n可点「打开仓库」手动查看。", "err");
                        }
                    }
                });
            }
        }).start();
    }

    private static String withBust(String url) {
        if (url.contains("jsdelivr") || url.contains("github.io")) {
            return url + (url.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis();
        }
        return url;
    }

    private Ver parseVersionJson(String body) throws Exception {
        JSONObject root = new JSONObject(body);
        Ver v = new Ver();
        v.version = root.optString("latest", "");
        if (v.version.length() == 0) throw new Exception("no latest");
        v.code = root.optLong("versionCode", 0);
        v.notes = root.optString("notes", "");
        JSONObject assets = root.optJSONObject("assets");
        JSONObject asset = null;
        if (assets != null) {
            asset = assets.optJSONObject(deviceAbi);
            if (asset == null) asset = assets.optJSONObject("arm64-v8a");
        }
        if (asset == null) throw new Exception("no asset for " + deviceAbi);
        v.name = asset.optString("name", null);
        v.size = asset.optLong("size", 0);
        JSONArray urls = asset.optJSONArray("urls");
        if (urls != null && urls.length() > 0) v.url = urls.optString(0, null);
        if (v.url == null || v.url.length() == 0) throw new Exception("no url");
        return v;
    }

    private Ver parseReleaseApi(String body) throws Exception {
        JSONObject root = new JSONObject(body);
        String tag = root.optString("tag_name", "");
        if (tag.length() == 0) throw new Exception("no tag");
        Ver v = new Ver();
        v.version = tag.startsWith("v") ? tag.substring(1) : tag;
        v.code = 0;
        v.notes = root.optString("body", "");
        JSONArray assets = root.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String name = a.optString("name", "");
                if (name.endsWith("-" + deviceAbi + ".apk")) {
                    v.name = name;
                    v.url = a.optString("browser_download_url", null);
                    v.size = a.optLong("size", 0);
                    break;
                }
            }
        }
        if (v.url == null) throw new Exception("no apk asset");
        return v;
    }

    private void checkUpstream() {
        new Thread(new Runnable() {
            public void run() {
                String tag = null;
                try {
                    JSONObject o = new JSONObject(httpGet(UPSTREAM_API));
                    tag = o.optString("tag_name", "");
                } catch (Throwable ignored) {
                }
                final String t = tag;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (t == null || t.length() == 0) {
                            tvUpstream.setVisibility(View.GONE);
                            return;
                        }
                        String up = t.startsWith("v") ? t.substring(1) : t;
                        if (latestVersion != null && compareVersion(up, latestVersion) > 0) {
                            tvUpstream.setText("上游已发布 v" + up + "，本镜像还没同步。"
                                    + "可先点「打开仓库」查看，或稍后再检查一次。");
                            tvUpstream.setVisibility(View.VISIBLE);
                        } else {
                            tvUpstream.setVisibility(View.GONE);
                        }
                    }
                });
            }
        }).start();
    }

    private static int compareVersion(String a, String b) {
        int[] x = nums(a);
        int[] y = nums(b);
        for (int i = 0; i < 3; i++) {
            if (x[i] != y[i]) return x[i] > y[i] ? 1 : -1;
        }
        return 0;
    }

    private static int[] nums(String v) {
        int[] r = new int[]{0, 0, 0};
        String[] parts = v.split("\\.");
        for (int i = 0; i < parts.length && i < 3; i++) {
            String d = parts[i].replaceAll("[^0-9]", "");
            if (d.length() > 0) {
                try {
                    r[i] = Integer.parseInt(d);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return r;
    }

    private void renderLatest() {
        if (latestVersion == null) return;
        String latestText = latestVersion;
        if (latestCode > 0) latestText = latestText + "  (vc " + latestCode + ")";
        tvLatest.setText(latestText);

        if (installedCode < 0) {
            setStatus("未检测到已安装的 ReveriePaint。\n将下载：" + pickedName + " · " + sizeText(pickedSize), "warn");
        } else if (latestCode > 0 && latestCode > installedCode) {
            setStatus("发现新版本 " + latestVersion + "，当前 " + installedVersion + "。\n将下载：" + pickedName + " · " + sizeText(pickedSize), "ok");
        } else if (latestCode == 0) {
            setStatus("仓库最新版 " + latestVersion + "，当前 " + installedVersion + "。\n将下载：" + pickedName + " · " + sizeText(pickedSize), "dim");
        } else {
            setStatus("已是最新版本（" + installedVersion + "）。\n如需重装可直接下载：" + pickedName, "dim");
        }

        if (notes != null && notes.length() > 0) {
            String n = notes.trim();
            if (n.length() > 420) n = n.substring(0, 420) + "…";
            tvNotes.setText(n);
        } else {
            tvNotes.setText("");
        }
    }

    // ---------------------------------------------------------------- download

    private void startDownload() {
        if (pickedUrl == null || pickedName == null) {
            setStatus("还没有拿到下载地址，先点「检查更新」。", "warn");
            checkUpdates();
            return;
        }
        if (downloadId > 0) {
            setStatus("已有下载任务在进行，请稍候…", "dim");
            return;
        }
        if (Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1001);
            return;
        }
        enqueueDownload();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1001) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                enqueueDownload();
            } else {
                setStatus("没有存储权限，无法把安装包写入下载目录。", "err");
            }
        }
    }

    private void enqueueDownload() {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(pickedUrl));
            req.setTitle("ReveriePaint " + latestVersion);
            req.setDescription(pickedName);
            req.setMimeType("application/vnd.android.package-archive");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, pickedName);
            req.addRequestHeader("User-Agent", "RPUpdater/1.0");
            downloadId = dm.enqueue(req);
            setStatus("开始下载 " + pickedName + "（" + sizeText(pickedSize) + "）…\n大文件，建议连 Wi-Fi。", "dim");
            pollDownload();
        } catch (Throwable t) {
            setStatus("下载启动失败：" + shortError(t), "err");
            downloadId = -1;
        }
    }

    private void pollDownload() {
        final DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        handler.postDelayed(new Runnable() {
            public void run() {
                if (downloadId <= 0) return;
                DownloadManager.Query q = new DownloadManager.Query().setFilterById(downloadId);
                Cursor c = null;
                try {
                    c = dm.query(q);
                    if (c == null || !c.moveToFirst()) return;
                    int status = c.getInt(c.getColumnIndex(DownloadManager.COLUMN_STATUS));
                    long done = c.getLong(c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                    long total = c.getLong(c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    if (status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PENDING) {
                        String pct = total > 0 ? (" " + (done * 100 / total) + "%") : "";
                        setStatus("下载中" + pct + "  " + sizeText(done) + " / " + sizeText(total), "dim");
                        handler.postDelayed(this, 800);
                    } else if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        long id = downloadId;
                        downloadId = -1;
                        Uri uri = dm.getUriForDownloadedFile(id);
                        setStatus("下载完成：" + pickedName + "\n正在调起安装…", "ok");
                        if (uri != null) {
                            installApk(uri);
                        } else {
                            setStatus("下载完成，但拿不到文件句柄。请到「下载」目录手动安装 " + pickedName, "warn");
                        }
                    } else if (status == DownloadManager.STATUS_FAILED) {
                        int reason = c.getInt(c.getColumnIndex(DownloadManager.COLUMN_REASON));
                        downloadId = -1;
                        setStatus("下载失败（code " + reason + "）。\n换个网络或点「打开仓库」手动下载。", "err");
                    } else {
                        handler.postDelayed(this, 800);
                    }
                } catch (Throwable t) {
                    setStatus("下载状态读取失败：" + shortError(t), "err");
                } finally {
                    if (c != null) c.close();
                }
            }
        }, 800);
    }

    private void installApk(Uri uri) {
        try {
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                setStatus("需要允许「安装未知应用」，授权后再点下载/安装。", "warn");
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
                return;
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            setStatus("调起安装失败：" + shortError(t) + "\n请到下载目录手动安装。", "err");
        }
    }

    // ---------------------------------------------------------------- utils

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable ignored) {
        }
    }

    private void setStatus(String text, String tone) {
        tvStatus.setText(text);
        int color;
        if ("ok".equals(tone)) color = getResources().getColor(R.color.ok);
        else if ("warn".equals(tone)) color = getResources().getColor(R.color.warn);
        else if ("err".equals(tone)) color = getResources().getColor(R.color.err);
        else color = getResources().getColor(R.color.text_dim);
        tvStatus.setTextColor(color);
    }

    private static String sizeText(long bytes) {
        if (bytes <= 0) return "未知大小";
        double mb = bytes / 1048576.0;
        if (mb >= 1024) return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0);
        return String.format(java.util.Locale.US, "%.1f MB", mb);
    }

    private static String shortError(Throwable t) {
        String m = t.getMessage();
        if (m == null) m = t.getClass().getSimpleName();
        if (m.length() > 120) m = m.substring(0, 120);
        return m;
    }

    private static String httpGet(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(12000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "RPUpdater/1.0");
        conn.setRequestProperty("Accept", "application/json");
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            throw new Exception("HTTP " + code);
        }
        InputStream in = conn.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        conn.disconnect();
        return out.toString("UTF-8");
    }
}
