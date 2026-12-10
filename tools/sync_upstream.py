#!/usr/bin/env python3
"""同步上游 ReveriePaint 最新 Release 到本镜像仓库。

用法:
    export GITHUB_TOKEN=ghp_xxx        # 需要 repo 权限
    python3 tools/sync_upstream.py             # 只下载 + 重写 version.json
    python3 tools/sync_upstream.py --upload    # 顺带用 API 建 release 并传资产

做了什么:
  1. 读 https://api.github.com/repos/LanRhyme/ReveriePaint/releases/latest
  2. 下载 arm64-v8a / armeabi-v7a 两个 APK 到 assets/
  3. 算 sha256、大小，重写 version.json（保留 updater 段）
  4. --upload 时：建 tag、建 release、上传两个 APK + updater APK
"""
import hashlib
import json
import os
import re
import sys
import urllib.request

UPSTREAM = "LanRhyme/ReveriePaint"
MIRROR = "uuuuuu105/ReveriePaint-Mirror"
# 豆包 CDN 上的 version.json 静态快照，换版后要重新上传并同步改这里和
# updater/src/com/uuuuuu105/rpupdater/MainActivity.java 的 VERSION_SOURCES[0]
DOUBAO_SNAPSHOT = "https://aka.doubaocdn.com/s/sIK4gKc24U"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "assets")
VERSION_JSON = os.path.join(ROOT, "version.json")
TOKEN = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN") or ""


def api(url, method="GET", data=None, raw=False):
    req = urllib.request.Request(url, method=method)
    if TOKEN:
        req.add_header("Authorization", "token " + TOKEN)
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("User-Agent", "rp-mirror-sync")
    if data is not None:
        body = json.dumps(data).encode()
        req.data = body
        req.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(req, timeout=60) as r:
        payload = r.read()
        return payload if raw else json.loads(payload)


def download(url, dest):
    print("  ↓", os.path.basename(dest))
    req = urllib.request.Request(url, headers={"User-Agent": "rp-mirror-sync"})
    with urllib.request.urlopen(req, timeout=600) as r, open(dest, "wb") as f:
        while True:
            chunk = r.read(1 << 20)
            if not chunk:
                break
            f.write(chunk)


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    rel = api("https://api.github.com/repos/%s/releases/latest" % UPSTREAM)
    tag = rel["tag_name"]
    version = tag.lstrip("v")
    print("上游最新:", tag)

    assets = {}
    for key, suffix in (("arm64-v8a", "arm64-v8a"), ("armeabi-v7a", "armeabi-v7a")):
        asset = next((a for a in rel["assets"] if a["name"].endswith("-" + suffix + ".apk")), None)
        if not asset:
            sys.exit("上游没有 %s 的包" % suffix)
        dest = os.path.join(ASSETS, asset["name"])
        os.makedirs(ASSETS, exist_ok=True)
        if not os.path.isfile(dest) or os.path.getsize(dest) != asset["size"]:
            download(asset["browser_download_url"], dest)
        digest = sha256(dest)
        assets[key] = {
            "name": asset["name"],
            "size": os.path.getsize(dest),
            "sha256": digest,
            "urls": [
                "https://github.com/%s/releases/download/%s/%s" % (MIRROR, tag, asset["name"]),
                asset["browser_download_url"],
            ],
        }
        print("  ✓", asset["name"], assets[key]["size"], "bytes", digest[:12])

    old = {}
    if os.path.isfile(VERSION_JSON):
        with open(VERSION_JSON, encoding="utf-8") as f:
            old = json.load(f)

    notes = ""
    body = rel.get("body") or ""
    m = re.search(r"### 新增特性.*?(?=\n---|\Z)", body, re.S)
    if m:
        notes = " ".join(x.strip(" -*") for x in m.group(0).splitlines()[1:6] if x.strip())

    data = {
        "package": "com.reverie.paint",
        "latest": version,
        "versionCode": old.get("versionCode", 0),
        "published_at": rel.get("published_at"),
        "source": "https://github.com/" + UPSTREAM,
        "release_url": "https://github.com/%s/releases/tag/%s" % (MIRROR, tag),
        "upstream_release_url": rel["html_url"],
        "notes": notes or old.get("notes", ""),
        "assets": assets,
        "updater": old.get("updater", {}),
    }
    with open(VERSION_JSON, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("已更新 version.json ->", version)
    print("注意：versionCode 沿用旧值，若上游改了请手动填（aapt2 dump badging 可查）")
    print("下一步：把新的 version.json 传到豆包 CDN，替换 MainActivity.VERSION_SOURCES[0] 与 README 里的快照地址")
    print("当前豆包快照：", DOUBAO_SNAPSHOT)

    if "--upload" in sys.argv:
        if not TOKEN:
            sys.exit("--upload 需要 GITHUB_TOKEN")
        print("创建 release", tag)
        try:
            api("https://api.github.com/repos/%s/releases" % MIRROR, "POST", {
                "tag_name": tag, "name": tag, "body": "镜像自 %s %s" % (UPSTREAM, tag),
            })
        except Exception as e:
            print("  release 可能已存在:", e)
        for key in ("arm64-v8a", "armeabi-v7a"):
            upload_asset(tag, os.path.join(ASSETS, assets[key]["name"]))


def upload_asset(tag, path):
    name = os.path.basename(path)
    print("  ↑", name)
    url = "https://uploads.github.com/repos/%s/releases/tags/%s/assets?name=%s" % (MIRROR, tag, name)
    req = urllib.request.Request(url, method="POST", data=open(path, "rb"))
    req.add_header("Authorization", "token " + TOKEN)
    req.add_header("Content-Type", "application/vnd.android.package-archive")
    req.add_header("User-Agent", "rp-mirror-sync")
    with urllib.request.urlopen(req, timeout=1800) as r:
        print("   ", r.status)


if __name__ == "__main__":
    main()
